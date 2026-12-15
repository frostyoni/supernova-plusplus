package com.supernova.launcher.ui

import android.content.res.Configuration
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.doOnLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.supernova.launcher.R
import com.supernova.launcher.data.ContainerType
import com.supernova.launcher.data.ItemType
import com.supernova.launcher.data.LARGE_ICON_SPAN
import com.supernova.launcher.data.LauncherItem
import com.supernova.launcher.data.LauncherModel
import com.supernova.launcher.data.LauncherPrefs
import com.supernova.launcher.data.LauncherRepository
import com.supernova.launcher.data.PageAccess
import com.supernova.launcher.data.WorkspaceGeometry
import com.supernova.launcher.data.isLargeIcon
import com.supernova.launcher.databinding.ViewWorkspaceAddPageBinding
import com.supernova.launcher.databinding.ViewWorkspacePageBinding
import com.supernova.launcher.widget.WidgetResizeFrame
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

// How much of the desktop's vertical padding survives in landscape. The pref
// is a portrait number of dp; the same value against a landscape window is a
// far larger share of a much shorter height.
private const val LANDSCAPE_PADDING_V_SCALE = 0.45f

// The page padding above and below the grid, in pixels. The dock chrome
// spaces the page indicator and the swipe arrow in the one under it.
internal fun pagePaddingVPx(paddingDp: Int, density: Float, landscape: Boolean): Int =
    (paddingDp * density * if (landscape) LANDSCAPE_PADDING_V_SCALE else 1f).toInt()

// Snaps a normalized coordinate to the nearest half-cell step, e.g. on a
// 4-column grid: 0.125, 0.25, 0.375, ... - subgrid positioning, where
// an icon centres on a cell or on the line between two. The outermost steps
// are left out so the icon's one-cell footprint stays on the grid.
internal fun snapToHalfCell(normalized: Float, cellCount: Int): Float {
    val steps = max(1, cellCount) * 2
    val step = (normalized * steps).roundToInt().coerceIn(1, steps - 1)
    return step.toFloat() / steps
}

// Converts a raw canvas position into the cell + snapped float coordinates a
// drop produces, plus the unsnapped position in cell units (for the folder
// centre test): [cellX, cellY, workspaceX, workspaceY, rawCellX, rawCellY].
// Shared by the page's tap path and the drag layer's hover/drop path so both
// agree on where a point lands.
internal fun workspacePlacement(
    canvasWidth: Int,
    canvasHeight: Int,
    cols: Int,
    rows: Int,
    subgrid: Boolean,
    rawX: Float,
    rawY: Float
): FloatArray {
    val cellWidth = max(1, canvasWidth / max(1, cols))
    val cellHeight = max(1, canvasHeight / max(1, rows))
    val x = rawX.coerceIn(0f, canvasWidth.toFloat())
    val y = rawY.coerceIn(0f, canvasHeight.toFloat())
    val cellX = (x / cellWidth).toInt().coerceIn(0, cols - 1)
    val cellY = (y / cellHeight).toInt().coerceIn(0, rows - 1)
    val normX = (x / max(1f, canvasWidth.toFloat())).coerceIn(0f, 1f)
    val normY = (y / max(1f, canvasHeight.toFloat())).coerceIn(0f, 1f)
    val wx: Float
    val wy: Float
    if (subgrid) {
        wx = snapToHalfCell(normX, cols)
        wy = snapToHalfCell(normY, rows)
    } else {
        wx = (cellX + 0.5f) / cols
        wy = (cellY + 0.5f) / rows
    }
    return floatArrayOf(cellX.toFloat(), cellY.toFloat(), wx, wy, x / cellWidth, y / cellHeight)
}

// The same placement from a live canvas and the current prefs.
internal fun workspacePlacement(canvas: View, prefs: LauncherPrefs, rawX: Float, rawY: Float): FloatArray {
    val width = canvas.width.takeIf { it > 0 } ?: canvas.resources.displayMetrics.widthPixels
    val height = canvas.height.takeIf { it > 0 } ?: canvas.resources.displayMetrics.heightPixels
    return workspacePlacement(width, height, prefs.gridCols, prefs.gridRows, prefs.subgrid, rawX, rawY)
}

class WorkspacePagerAdapter(private val host: Host) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    @Suppress("TooManyFunctions")
    interface Host {
        fun state(): LauncherUiState
        fun viewForItem(item: LauncherItem): View
        fun refreshItemIcon(view: View, item: LauncherItem)
        fun reportWidgetSize(item: LauncherItem, view: View)
        fun applyWidgetDecoration(view: View, item: LauncherItem)
        fun onCanvasLongPress()
        fun onCanvasTap(page: Int, cellX: Int, cellY: Int, workspaceX: Float, workspaceY: Float)

        // Edit mode's add-page slot: its "+" asks for a real page; a tap on
        // the rest of the slot is a tap on empty page space. Long-press adds
        // a swipe-hidden (bang-only) page.
        fun onAddPageTap()
        fun onAddPageLongPress()
        fun onAddPageBackgroundTap()

        // Short-and-wide window. Part of a page's signature because it moves
        // the padding and the cell arithmetic while nothing in the prefs
        // changes at all.
        fun landscape(): Boolean

        // The item whose drop is still settling in the drag layer: a rebind
        // that lands mid-flight adds its view hidden, so the item is not seen
        // twice, and the layer shows it once the picture has arrived.
        fun isSettling(itemId: String): Boolean

        // The page has been built into this canvas. A widget resize frame the
        // bind left standing goes back around its widget here, or comes down
        // if its widget isn't on this canvas.
        fun onPageBound(canvas: ViewGroup)
    }

    // Model page count (every page, including swipe-hidden).
    private var pageCount: Int = 1
    // Pager strip: swipe-visible pages only, plus at most one pinned hidden
    // page opened via !p / Pages sheet / hidden default. Contiguous swipe and
    // infinite wrap never cross a hidden neighbour.
    private var swipePages: List<Int> = listOf(0)
    // Hidden page held in the strip until the user swipes away from it.
    private var pinnedPage: Int? = null
    // Infinite scroll: expose the swipe strip three times over and keep the
    // pager in the middle copy (recenterIfNeeded).
    private var looping = false
    // Edit mode's add-page slot: one position past the last swipe page, in
    // every copy while looping, drawn as a "+" instead of a canvas.
    private var addSlot = false
    // Edit mode left while the pager sat on the slot: the pager slides back
    // onto the last page first and the slot goes once it has settled
    // (onPagerIdle), so the exit doesn't cut.
    private var slotRemovalPending = false
    // Signature of what each page is currently displaying, so untouched pages
    // are left alone instead of being torn down on every state emission.
    private val renderedPages = mutableMapOf<Int, String>()

    val realPageCount: Int get() = pageCount

    // How many pages the pager strip currently holds (visible + optional pin).
    val swipePageCount: Int get() = swipePages.size.coerceAtLeast(1)

    // Positions per copy: swipe pages plus the slot while it is up.
    private val span: Int get() = swipePages.size + if (addSlot) 1 else 0

    private fun indexInCopy(position: Int): Int =
        if (looping && span > 0) position % span else position

    // Model page for an adapter position. The add-page slot reports as
    // pageCount (one past the last model page).
    fun realPage(position: Int): Int {
        val idx = indexInCopy(position)
        if (addSlot && idx == swipePages.size) return pageCount
        if (swipePages.isEmpty()) return 0
        return swipePages[idx.coerceIn(0, swipePages.lastIndex)]
    }

    fun isAddPage(position: Int): Boolean = addSlot && indexInCopy(position) == swipePages.size

    // Swipe rank of a model page in the strip, or -1.
    fun swipeIndexOf(modelPage: Int): Int = swipePages.indexOf(modelPage)

    // While looping, the last position of each copy scrolls onto the next
    // copy's first page: the wrap from the last swipe page round to the first.
    fun wrapsAfter(position: Int): Boolean = looping && indexInCopy(position) == span - 1

    // Put [modelPage] in the strip when it is swipe-hidden (bang / Pages /
    // hidden default). No-op when it is already visible.
    fun prepareForPage(modelPage: Int) {
        val model = host.state().model
        val page = modelPage.coerceIn(0, (model.pageCount - 1).coerceAtLeast(0))
        if (!PageAccess.isHidden(model, page)) {
            if (pinnedPage != null && pinnedPage != page) {
                pinnedPage = null
                applySwipePages(computeSwipePages(model, null), rebuild = true)
            }
            return
        }
        if (pinnedPage == page && page in swipePages) return
        pinnedPage = page
        applySwipePages(computeSwipePages(model, page), rebuild = true)
    }

    // Drop a pin once the user has left that hidden page.
    fun releasePinIfAway(currentModelPage: Int, pager: ViewPager2) {
        val pin = pinnedPage ?: return
        if (currentModelPage == pin || isAddPage(pager.currentItem)) return
        pinnedPage = null
        val next = computeSwipePages(host.state().model, null)
        if (next == swipePages) return
        swipePages = next
        rebuildAround(pager, currentModelPage)
    }

    private fun computeSwipePages(model: LauncherModel, pin: Int?): List<Int> {
        val visible = PageAccess.visiblePages(model)
        val base = if (pin != null && pin in 0 until model.pageCount.coerceAtLeast(1) && pin !in visible) {
            (visible + pin).sorted()
        } else {
            visible
        }
        return base.ifEmpty { listOf(0) }
    }

    private fun applySwipePages(next: List<Int>, rebuild: Boolean) {
        if (next == swipePages && !rebuild) return
        swipePages = next
        looping = host.state().prefs.infiniteScroll && swipePages.size > 1
        if (rebuild) {
            renderedPages.clear()
            notifyDataSetChanged()
        }
    }

    // Target position for a programmatic jump to a model page: the middle
    // copy while looping. Call prepareForPage first when the page may be hidden.
    fun centerPosition(modelPage: Int): Int {
        val idx = swipePages.indexOf(modelPage).let { if (it >= 0) it else 0 }
        return if (looping) span + idx else idx
    }

    fun recenterIfNeeded(pager: ViewPager2) {
        if (!looping) return
        val position = pager.currentItem
        if (position < span || position >= span * 2) {
            pager.setCurrentItem(centerPosition(realPage(position)), false)
        }
    }

    // The pager came to rest: a slot removal that waited for the slide back
    // onto the last page runs now, then the loop recentres as usual.
    fun onPagerIdle(pager: ViewPager2) {
        if (slotRemovalPending) {
            slotRemovalPending = false
            removeSlot(pager)
        }
        recenterIfNeeded(pager)
    }

    // Edit mode opening and closing. Nothing to add past the page limit.
    fun setAddPageSlot(show: Boolean, pager: ViewPager2) {
        if (show) {
            slotRemovalPending = false
            if (addSlot || pageCount >= LauncherRepository.MAX_PAGES) return
            val current = realPage(pager.currentItem)
            addSlot = true
            if (looping) rebuildAround(pager, current) else notifyItemInserted(swipePages.size)
        } else {
            if (!addSlot || slotRemovalPending) return
            if (isAddPage(pager.currentItem) && Animations.scrollPages(host.state().prefs)) {
                slotRemovalPending = true
                pager.setCurrentItem(pager.currentItem - 1, true)
            } else {
                // With animations off the pager lands on the last page at
                // once and never settles, so the slot goes now.
                if (isAddPage(pager.currentItem)) pager.setCurrentItem(pager.currentItem - 1, false)
                removeSlot(pager)
            }
        }
    }

    private fun removeSlot(pager: ViewPager2) {
        val current = realPage(pager.currentItem).let { page ->
            if (page >= pageCount) swipePages.lastOrNull() ?: 0 else page
        }
        addSlot = false
        if (looping) {
            rebuildAround(pager, current)
        } else {
            notifyItemRemoved(swipePages.size)
            if (pager.currentItem >= swipePages.size) {
                pager.setCurrentItem(centerPosition(current), false)
            }
        }
    }

    // Every copy changes length: rebuild, and put the pager back on the page
    // it was showing (identical content, so the jump is invisible).
    private fun rebuildAround(pager: ViewPager2, modelPage: Int) {
        renderedPages.clear()
        notifyDataSetChanged()
        pager.setCurrentItem(centerPosition(modelPage), false)
    }

    fun refresh() {
        val state = host.state()
        val model = state.model
        val itemMax = model.items
            .filter { it.container == ContainerType.WORKSPACE }
            .maxOfOrNull { it.page + 1 } ?: 1
        val newCount = max(1, max(model.pageCount, itemMax))
        val pin = pinnedPage?.takeIf { PageAccess.isHidden(model, it) && it < newCount }
        pinnedPage = pin
        val newSwipe = computeSwipePages(model, pin)
        val newLooping = state.prefs.infiniteScroll && newSwipe.size > 1

        // First bindable refresh: the item count goes 0 -> N, so this needs
        // the wholesale notify below rather than the per-page diff.
        val becameBindable = !bindable
        bindable = true

        if (becameBindable || newCount != pageCount || newSwipe != swipePages || newLooping != looping) {
            pageCount = newCount
            swipePages = newSwipe
            looping = newLooping
            if (addSlot && pageCount >= LauncherRepository.MAX_PAGES) {
                addSlot = false
                slotRemovalPending = false
            }
            renderedPages.clear()
            notifyDataSetChanged()
            return
        }

        val common = commonSignature(state)
        swipePages.forEach { page ->
            if (renderedPages[page] != pageSignature(state, page, common)) notifyRealPageChanged(page)
        }
    }

    // A model page renders at up to three swipe-index positions while looping.
    private fun notifyRealPageChanged(modelPage: Int) {
        val idx = swipePages.indexOf(modelPage)
        if (idx < 0) return
        notifyItemChanged(idx)
        if (looping) {
            notifyItemChanged(idx + span)
            notifyItemChanged(idx + span * 2)
        }
    }

    // A widget has one host view, but infinite scroll binds a page at up to
    // three positions, so only the copy bound last holds the page's widgets.
    // With two pages both neighbours of the page in view are copies of the
    // other page, and the one bound first came into view with every widget
    // gone. The copies on screen take their widgets back: on every scroll
    // frame, and after any bind (a rebind of another copy can take them).
    private var list: RecyclerView? = null

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        list = recyclerView
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        list = null
    }

    private var lastClaimHadLoss = true

    fun claimWidgetsInView() {
        if (!looping) return
        val list = list ?: return
        // Skip the scan when the previous pass found every on-screen page
        // already owning its widgets — common mid-swipe once settled.
        if (!lastClaimHadLoss) {
            var anyLoss = false
            for (i in 0 until list.childCount) {
                val child = list.getChildAt(i)
                val holder = list.getChildViewHolder(child) as? PageViewHolder
                val onScreen = child.right > 0 && child.left < list.width
                if (onScreen && holder?.lostWidgets() == true) {
                    anyLoss = true
                    break
                }
            }
            if (!anyLoss) return
        }
        var hadLoss = false
        for (i in 0 until list.childCount) {
            val child = list.getChildAt(i)
            val holder = list.getChildViewHolder(child) as? PageViewHolder
            val position = holder?.bindingAdapterPosition ?: RecyclerView.NO_POSITION
            val onScreen = child.right > 0 && child.left < list.width
            if (onScreen && position != RecyclerView.NO_POSITION && holder?.lostWidgets() == true) {
                hadLoss = true
                holder.bind(realPage(position))
            }
        }
        lastClaimHadLoss = hadLoss
    }

    fun invalidateAll() {
        renderedPages.clear()
        notifyDataSetChanged()
    }

    // Rebind only the pages holding an item the caller cares about - a badge
    // count moving for one app should not tear down and re-inflate the whole
    // workspace, which is what invalidateAll does.
    //
    // Page-level rather than per-icon on purpose: ViewPager2's RecyclerView
    // re-attaches cached page holders without rebinding them, so swapping a
    // drawable in place would miss any page that is currently detached.
    //
    // Folder expansion is the caller's job: it knows whether folder badges
    // are on, and a folder's icon is drawn from its members.
    fun invalidatePagesWith(matches: (LauncherItem) -> Boolean) {
        if (!bindable) return
        val items = host.state().model.items
        (0 until pageCount).forEach { page ->
            val hit = items.any {
                it.container == ContainerType.WORKSPACE && it.page == page && matches(it)
            }
            if (hit) {
                renderedPages.remove(page)
                notifyRealPageChanged(page)
            }
        }
    }

    // A badge moved: the icons of matching items on the pages in view are
    // redrawn in place by `redraw`, and only the copies not attached (cached,
    // or never bound) are marked to rebind as they come back. Rebinding the
    // attached page re-inflated every icon on it per notification, and a
    // press on one of them was cancelled as its view went.
    fun redrawItemsWith(
        recycler: RecyclerView,
        matches: (LauncherItem) -> Boolean,
        redraw: (View, LauncherItem) -> Unit
    ) {
        if (!bindable) return
        val hits = host.state().model.items
            .filter { it.container == ContainerType.WORKSPACE && it.itemType != ItemType.WIDGET && matches(it) }
        if (hits.isEmpty()) return
        val byId = hits.associateBy { it.id }
        val attached = HashSet<Int>()
        for (index in 0 until recycler.childCount) {
            val page = recycler.getChildAt(index)
            val position = recycler.getChildAdapterPosition(page)
            val canvas = page.findViewById<ViewGroup>(R.id.workspaceCanvas)
            if (position == RecyclerView.NO_POSITION || canvas == null) continue
            attached += position
            for (child in 0 until canvas.childCount) {
                val view = canvas.getChildAt(child)
                byId[view.getTag(R.id.tag_item_id)]?.let { redraw(view, it) }
            }
        }
        hits.map { it.page }.distinct().forEach { modelPage ->
            val idx = swipePages.indexOf(modelPage)
            if (idx < 0) return@forEach
            val copies = if (looping) listOf(idx, idx + span, idx + span * 2) else listOf(idx)
            copies.filterNot { it in attached }.forEach(::notifyItemChanged)
        }
    }

    // One fitted model per refresh/bind pass — pageSignature and bind both
    // need it, and recomputing per page is pure main-thread waste.
    private var fittedForSignature: LauncherModel? = null
    private var fittedCols = -1
    private var fittedRows = -1
    private var fittedSource: LauncherModel? = null

    private fun fittedItems(state: LauncherUiState): List<LauncherItem> {
        val cols = state.prefs.gridCols
        val rows = state.prefs.gridRows
        if (fittedSource !== state.model || fittedCols != cols || fittedRows != rows || fittedForSignature == null) {
            fittedForSignature = WorkspaceGeometry.fitted(state.model, cols, rows)
            fittedSource = state.model
            fittedCols = cols
            fittedRows = rows
        }
        return fittedForSignature!!.items
    }

    private fun pageSignature(
        state: LauncherUiState,
        page: Int,
        common: String = commonSignature(state)
    ): String {
        val pageItems = fittedItems(state)
            .filter { it.container == ContainerType.WORKSPACE && it.page == page }
        val stack = pageItems.joinToString(",") { it.id }
        val items = pageItems
            .sortedBy { it.id }
            .joinToString(";") { itemSignature(state, it) }
        return "$items|$stack|$common"
    }

    private fun itemSignature(state: LauncherUiState, item: LauncherItem): String =
        "${item.id}:${item.hashCode()}:" +
            stackSignature(item) +
            PausedIcon.mark(state, item.userSerial) +
            FolderIconDrawable.customIconKey(item) +
            (if (item.itemType == ItemType.FOLDER) folderSignature(state, item.id) else "")

    private fun itemViewSignature(state: LauncherUiState, item: LauncherItem, common: String): String =
        itemSignature(state, item) + "|" + common

    private fun commonSignature(state: LauncherUiState): String {
        val prefs = state.prefs
        return "${prefs.gridRows}x${prefs.gridCols}|${prefs.iconScale}|" +
            "${prefs.showLabels}|${prefs.subgrid}|${prefs.desktopPaddingH},${prefs.desktopPaddingV}|" +
            "${prefs.widgetPadding},${prefs.widgetCornerRadius}|" +
            "${prefs.widgetBorderWidth},${prefs.widgetBorderColor}," +
            "${prefs.widgetShadow},${prefs.widgetShadowColor},${prefs.vitalsCpu},${prefs.vitalsRefreshSec}|" +
            "${prefs.labelSize},${prefs.labelColor},${prefs.labelShadow},${prefs.labelFont},${prefs.labelSingleLine}|" +
            "${prefs.iconSwipeIndicator}|" +
            "${host.landscape()}|" +
            "${prefs.folderPreviewStyle}|${prefs.badgeColor},${prefs.badgePosition},${prefs.badgeScale}|" +
            "${prefs.folderIconShape},${prefs.folderIconOutline}," +
            "${prefs.folderMatchWindowColor},${prefs.folderPlateColor}," +
            "${prefs.folderPrioritizeFirst},${prefs.folderBgColor}," +
            "${prefs.folderColumns},${prefs.folderMode}," +
            "${prefs.folderIconScale},${prefs.folderMatchDesktop}," +
            "${prefs.styleConfig}|" +
            "${prefs.badgeTextColor},${prefs.badgeCornerRadius},${prefs.badgeOutline},${prefs.badgeOnCorner}|" +
            "${prefs.badges},${BadgeStyle.effective(prefs)},${prefs.folderBadges}|" +
            "${prefs.badgeApps.sorted().joinToString(",")}|" +
            "${state.model.appOverrides.hashCode()}|${state.iconGeneration}"
    }

    private fun folderSignature(state: LauncherUiState, folderId: String): String =
        state.model.items
            .filter { it.container == ContainerType.FOLDER && it.folderId == folderId }
            .sortedBy { it.rank }
            .joinToString(",", prefix = "[", postfix = "]") {
                // A shortcut member's Edit changes its tile in the preview.
                "${it.id}:${it.packageName}/${it.className}/${it.shortcutEdit?.hashCode()}" +
                    "/${it.appEdit?.hashCode()}" +
                    PausedIcon.mark(state, it.userSerial)
            }

    private fun stackSignature(item: LauncherItem): String {
        if (item.itemType != ItemType.WIDGET || item.widgetStack.isEmpty()) return ""
        return "|" + item.widgetStack.joinToString(",") { "${it.appWidgetId}:${it.provider}:${it.userSerial}" }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_ADD_PAGE) {
            AddPageViewHolder(ViewWorkspaceAddPageBinding.inflate(inflater, parent, false))
        } else {
            PageViewHolder(ViewWorkspacePageBinding.inflate(inflater, parent, false))
        }
    }

    // The pager is given its adapter in onCreate, and RecyclerView binds page
    // 0 the moment it has one - before the icon catalog is configured and the
    // first frame's icons are warmed, so every icon on that page rendered on
    // the main thread from a cold cache. Report no pages until the first
    // state emission that is ready to bind (refresh() flips this), so the
    // page is built once, with warm icons.
    private var bindable = false

    override fun getItemCount(): Int = when {
        !bindable -> 0
        looping -> span * 3
        else -> span
    }

    override fun getItemViewType(position: Int): Int =
        if (isAddPage(position)) TYPE_ADD_PAGE else TYPE_PAGE

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        // A wholesale rebind (a new day's calendar icons, a wallpaper color
        // change, a rotation, a page added) recycles the page views, and the
        // one landing on the page in view can be a neighbour's, still turned
        // or faded by the scroll effect. ViewPager2 re-runs the effect only on
        // a scroll, so that page stayed blank or shrunken until a swipe. At
        // rest the page in view wants no transform under any effect, and a
        // scroll re-applies the rest on its first frame.
        PageTransformers.resetTransforms(holder.itemView)
        if (holder is PageViewHolder) holder.bind(realPage(position))
        if (looping) list?.post(::claimWidgetsInView)
    }

    inner class AddPageViewHolder(binding: ViewWorkspaceAddPageBinding) : RecyclerView.ViewHolder(binding.root) {
        init {
            binding.addPageButton.setOnClickListener { host.onAddPageTap() }
            binding.addPageButton.setOnLongClickListener {
                host.onAddPageLongPress()
                true
            }
            binding.root.setOnClickListener { host.onAddPageBackgroundTap() }
        }
    }

    inner class PageViewHolder(private val binding: ViewWorkspacePageBinding) : RecyclerView.ViewHolder(binding.root) {

        // The widgets the last bind put on the canvas.
        private var widgets: List<Pair<LauncherItem, View>> = emptyList()

        init {
            // The canvas resizes its widgets along with itself, and it can
            // change size after the page binds - on a cold start the dock's
            // real height shrinks it a frame after the first layout - so each
            // new size goes on to their providers. This runs once the canvas
            // has laid them out; reportWidgetSize drops repeats.
            binding.workspaceCanvas.addOnLayoutChangeListener { canvas, left, top, right, bottom,
                                                                oldLeft, oldTop, oldRight, oldBottom ->
                if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                    widgets.forEach { (item, view) ->
                        if (view.parent === canvas) host.reportWidgetSize(item, view)
                    }
                }
            }
        }

        fun lostWidgets(): Boolean = widgets.any { (_, view) -> view.parent !== binding.workspaceCanvas }

        fun bind(page: Int) {
            val state = host.state()
            val common = commonSignature(state)
            renderedPages[page] = pageSignature(state, page, common)
            val canvas = binding.workspaceCanvas
            val rows = state.prefs.gridRows
            val cols = state.prefs.gridCols

            val density = itemView.resources.displayMetrics.density
            // The vertical padding is a portrait number: in landscape the
            // same dp eats a far larger share of the height, squeezing the
            // rows into each other. The horizontal padding is untouched -
            // landscape has width to spare.
            val landscape = itemView.resources.configuration.orientation ==
                Configuration.ORIENTATION_LANDSCAPE
            val padH = (state.prefs.desktopPaddingH * density).toInt()
            val padV = pagePaddingVPx(state.prefs.desktopPaddingV, density, landscape)
            // Margins, not page padding: the drag grid's views around the
            // canvas span the whole page, so the sparkles on the grid's outer
            // edge are not clipped at the padding.
            val margins = canvas.layoutParams as ViewGroup.MarginLayoutParams
            if (margins.leftMargin != padH || margins.topMargin != padV ||
                margins.rightMargin != padH || margins.bottomMargin != padV
            ) {
                margins.setMargins(padH, padV, padH, padV)
                canvas.layoutParams = margins
            }

            // Everything but a widget resize frame. It outlives the rebind - a
            // committed resize is one - and a drag on it isn't cut off; the
            // host re-anchors it once the page is built (onPageBound).
            val reusable = HashMap<String, View>()
            for (i in canvas.childCount - 1 downTo 0) {
                val child = canvas.getChildAt(i)
                if (child is WidgetResizeFrame) continue
                (child.getTag(R.id.tag_item_id) as? String)?.let { reusable[it] = child }
                canvas.removeViewAt(i)
            }
            val boundWidgets = mutableListOf<Pair<LauncherItem, View>>()

            // As fitted to the grid in use: after a grid change, an item that
            // no longer lines up shows on a free cell (WorkspaceGeometry.fitted).
            val pageItems = fittedItems(state)
                .filter { it.container == ContainerType.WORKSPACE && it.page == page }
            pageItems.forEach { item ->
                val itemSignature = itemViewSignature(state, item, common)
                val existing = reusable[item.id]
                val child = if (existing != null &&
                    existing.getTag(R.id.tag_item_signature) == itemSignature
                ) {
                    existing
                } else {
                    host.viewForItem(item)
                }
                if (child.parent != null) {
                    (child.parent as? ViewGroup)?.removeView(child)
                }
                if (existing === child) host.refreshItemIcon(child, item)
                child.setTag(R.id.tag_item_signature, itemSignature)
                // A reused view (cached widget host) may still carry the
                // drag-source hiding, a reorder-preview offset or a drag
                // wiggle's tilt; the rebind is authoritative that the item
                // lives here, so it always lands visible, upright and
                // unshifted - unless its drop is still in flight, in which
                // case the drag layer reveals it.
                child.alpha = if (host.isSettling(item.id)) 0f else 1f
                child.translationX = 0f
                child.translationY = 0f
                child.rotation = 0f
                child.scaleX = 1f
                child.scaleY = 1f
                child.setTag(R.id.tag_item_id, item.id)
                child.setTag(R.id.tag_preview_base, null)

                when (item.itemType) {
                    ItemType.WIDGET -> {
                        // The canvas sizes and places the widget from these
                        // cells at every measure, against the size it has
                        // then - not its size now, which on a cold start is
                        // no size at all. The provider hears the first size
                        // here, and any later one through the canvas (see
                        // init).
                        // In cells, half ones included (subgrid placement).
                        val rect = WorkspaceGeometry.itemRect(item, cols, rows)
                        host.applyWidgetDecoration(child, item)
                        val spanX = (rect.right - rect.left).coerceIn(MIN_WIDGET_SPAN, cols.toFloat())
                        val spanY = (rect.bottom - rect.top).coerceIn(MIN_WIDGET_SPAN, rows.toFloat())
                        canvas.addView(
                            child,
                            WorkspaceCanvas.WidgetParams(
                                0, 0, 1, 1, cols, rows,
                                ((item.widgetPadding ?: state.prefs.widgetPadding) * density).toInt()
                            ).apply {
                                this.cellX = rect.left.coerceIn(0f, cols - MIN_WIDGET_SPAN)
                                this.cellY = rect.top.coerceIn(0f, rows - MIN_WIDGET_SPAN)
                                this.spanX = spanX
                                this.spanY = spanY
                            }
                        )
                        child.doOnLayout { host.reportWidgetSize(item, child) }
                        boundWidgets += item to child
                    }
                    else -> {
                        // The canvas lays the icon out on this centre at every
                        // layout, against the size it has then: it is on its
                        // point before the first draw, and stays on it when
                        // the canvas resizes after this bind.
                        val span = if (item.isLargeIcon) LARGE_ICON_SPAN else 1
                        val centerX = item.workspaceX ?: ((item.cellX + span / 2f) / max(1, cols))
                        val centerY = item.workspaceY ?: ((item.cellY + span / 2f) / max(1, rows))
                        val fit = child.getTag(R.id.tag_icon_fit) as? WorkspaceCanvas.IconFit
                        canvas.addView(child, WorkspaceCanvas.IconParams(centerX, centerY, cols, rows, fit, span))
                    }
                }
            }
            widgets = boundWidgets

            // Taps read the live canvas size like drops do, so a padding
            // change after bind can't skew where a tap-to-place lands.
            fun placement(rawX: Float, rawY: Float): FloatArray =
                workspacePlacement(canvas, state.prefs, rawX, rawY)

            var lastTouchX = 0f
            var lastTouchY = 0f
            val touchSlop = android.view.ViewConfiguration.get(canvas.context).scaledTouchSlop
            canvas.setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        lastTouchX = event.x
                        lastTouchY = event.y
                    }
                    // A press that drifts is a swipe, not a long-press. A
                    // View's long-press timer is only cancelled by the finger
                    // LEAVING the view, so without this a slow swipe across
                    // empty space opened edit mode halfway through - which
                    // then swallowed the lift the swipe was waiting for.
                    // Launcher3 cancels on slop the same way.
                    android.view.MotionEvent.ACTION_MOVE ->
                        if (hypot(event.x - lastTouchX, event.y - lastTouchY) > touchSlop) {
                            view.cancelLongPress()
                        }
                    // The lift of a stream the page took itself, before the
                    // click below runs: the wallpaper may want this tap
                    // (#379), and the page decides (onPageTap).
                    android.view.MotionEvent.ACTION_UP,
                    android.view.MotionEvent.ACTION_POINTER_UP -> canvas.onPageTap(event)
                }
                false
            }
            canvas.setOnClickListener {
                val p = placement(lastTouchX, lastTouchY)
                host.onCanvasTap(page, p[0].toInt(), p[1].toInt(), p[2], p[3])
            }

            canvas.setOnLongClickListener {
                host.onCanvasLongPress()
                true
            }
            // Drops arrive through the activity's drag layer, which finds the
            // page under the finger itself; the page tags itself so it can.
            canvas.setTag(R.id.tag_page, page)
            host.onPageBound(canvas)
        }
    }

    private companion object {
        const val MIN_WIDGET_SPAN = 0.5f
        const val TYPE_PAGE = 0
        const val TYPE_ADD_PAGE = 1
    }
}
