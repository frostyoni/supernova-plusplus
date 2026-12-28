package com.supernova.launcher.ui

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.launcher.R
import com.supernova.launcher.data.FeedBackgroundCodec
import com.supernova.launcher.data.FeedEdgeSide
import com.supernova.launcher.data.LaunchableApp
import com.supernova.launcher.data.LauncherPrefs
import com.supernova.launcher.data.Pref
import com.supernova.launcher.data.PrefWrite
import com.supernova.launcher.data.ShortcutPanelPages
import com.supernova.launcher.databinding.ActivityLauncherBinding
import com.supernova.launcher.databinding.ViewFeedPaneBinding
import com.supernova.launcher.databinding.ViewShortcutPanelBinding
import com.supernova.launcher.gesture.GestureAction
import com.supernova.launcher.gesture.GestureBinding
import com.supernova.launcher.gesture.GestureDefaults
import com.supernova.launcher.feed.CalendarCardSource
import com.supernova.launcher.feed.ContactsCardSource
import com.supernova.launcher.feed.FeedCard
import com.supernova.launcher.feed.FeedOrder
import com.supernova.launcher.feed.MediaCardSource
import com.supernova.launcher.feed.NotificationsCardSource
import com.supernova.launcher.feed.UsageCardSource
import com.supernova.launcher.ui.theme.Styles
import com.supernova.launcher.ui.theme.SurfaceId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

// Owns the feed page: a ViewStub-lazy sibling overlay pane on the workspace's
// left (never a page inside the pager's infinite-scroll trick), following the
// DrawerController pattern. Open paths: the OPEN_FEED action, the left-edge
// swipe (driven from LauncherActivity.dispatchTouchEvent through onTouch),
// and the pager's left overscroll. Card sources are strictly dormant while
// the pane is hidden.
//
// Cards: every enabled card is in the feed, pinned ones first, then the rest
// with the built-in cards among them, each group in the user's order
// (FeedOrder).
//
// A long-press picks a card up and a drag moves it within its group; let go
// where it was, it opens the card's menu instead (FeedCardDrag).
@Suppress("LargeClass", "LongParameterList")
class FeedController(
    private val binding: ActivityLauncherBinding,
    private val viewModel: LauncherViewModel,
    private val scope: CoroutineScope,
    private val cardBinder: CardViewBinder,
    private val host: Host,
    // Whether a swipe that started at (x, y) on the workspace may pull the
    // feed in like a pager page (first page, no wrap-around, nothing armed).
    private val canPullFromWorkspace: (x: Float, y: Float) -> Boolean = { _, _ -> false },
    // A long-press has armed an item drag (its menu is up): the gesture is
    // that drag's, wherever it started.
    private val itemDragArmed: () -> Boolean = { false },
    // Whether the feed is available now (the user's switch, overridden by
    // any active context's feed setting).
    private val feedAllowed: () -> Boolean = { viewModel.state.value.prefs.feedEnabled },
    // The shortcut panel page bound by the active context, if any.
    private val contextPanelPageFor: () -> Int? = { null }
) {

    // The wallpaper's blur behind the page (feedBgBlur), following how far
    // it is in. Set by the activity, which owns the window.
    var wallpaperBlur: WindowBlur.Source? = null

    interface Host {
        fun onOpenSearch()

        // The footer's Feed settings: the Feed page section.
        fun openFeedSettings()

        fun requestCalendarPermission()

        fun requestContactsPermission()

        // The media card reads sessions through notification access.
        fun requestMediaAccess()

        // A usage card row: the launcher's own launch path, so the tap counts
        // as a launch like any other.
        fun launchApp(app: LaunchableApp)

        fun openCalendarEvent(eventId: Long)

        fun openContact(contact: ContactsCardSource.Starred, anchor: View)

        // Add card: the add sheet (a widget, apps and shortcuts, the
        // ready-made cards). The empty page goes straight to either kind.
        fun addCard()

        fun addWidgetCard()

        fun addShortcutsCard()

        // The edge swipe action when the feed and shortcut panel are off.
        fun runEdgeAction(binding: GestureBinding)

        // Shortcut panel widgets: pick and bind one, host its view, remove it.
        fun addPanelWidget(page: Int)
        fun panelWidgetView(card: FeedCard): View?
        fun panelWidgetLabel(card: FeedCard): String?
        fun panelWidgetSettingsAvailable(card: FeedCard): Boolean
        fun openPanelWidgetSettings(card: FeedCard)
        fun removePanelWidget(card: FeedCard)
    }

    enum class TouchResult { PASS, TAKE_OVER, CONSUMED }

    private val context get() = binding.root.context

    var isOpen = false
        private set

    var isPanelOpen = false
        private set

    val isAnyOpen: Boolean get() = isOpen || isPanelOpen

    private var ui: ViewFeedPaneBinding? = null
    private var panelUi: ViewShortcutPanelBinding? = null
    private var shown = false
    private var pausedWhileHidden = false

    private val adapter = FeedAdapter(
        FeedAdapter.Callbacks(
            onGrantCalendar = { host.requestCalendarPermission() },
            onGrantContacts = { host.requestContactsPermission() },
            onOpenEvent = { id -> host.openCalendarEvent(id) },
            onOpenContact = { contact, view -> host.openContact(contact, view) },
            onOpenApp = { app -> host.launchApp(app) },
            appIcon = { app -> viewModel.appCatalog().iconFor(app) },
            onAddCard = { host.addCard() },
            onFeedSettings = { host.openFeedSettings() },
            onAddWidget = { host.addWidgetCard() },
            onAddShortcuts = { host.addShortcutsCard() },
            onShowBuiltIn = { key -> showBuiltIn(key) }
        ),
        cardBinder
    )

    // Sources exist from construction (cheap value objects) but touch no
    // system service until onShown.
    private val mediaSource = MediaCardSource(context.applicationContext)
    private val calendarSource = CalendarCardSource(context.applicationContext, scope)
    private val contactsSource = ContactsCardSource(context.applicationContext, scope)
    // The launch counts are a small map already in memory: the source only
    // ranks them against the apps that are visible now.
    private val usageSource = UsageCardSource(
        counts = { viewModel.launchCounts() },
        apps = { viewModel.visibleApps() }
    )
    // Read-only, and only from the access already granted for badges.
    private val notificationsSource = NotificationsCardSource(
        apps = { viewModel.visibleApps() },
        enabled = { com.supernova.launcher.notification.SupernovaNotificationListener.isEnabled(context) },
        userHash = { app ->
            viewModel.appCatalog().userForSerial(app.userSerial)?.hashCode() ?: 0
        }
    )
    private var collectJob: Job? = null

    // Swipe state. The drag path mutates translationX only - no allocations
    // per frame (the VelocityTracker is obtained once per gesture). Three
    // gestures share it: the left-edge swipe, the page-0 pull (both open the
    // pane under the finger) and, while open, a leftward swipe that drags it
    // back out - together they make the feed feel like the page before the
    // first.
    private var edgeTracking = false
    // Armed by the page-0 pull rather than the edge gutter.
    private var pullTracking = false
    // Armed while open: a swipe back toward the edge closes.
    private var closeTracking = false
    // With the shortcut panel on, an edge swipe inward while the feed is
    // open collapses back to the panel; without it this stays false.
    private var feedToPanelTracking = false
    private var feedToPanelActive = false
    private var dragging = false
    // Opening feed from the open shortcut panel: the panel fades with it.
    private var fromPanel = false
    // translationX at the drag's start (0 open, parked on the chosen edge).
    private var dragOrigin = 0f
    private var downX = 0f
    private var downY = 0f
    private var velocityTracker: VelocityTracker? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFlingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 4
    // The edge-side and direction of the gesture that is in progress.
    private var trackSide = FeedEdgeSide.LEFT
    private var trackInward = 1f

    // Shortcut panel drag state.
    private var panelEdgeTracking = false
    private var panelFeedTracking = false
    private var panelPageTracking = false
    private var panelPageSwiping = false
    private var panelDragging = false
    private var panelDragStart = 0f
    private var panelProgress = 0f
    private var panelTravel = 0
    private var panelOpen = false
    private var panelPage = 0
    private var contextPanelPage: Int? = null

    // Edge action fallback while the feed and shortcut panel are off.
    private var actionEdgeTracking = false
    private var actionEdgeActive = false
    private var actionEdgeBinding: GestureBinding? = null

    private var appliedStyle: List<Any?>? = null
    private var appliedEdgeSide: FeedEdgeSide? = null
    private var appliedPanelApps: Set<String>? = null
    private var appliedPanelWidgets: String? = null
    private var appliedPanelPages: Int? = null
    private var appliedImageKey: String? = null
    private var backgroundJob: Job? = null
    private var backgroundShown = false
    private var panelBgKey: String? = null
    private var panelBgJob: Job? = null
    private var panelBgShown = false

    // ---- Open / close ----------------------------------------------------

    fun open() {
        if (isOpen || dragging) return
        hidePanelForFeed()
        val pane = ensureInflated().root
        isOpen = true
        pausedWhileHidden = false
        beginShown()
        val side = edgeSide()
        pane.animate().cancel()
        pane.translationX = closedX(paneWidth(), side)
        pane.visibility = View.VISIBLE
        pane.doOnLayout {
            if (!isOpen) return@doOnLayout
            val closed = closedX(pane.width.coerceAtLeast(1), side)
            if (Animations.enabled(viewModel.state.value.prefs)) {
                if (pane.translationX != 0f) pane.translationX = closed
                val duration = Animations.duration(viewModel.state.value.prefs, OPEN_MS)
                pane.animate()
                    .translationX(0f)
                    .setDuration(duration)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
                animateHomeFade(1f, duration, DecelerateInterpolator())
            } else {
                pane.translationX = 0f
                applyHomeFade(1f)
            }
        }
    }

    // The search window opened from the feed's bar is see-through wherever the
    // drawer's surface or the bar's glass is, and the page must not show in it.
    fun setBehindSearch(behind: Boolean) {
        ui?.root?.alpha = if (behind) 0f else 1f
    }

    fun close() {
        closePanel()
        if (!isOpen && !dragging) return
        isOpen = false
        dragging = false
        fromPanel = false
        pausedWhileHidden = false
        stopTracking()
        endShown()
        val pane = ui?.root ?: return
        val closed = closedX(paneWidth(), edgeSide())
        pane.animate().cancel()
        if (Animations.enabled(viewModel.state.value.prefs)) {
            val duration = Animations.duration(viewModel.state.value.prefs, CLOSE_MS)
            // Said outright: the view's animator keeps whichever interpolator
            // it was last given, and that may be a swipe's settle.
            pane.animate()
                .translationX(closed)
                .setDuration(duration)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction {
                    if (!isOpen && !dragging) pane.visibility = View.GONE
                }
                .start()
            animateHomeFade(0f, duration, null)
        } else {
            pane.translationX = closed
            pane.visibility = View.GONE
            applyHomeFade(0f)
        }
    }

    // ---- Desktop fade -----------------------------------------------------
    //
    // The feed page shows dimmed wallpaper, never the home screen. The
    // pane's background is only a dim, so the desktop underneath fades out
    // in step with how far the pane is in (0 = parked, 1 = open).

    private val homeViews: List<View> by lazy {
        listOf(
            binding.workspacePager, binding.dockBar, binding.pageIndicator,
            binding.dockSwipeIndicator, binding.desktopSearchBar, binding.desktopSearchWidget
        )
    }
    private var homeAnimator: android.animation.ValueAnimator? = null

    private fun applyHomeFade(shown: Float) {
        homeAnimator?.cancel()
        drawShown(shown)
    }

    // How far the page is in: the desktop fades out under it and the
    // wallpaper blurs.
    private fun drawShown(shown: Float) {
        val alpha = 1f - shown.coerceIn(0f, 1f)
        for (view in homeViews) view.alpha = alpha
        wallpaperBlur?.setProgress(shown)
    }

    private fun animateHomeFade(shown: Float, duration: Long, interpolator: android.view.animation.Interpolator?) {
        homeAnimator?.cancel()
        if (duration == 0L) {
            applyHomeFade(shown)
            return
        }
        val from = 1f - binding.workspacePager.alpha
        homeAnimator = android.animation.ValueAnimator.ofFloat(from, shown).apply {
            this.duration = duration
            if (interpolator != null) this.interpolator = interpolator
            addUpdateListener { animator -> drawShown(animator.animatedValue as Float) }
            start()
        }
    }

    // ---- Edge swipe (fed by LauncherActivity.dispatchTouchEvent) ----

    // True while a swipe that began on the workspace may still become a
    // feed pull; the pager's overscroll opener stands down for it.
    val isTracking: Boolean get() = trackingAny || dragging || panelDragging || actionEdgeTracking || actionEdgeActive

    private val feedTracking: Boolean get() = edgeTracking || pullTracking || closeTracking
    private val panelTracking: Boolean get() = panelEdgeTracking || panelFeedTracking || panelPageTracking
    private val trackingAny: Boolean get() = feedTracking || panelTracking

    private fun edgeSide(): FeedEdgeSide = viewModel.state.value.prefs.feedEdgeSide

    private fun inwardSign(side: FeedEdgeSide): Float = FeedEdgeGeometry.inwardSign(side)

    private fun closedX(width: Int, side: FeedEdgeSide): Float =
        FeedEdgeGeometry.closedTranslation(width, side)

    private fun closedPanelX(width: Int, side: FeedEdgeSide): Float = closedX(width, side)

    private fun atEdge(x: Float, side: FeedEdgeSide): Boolean = FeedEdgeGeometry.atEdge(
        x, binding.root.width.coerceAtLeast(1), context.dp(EDGE_GUTTER_DP), side
    )

    private fun insidePanelRail(x: Float, side: FeedEdgeSide): Boolean {
        val railWidth = panelUi?.shortcutPanelRail?.width?.takeIf { it > 0 } ?: panelWidthPx()
        val width = binding.root.width.coerceAtLeast(1)
        return if (side == FeedEdgeSide.RIGHT) x >= width - railWidth else x <= railWidth
    }

    fun onTouch(ev: MotionEvent): TouchResult {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                edgeTracking = false
                pullTracking = false
                closeTracking = false
                panelEdgeTracking = false
                panelFeedTracking = false
                panelPageTracking = false
                panelPageSwiping = false
                feedToPanelTracking = false
                feedToPanelActive = false
                actionEdgeTracking = false
                actionEdgeActive = false
                actionEdgeBinding = null
                dragging = false
                panelDragging = false
                val prefs = viewModel.state.value.prefs
                val allowed = feedAllowed()
                val side = prefs.feedEdgeSide
                trackSide = side
                trackInward = inwardSign(side)
                val edge = atEdge(ev.x, side)
                val edgeOwned = prefs.feedEdgeSwipe && allowed
                if (isOpen) {
                    // Swipe back toward the edge closes, whatever opened the
                    // feed and even when edge swipes themselves are off.
                    closeTracking = true
                    feedToPanelTracking = prefs.feedShortcutPanel && prefs.feedEdgeSwipe && edge
                } else if (panelOpen) {
                    val pages = panelPageCount()
                    val onEdge = atEdge(ev.x, side)
                    val inRail = insidePanelRail(ev.x, side)
                    panelFeedTracking = prefs.feedShortcutPanel && prefs.feedEdgeSwipe &&
                        (pages <= 1 || onEdge)
                    panelPageTracking = pages > 1 && inRail && !onEdge
                } else if (!edgeOwned) {
                    val binding = prefs.feedEdgeAction.takeIf { it.isNotBlank() }
                        ?.let(GestureDefaults::decodeBinding)
                    if (edge && binding != null && binding.action != GestureAction.NONE) {
                        actionEdgeTracking = true
                        actionEdgeBinding = binding
                        downX = ev.x
                        downY = ev.y
                        velocityTracker = VelocityTracker.obtain().also { it.addMovement(ev) }
                    }
                    if (actionEdgeTracking) return TouchResult.PASS
                    if (!allowed) return TouchResult.PASS
                    pullTracking = canPullFromWorkspace(ev.x, ev.y)
                } else if (edge && prefs.feedEdgeSwipe) {
                    if (prefs.feedShortcutPanel) panelEdgeTracking = true else edgeTracking = true
                } else {
                    pullTracking = canPullFromWorkspace(ev.x, ev.y)
                }
                if (trackingAny) {
                    downX = ev.x
                    downY = ev.y
                    velocityTracker = VelocityTracker.obtain().also { it.addMovement(ev) }
                }
                return TouchResult.PASS
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // A second finger is a pinch or a two-finger gesture, never
                // a page pull.
                if (!dragging && !panelDragging) stopTracking()
                return if (dragging || panelDragging) TouchResult.CONSUMED else TouchResult.PASS
            }
            MotionEvent.ACTION_MOVE -> {
                if (panelPageSwiping) {
                    velocityTracker?.addMovement(ev)
                    return TouchResult.CONSUMED
                }
                if (feedToPanelActive) {
                    velocityTracker?.addMovement(ev)
                    return TouchResult.CONSUMED
                }
                if (panelDragging) {
                    velocityTracker?.addMovement(ev)
                    dragPanelTo(ev.x)
                    return TouchResult.CONSUMED
                }
                if (dragging) {
                    velocityTracker?.addMovement(ev)
                    dragTo(ev.x)
                    return TouchResult.CONSUMED
                }
                if (actionEdgeActive) {
                    velocityTracker?.addMovement(ev)
                    return TouchResult.CONSUMED
                }
                // A card picked up in the pane is being moved: a sideways
                // drift is that card's, not a swipe closing the pane.
                if (cardDrag.holding) {
                    stopTracking()
                    return TouchResult.PASS
                }
                if (feedToPanelTracking && isOpen) {
                    velocityTracker?.addMovement(ev)
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    val inward = dx * trackInward
                    if (inward > touchSlop && inward > abs(dy) * DIRECTION_BIAS) {
                        feedToPanelTracking = false
                        feedToPanelActive = true
                        collapseFeedToPanel()
                        return TouchResult.CONSUMED
                    }
                }
                if (panelPageTracking && panelOpen) {
                    velocityTracker?.addMovement(ev)
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    if (abs(dx) > touchSlop && abs(dx) > abs(dy) * DIRECTION_BIAS) {
                        panelPageTracking = false
                        panelPageSwiping = true
                        return TouchResult.TAKE_OVER
                    }
                    if (abs(dy) > touchSlop && abs(dy) >= abs(dx)) stopTracking()
                    return TouchResult.PASS
                }
                if (panelFeedTracking && panelOpen) {
                    velocityTracker?.addMovement(ev)
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    val inward = dx * trackInward
                    if (inward > touchSlop && inward > abs(dy) * DIRECTION_BIAS) {
                        if (itemDragArmed()) {
                            stopTracking()
                            return TouchResult.PASS
                        }
                        startDrag(ev.x, fromPanel = true)
                        return TouchResult.TAKE_OVER
                    }
                    if (-inward > touchSlop && -inward > abs(dy) * DIRECTION_BIAS) {
                        startPanelCloseDrag(ev.x)
                        return TouchResult.TAKE_OVER
                    }
                    if (abs(dy) > touchSlop && abs(dy) >= abs(inward)) stopTracking()
                    return TouchResult.PASS
                }
                if (actionEdgeTracking) {
                    velocityTracker?.addMovement(ev)
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    val towards = dx * trackInward
                    if (towards > touchSlop && towards > abs(dy) * DIRECTION_BIAS) {
                        actionEdgeActive = true
                        actionEdgeTracking = false
                        return TouchResult.TAKE_OVER
                    }
                    if ((abs(dy) > touchSlop && abs(dy) >= towards) || -towards > touchSlop) {
                        stopTracking()
                    }
                    return TouchResult.PASS
                }
                if (trackingAny) {
                    velocityTracker?.addMovement(ev)
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    // An open feed closes the way it came in; every other
                    // armed gesture opens inward.
                    val towards = if (closeTracking) -dx * trackInward else dx * trackInward
                    // ViewPager's rule: horizontal wins only when it clearly
                    // dominates (2:1), so a vertical swipe that drifts
                    // sideways never becomes a feed drag.
                    if (towards > touchSlop && towards > abs(dy) * DIRECTION_BIAS) {
                        // Re-check at the takeover: a long-press may have
                        // armed an item drag since the down.
                        if ((pullTracking && !canPullFromWorkspace(downX, downY)) || itemDragArmed()) {
                            stopTracking()
                            return TouchResult.PASS
                        }
                        when {
                            panelEdgeTracking -> startPanelDrag(ev.x)
                            panelFeedTracking -> startDrag(ev.x, fromPanel = true)
                            else -> startDrag(ev.x, fromPanel = false)
                        }
                        return TouchResult.TAKE_OVER
                    }
                    // Decided vertical (or moving the wrong way): this swipe
                    // is no longer ours, whatever it does later.
                    if ((abs(dy) > touchSlop && abs(dy) >= towards) || -towards > touchSlop) {
                        stopTracking()
                    }
                }
                return TouchResult.PASS
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val cancelled = ev.actionMasked == MotionEvent.ACTION_CANCEL
                if (panelPageSwiping) {
                    panelPageSwiping = false
                    val velocity = xVelocity()
                    recycleVelocityTracker()
                    if (!cancelled) {
                        val dx = ev.x - downX
                        val fling = context.dp(PANEL_PAGE_SWIPE_DP)
                        val direction = when {
                            velocity < -minFlingVelocity || dx < -fling -> 1
                            velocity > minFlingVelocity || dx > fling -> -1
                            else -> 0
                        }
                        if (direction != 0) {
                            val target = (panelPage + direction).coerceIn(0, panelPageCount() - 1)
                            if (target != panelPage) setPanelPage(target, direction)
                        }
                    }
                    return TouchResult.CONSUMED
                }
                if (feedToPanelActive) {
                    feedToPanelActive = false
                    stopTracking()
                    return TouchResult.CONSUMED
                }
                if (panelDragging) {
                    settlePanel(cancelled)
                    return TouchResult.CONSUMED
                }
                if (dragging) {
                    settle(cancelled)
                    return TouchResult.CONSUMED
                }
                if (actionEdgeActive) {
                    actionEdgeActive = false
                    actionEdgeTracking = false
                    val binding = actionEdgeBinding
                    actionEdgeBinding = null
                    recycleVelocityTracker()
                    if (!cancelled && binding != null) host.runEdgeAction(binding)
                    return TouchResult.CONSUMED
                }
                stopTracking()
                return TouchResult.PASS
            }
        }
        return if (dragging || panelDragging || actionEdgeActive) TouchResult.CONSUMED else TouchResult.PASS
    }

    private fun stopTracking() {
        edgeTracking = false
        pullTracking = false
        closeTracking = false
        panelEdgeTracking = false
        panelFeedTracking = false
        panelPageTracking = false
        panelPageSwiping = false
        feedToPanelTracking = false
        actionEdgeTracking = false
        actionEdgeActive = false
        actionEdgeBinding = null
        recycleVelocityTracker()
    }

    // ---- Shortcut panel drag ----

    private fun startPanelDrag(currentX: Float) {
        panelDragging = true
        panelDragStart = 0f
        panelEdgeTracking = false
        panelFeedTracking = false
        preparePanelPage()
        val panel = ensurePanelInflated()
        rebuildPanelWidgets()
        rebuildPanelIcons()
        rebuildPanelDots()
        val rail = panel.shortcutPanelRail
        val root = panel.root
        root.animate().cancel()
        rail.animate().cancel()
        root.visibility = View.VISIBLE
        root.alpha = 1f
        layoutPanel(trackSide)
        panelTravel = rail.width.takeIf { it > 0 } ?: panelWidthPx()
        rail.translationX = closedPanelX(panelTravel, trackSide)
        dragPanelTo(currentX)
    }

    private fun startPanelCloseDrag(currentX: Float) {
        panelDragging = true
        panelDragStart = 1f
        panelEdgeTracking = false
        panelFeedTracking = false
        val panel = ensurePanelInflated()
        val rail = panel.shortcutPanelRail
        val root = panel.root
        root.animate().cancel()
        rail.animate().cancel()
        root.visibility = View.VISIBLE
        root.alpha = 1f
        layoutPanel(trackSide)
        panelTravel = rail.width.takeIf { it > 0 } ?: panelWidthPx()
        rail.translationX = 0f
        dragPanelTo(currentX)
    }

    private fun dragPanelTo(x: Float) {
        val panel = panelUi ?: return
        val width = panelTravel.coerceAtLeast(1)
        val dx = (x - downX) * trackInward
        val progress = (panelDragStart + dx / width).coerceIn(0f, 1f)
        panelProgress = progress
        panel.shortcutPanelRail.translationX = closedPanelX(width, trackSide) * (1f - progress)
    }

    private fun settlePanel(cancelled: Boolean) {
        panelDragging = false
        val panel = panelUi ?: return
        val tracker = velocityTracker
        var xVelocity = 0f
        if (tracker != null) {
            tracker.computeCurrentVelocity(1000)
            xVelocity = tracker.xVelocity
        }
        recycleVelocityTracker()
        val width = panelTravel.coerceAtLeast(1).toFloat()
        val towards = xVelocity * trackInward
        val shouldOpen = when {
            cancelled -> panelOpen
            towards > minFlingVelocity -> true
            towards < -minFlingVelocity -> false
            else -> panelProgress > PANEL_OPEN_THRESHOLD
        }
        val closed = closedPanelX(width.toInt(), trackSide)
        val target = if (shouldOpen) 0f else closed
        fun finish() {
            panelOpen = shouldOpen
            isPanelOpen = shouldOpen
            panelProgress = if (shouldOpen) 1f else 0f
            panel.root.alpha = 1f
            panel.root.visibility = if (shouldOpen) View.VISIBLE else View.GONE
            panel.shortcutPanelRail.translationX = target
        }
        if (Animations.enabled(viewModel.state.value.prefs)) {
            panel.shortcutPanelRail.animate()
                .translationX(target)
                .setDuration(if (shouldOpen) OPEN_MS else CLOSE_MS)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction { finish() }
                .start()
        } else {
            panel.shortcutPanelRail.translationX = target
            finish()
        }
    }

    // Edge swipe inward with the feed open and the shortcut panel enabled:
    // slide the feed back out and bring the panel back at the same edge.
    private fun collapseFeedToPanel() {
        stopTracking()
        val pane = ui?.root ?: return
        val side = edgeSide()
        val closed = closedX(paneWidth(), side)
        dragging = false
        isOpen = false
        fromPanel = false
        pausedWhileHidden = false
        endShown()
        pane.animate().cancel()
        val duration = if (Animations.enabled(viewModel.state.value.prefs)) {
            Animations.duration(viewModel.state.value.prefs, CLOSE_MS)
        } else {
            0L
        }
        if (duration > 0L) {
            pane.animate()
                .translationX(closed)
                .setDuration(duration)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction { if (!isOpen && !dragging) pane.visibility = View.GONE }
                .start()
            animateHomeFade(0f, duration, null)
        } else {
            pane.translationX = closed
            pane.visibility = View.GONE
            applyHomeFade(0f)
        }
        panelOpen = true
        isPanelOpen = true
        panelProgress = 1f
        preparePanelPage()
        val panel = ensurePanelInflated()
        rebuildPanelWidgets()
        rebuildPanelIcons()
        rebuildPanelDots()
        panel.root.animate().cancel()
        panel.root.visibility = View.VISIBLE
        panel.root.alpha = 1f
        layoutPanel(side)
        panel.shortcutPanelRail.translationX = 0f
    }

    fun closePanel() {
        if (!panelOpen && !panelDragging && panelUi == null) return
        panelDragging = false
        panelProgress = 0f
        panelOpen = false
        isPanelOpen = false
        val panel = panelUi ?: return
        panel.root.animate().cancel()
        panel.shortcutPanelRail.animate().cancel()
        panel.root.visibility = View.GONE
        panel.root.alpha = 1f
        panel.shortcutPanelRail.translationX =
            closedPanelX(panelTravel.takeIf { it > 0 } ?: panelWidthPx(), edgeSide())
    }

    private fun hidePanelForFeed() {
        if (panelUi == null) {
            panelOpen = false
            isPanelOpen = false
            return
        }
        closePanel()
    }

    private fun ensurePanelInflated(): ViewShortcutPanelBinding {
        panelUi?.let { return it }
        val root = binding.shortcutPanelStub.inflate()
        val panel = ViewShortcutPanelBinding.bind(root)
        panelUi = panel
        root.setBackgroundColor(PANEL_SCRIM)
        root.setOnClickListener { closePanel() }
        panel.shortcutPanelRail.setOnClickListener { }
        panel.shortcutPanelAdd.setOnClickListener { choosePanelAdd() }
        // System bars safe area goes on the content column: the background
        // image and shade still reach behind the status/navigation bars.
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val pad = context.dp(8)
            panel.shortcutPanelContent.setPadding(0, bars.top + pad, 0, bars.bottom + pad)
            insets
        }
        root.requestApplyInsets()
        rebuildPanelWidgets()
        rebuildPanelIcons()
        rebuildPanelDots()
        layoutPanel(edgeSide())
        stylePanel()
        root.visibility = View.GONE
        return panel
    }

    @SuppressLint("RtlHardcoded")
    private fun layoutPanel(side: FeedEdgeSide) {
        val rail = panelUi?.shortcutPanelRail ?: return
        val params = rail.layoutParams as? FrameLayout.LayoutParams ?: return
        val width = panelWidthPx()
        params.gravity = if (side == FeedEdgeSide.RIGHT) Gravity.RIGHT else Gravity.LEFT
        params.width = width
        rail.layoutParams = params
        if (!panelDragging) {
            rail.translationX = if (panelOpen) 0f else closedPanelX(width, side)
        }
    }

    private fun panelWidthPx(): Int {
        val screen = binding.root.width.takeIf { it > 0 }
            ?: context.resources.displayMetrics.widthPixels
        return if (viewModel.shortcutPanelWidgets().isNotEmpty()) {
            minOf(
                context.dp(PANEL_WIDGET_WIDTH_DP),
                (screen * PANEL_WIDGET_SCREEN_FRACTION).toInt().coerceAtLeast(context.dp(PANEL_WIDTH_DP))
            )
        } else {
            context.dp(PANEL_WIDTH_DP)
        }
    }

    private fun choosePanelAdd() {
        val items = arrayOf(
            context.getString(R.string.shortcut_panel_add_apps),
            context.getString(R.string.shortcut_panel_add_widget)
        )
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.shortcut_panel_add)
            .setItems(items) { _, which ->
                if (which == 0) chooseShortcutApps() else host.addPanelWidget(panelPage)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun stylePanel() {
        val panel = panelUi ?: return
        val prefs = viewModel.state.value.prefs
        val resolved = Styles.resolve(context, prefs)
        val cards = resolved.of(SurfaceId.CARDS)
        val hasImage = prefs.feedPanelBgImage.isNotBlank()
        val customColor = prefs.feedPanelShadeColor.isNotBlank()
        val shade = LabelStyler.parseColor(
            prefs.feedPanelShadeColor,
            if (hasImage) PANEL_SHADE_DEFAULT else Color.TRANSPARENT
        )
        val base = when {
            hasImage -> Color.TRANSPARENT
            customColor -> shade
            else -> cards.surface
        }
        (panel.shortcutPanelRail.background?.mutate() as? GradientDrawable)?.setColor(base)
        panel.shortcutPanelRail.clipToOutline = true
        panel.shortcutPanelShade.setBackgroundColor(if (hasImage) shade else Color.TRANSPARENT)
        panel.shortcutPanelShade.visibility =
            if (hasImage && Color.alpha(shade) > 0) View.VISIBLE else View.GONE
        applyPanelBackground(panel, prefs, hasImage)
        panel.shortcutPanelAdd.setColorFilter(panelTextColor(prefs, hasImage, shade, cards.text))
    }

    private fun panelTextColor(prefs: LauncherPrefs, hasImage: Boolean, shade: Int, defaultText: Int): Int {
        if (!hasImage && prefs.feedPanelShadeColor.isEmpty()) return defaultText
        return when {
            Color.alpha(shade) >= HALF_ALPHA ->
                if (luminance(shade or OPAQUE) >= DARK_TEXT_LUMINANCE) Color.BLACK else Color.WHITE
            hasImage -> Color.WHITE
            else -> defaultText
        }
    }

    private fun applyPanelBackground(panel: ViewShortcutPanelBinding, prefs: LauncherPrefs, hasImage: Boolean) {
        if (!hasImage) {
            panelBgJob?.cancel()
            panelBgJob = null
            panelBgKey = ""
            panelBgShown = false
            panel.shortcutPanelBgImage.setImageDrawable(null)
            panel.shortcutPanelBgImage.visibility = View.GONE
            return
        }
        val encoded = prefs.feedPanelBgImage
        if (encoded == panelBgKey && panelBgShown) {
            applyPanelImageBlur(panel, prefs.feedPanelBgBlur)
            return
        }
        panelBgKey = encoded
        panelBgJob?.cancel()
        panelBgJob = scope.launch {
            val bitmap = withContext(Dispatchers.Default) { FeedBackgroundCodec.decode(encoded) }
            if (panelUi !== panel || panelBgKey != encoded) return@launch
            if (bitmap == null) {
                panelBgShown = false
                panel.shortcutPanelBgImage.visibility = View.GONE
            } else {
                panelBgShown = true
                panel.shortcutPanelBgImage.setImageBitmap(bitmap)
                panel.shortcutPanelBgImage.visibility = View.VISIBLE
                applyPanelImageBlur(panel, viewModel.state.value.prefs.feedPanelBgBlur)
            }
        }
    }

    private fun applyPanelImageBlur(panel: ViewShortcutPanelBinding, percent: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val radius = context.resources.displayMetrics.density *
            (percent.coerceIn(0, Pref.BG_BLUR_MAX) / PERCENT_MAX_F * IMAGE_BLUR_MAX_DP)
        panel.shortcutPanelBgImage.setRenderEffect(
            if (percent <= 0 || radius <= 0f) null
            else RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
        )
    }

    private fun panelPageCount(): Int =
        viewModel.state.value.prefs.feedShortcutPages.coerceIn(1, ShortcutPanelPages.MAX_PAGES)

    private fun panelPageApps(prefs: LauncherPrefs): Set<String> =
        ShortcutPanelPages.appsOnPage(prefs.feedShortcutApps, prefs.feedShortcutAppPages, panelPage)

    private fun panelWidgetsKey(): String {
        val widgets = viewModel.shortcutPanelWidgets()
        return "$panelPage|" + widgets.joinToString("|") {
            "${it.id}:${it.appWidgetId}:${it.shortcutPanelPage}:${it.widgetHeight}"
        }
    }

    private fun preparePanelPage() {
        val pages = panelPageCount()
        val bound = contextPanelPage ?: contextPanelPageFor()?.takeIf { it in 0 until pages }
        if (bound != null) contextPanelPage = bound
        panelPage = (bound ?: panelPage).coerceIn(0, pages - 1)
    }

    // Contexts can bind a shortcut panel page like a dock page. Switching
    // stays on the panel, and ending the context returns to the main page if
    // the user has not swiped elsewhere.
    fun onContextPanelPage(page: Int?) {
        val pages = panelPageCount()
        val valid = page?.takeIf { it in 0 until pages }
        if (valid == contextPanelPage) return
        val wasOnContext = contextPanelPage != null && panelPage == contextPanelPage
        contextPanelPage = valid
        val target = when {
            valid != null -> valid
            wasOnContext -> 0
            else -> panelPage
        }
        if (target != panelPage) setPanelPage(target, if (valid != null) 1 else -1)
    }

    private fun setPanelPage(page: Int, direction: Int = 0) {
        val target = page.coerceIn(0, panelPageCount() - 1)
        if (target == panelPage) return
        panelPage = target
        val panel = panelUi ?: return
        rebuildPanelWidgets()
        rebuildPanelIcons()
        rebuildPanelDots()
        val scroll = panel.shortcutPanelScroll
        scroll.animate().cancel()
        if (direction != 0 && Animations.enabled(viewModel.state.value.prefs)) {
            scroll.translationX = (if (direction > 0) 1f else -1f) * scroll.width * PANEL_PAGE_SLIDE
            scroll.alpha = 0f
            scroll.animate()
                .translationX(0f)
                .alpha(1f)
                .setDuration(OPEN_MS)
                .setInterpolator(DecelerateInterpolator())
                .start()
        } else {
            scroll.translationX = 0f
            scroll.alpha = 1f
        }
    }

    private fun rebuildPanelDots() {
        val panel = panelUi ?: return
        val pages = panelPageCount()
        appliedPanelPages = pages
        val dots = panel.shortcutPanelDots
        dots.removeAllViews()
        dots.visibility = if (pages > 1) View.VISIBLE else View.GONE
        if (pages <= 1) return
        val text = panelForegroundColor(viewModel.state.value.prefs)
        val inactive = (text and PANEL_RGB_MASK) or (PANEL_DOT_INACTIVE_ALPHA shl 24)
        val size = context.dp(PANEL_DOT_DP)
        val touch = context.dp(PANEL_DOT_TOUCH_DP)
        for (i in 0 until pages) {
            val dot = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (i == panelPage) text else inactive)
                }
            }
            val hit = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(touch, touch)
                contentDescription = context.getString(R.string.shortcut_panel_page, i + 1, pages)
                isClickable = true
                addView(dot, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
                setOnClickListener {
                    if (i != panelPage) setPanelPage(i, if (i > panelPage) 1 else -1)
                }
            }
            dots.addView(hit)
        }
    }

    private fun panelForegroundColor(prefs: LauncherPrefs): Int {
        val cards = Styles.resolve(context, prefs).of(SurfaceId.CARDS)
        val hasImage = prefs.feedPanelBgImage.isNotBlank()
        val shade = LabelStyler.parseColor(
            prefs.feedPanelShadeColor,
            if (hasImage) PANEL_SHADE_DEFAULT else Color.TRANSPARENT
        )
        return panelTextColor(prefs, hasImage, shade, cards.text)
    }

    private fun rebuildPanelWidgets() {
        val panel = panelUi ?: return
        val key = panelWidgetsKey()
        if (key == appliedPanelWidgets) return
        appliedPanelWidgets = key
        val widgets = viewModel.shortcutPanelWidgets()
            .filter { it.shortcutPanelPage.coerceAtLeast(0) == panelPage }
        panel.shortcutPanelWidgets.removeAllViews()
        panel.shortcutPanelWidgets.visibility = if (widgets.isEmpty()) View.GONE else View.VISIBLE
        widgets.forEach { panel.shortcutPanelWidgets.addView(panelWidgetFrame(it)) }
    }

    private fun panelWidgetFrame(card: FeedCard): FrameLayout {
        val side = context.dp(PANEL_WIDGET_SIDE_DP)
        val gap = context.dp(PANEL_WIDGET_GAP_DP)
        val frame = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                context.dp(card.widgetHeight)
            ).apply {
                setMargins(side, 0, side, gap)
            }
        }
        val hosted = host.panelWidgetView(card)
        frame.setOnLongClickListener {
            showPanelWidgetControls(card)
            true
        }
        if (hosted != null) {
            (hosted.parent as? ViewGroup)?.removeView(hosted)
            hosted.setOnLongClickListener {
                showPanelWidgetControls(card)
                true
            }
            frame.addView(
                hosted,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        } else {
            frame.addView(
                TextView(context).apply {
                    text = context.getString(R.string.shortcut_panel_widget_unavailable)
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                },
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
        frame.addView(panelWidgetControl(card))
        return frame
    }

    private fun panelWidgetControl(card: FeedCard): ImageView {
        val controlSize = context.dp(PANEL_WIDGET_CONTROL_DP)
        val controlPad = context.dp(PANEL_WIDGET_CONTROL_PAD_DP)
        val controlMargin = context.dp(PANEL_WIDGET_CONTROL_MARGIN_DP)
        return ImageView(context).apply {
            setImageResource(R.drawable.ic_more_vert)
            contentDescription = context.getString(R.string.shortcut_panel_widget_controls)
            setColorFilter(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(PANEL_REMOVE_BG)
            }
            setPadding(controlPad, controlPad, controlPad, controlPad)
            layoutParams = FrameLayout.LayoutParams(
                controlSize, controlSize, Gravity.TOP or Gravity.END
            ).apply {
                setMargins(0, controlMargin, controlMargin, 0)
            }
            setOnClickListener { showPanelWidgetControls(card) }
        }
    }

    @Suppress("LongMethod", "CyclomaticComplexMethod")
    private fun showPanelWidgetControls(card: FeedCard) {
        var height = card.widgetHeight
        val pad = context.dp(PANEL_CONTROLS_PAD_DP)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, context.dp(PANEL_CONTROLS_TOP_DP), pad, 0)
        }
        val label = host.panelWidgetLabel(card) ?: context.getString(R.string.widget)
        column.addView(
            TextView(context).apply {
                text = label
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, PANEL_CONTROLS_TITLE_SP)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }
        )
        val heightValue = TextView(context).apply {
            text = context.getString(R.string.card_widget_height_value, height)
        }
        val heightRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, context.dp(12), 0, 0)
        }
        heightRow.addView(
            TextView(context).apply { text = context.getString(R.string.card_height) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        heightRow.addView(heightValue)
        column.addView(heightRow)
        val step = FeedCard.WIDGET_HEIGHT_STEP_DP
        val max = (FeedCard.WIDGET_HEIGHT_MAX_DP - FeedCard.WIDGET_HEIGHT_MIN_DP) / step
        val seek = android.widget.SeekBar(context).apply {
            this.max = max
            progress = ((height - FeedCard.WIDGET_HEIGHT_MIN_DP) / step).coerceIn(0, max)
        }
        seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: android.widget.SeekBar, progress: Int, fromUser: Boolean) {
                height = FeedCard.WIDGET_HEIGHT_MIN_DP + progress * step
                heightValue.text = context.getString(R.string.card_widget_height_value, height)
            }
            override fun onStartTrackingTouch(bar: android.widget.SeekBar) = Unit
            override fun onStopTrackingTouch(bar: android.widget.SeekBar) {
                persistPanelWidgetHeight(card, height)
            }
        })
        column.addView(seek)
        var dialog: androidx.appcompat.app.AlertDialog? = null
        if (host.panelWidgetSettingsAvailable(card)) {
            column.addView(
                MaterialButton(
                    context, null,
                    com.google.android.material.R.attr.materialButtonOutlinedStyle
                ).apply {
                    text = context.getString(R.string.widget_settings)
                    setOnClickListener {
                        persistPanelWidgetHeight(card, height)
                        dialog?.dismiss()
                        host.openPanelWidgetSettings(card)
                    }
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = context.dp(8) }
            )
        }
        if (panelPageCount() > 1) {
            column.addView(
                MaterialButton(
                    context, null,
                    com.google.android.material.R.attr.materialButtonOutlinedStyle
                ).apply {
                    text = context.getString(R.string.shortcut_panel_widget_move)
                    setOnClickListener {
                        persistPanelWidgetHeight(card, height)
                        dialog?.dismiss()
                        showPanelWidgetMove(card, height)
                    }
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = context.dp(8) }
            )
        }
        val scroll = android.widget.ScrollView(context).apply { addView(column) }
        dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.shortcut_panel_widget_controls)
            .setView(scroll)
            .setPositiveButton(R.string.ok) { _, _ -> persistPanelWidgetHeight(card, height) }
            .setNegativeButton(R.string.shortcut_panel_remove_app) { _, _ -> host.removePanelWidget(card) }
            .show()
    }

    private fun persistPanelWidgetHeight(card: FeedCard, height: Int) {
        if (height == card.widgetHeight) return
        viewModel.upsertFeedCard(card.copy(widgetHeightDp = height))
    }

    private fun showPanelWidgetMove(card: FeedCard, height: Int) {
        val pages = panelPageCount()
        val current = card.shortcutPanelPage.coerceIn(0, pages - 1)
        val targets = (0 until pages).filter { it != current }
        val labels = targets.map {
            context.getString(R.string.shortcut_panel_page_option, it + 1)
        }.toTypedArray()
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.shortcut_panel_widget_move)
            .setItems(labels) { _, which ->
                viewModel.upsertFeedCard(
                    card.copy(widgetHeightDp = height, shortcutPanelPage = targets[which])
                )
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun rebuildPanelIcons() {
        val panel = panelUi ?: return
        val prefs = viewModel.state.value.prefs
        val pageKeys = panelPageApps(prefs)
        appliedPanelApps = pageKeys
        panel.shortcutPanelIcons.removeAllViews()
        if (pageKeys.isEmpty()) return
        val apps = viewModel.appsForPicking().associateBy(::appKey)
        val chosen = pageKeys.mapNotNull(apps::get).sortedBy { it.label.lowercase() }
        val wide = viewModel.shortcutPanelWidgets().isNotEmpty()
        val size = context.dp(PANEL_ICON_DP)
        val gap = context.dp(PANEL_ICON_GAP_DP)
        val edge = context.dp(PANEL_ICON_EDGE_DP)
        val available = panelWidthPx() - context.dp(PANEL_WIDGET_SIDE_DP) * 2
        val columns = if (wide) {
            (available / (size + edge * 2)).coerceIn(1, PANEL_WIDGET_COLUMNS)
        } else {
            1
        }
        chosen.chunked(columns).forEach { rowApps ->
            panel.shortcutPanelIcons.addView(panelIconRow(rowApps, size, gap, edge))
        }
    }

    private fun panelIconRow(
        rowApps: List<LaunchableApp>,
        size: Int,
        gap: Int,
        edge: Int
    ): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        rowApps.forEach { app ->
            row.addView(
                panelIcon(app),
                LinearLayout.LayoutParams(size, size).apply {
                    setMargins(edge, 0, edge, gap)
                }
            )
        }
        return row
    }

    private fun panelIcon(app: LaunchableApp): ImageView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        val pad = context.dp(PANEL_ICON_PADDING_DP)
        setPadding(pad, pad, pad, pad)
        contentDescription = app.label
        tooltipText = app.label
        setImageDrawable(viewModel.appCatalog().iconFor(app))
        val tv = android.util.TypedValue()
        if (context.theme.resolveAttribute(
                android.R.attr.selectableItemBackgroundBorderless, tv, true
            )
        ) {
            setBackgroundResource(tv.resourceId)
        }
        isClickable = true
        setOnLongClickListener {
            showPanelAppMenu(app)
            true
        }
        setOnClickListener {
            closePanel()
            host.launchApp(app)
        }
    }

    private fun showPanelAppMenu(app: LaunchableApp) {
        val pages = panelPageCount()
        val targets = (0 until pages).filter { it != panelPage }
        val labels = buildList {
            add(context.getString(R.string.shortcut_panel_remove_app))
            targets.forEach { add(context.getString(R.string.shortcut_panel_move_to_page, it + 1)) }
        }.toTypedArray()
        MaterialAlertDialogBuilder(context)
            .setTitle(app.label)
            .setItems(labels) { _, which ->
                val prefs = viewModel.state.value.prefs
                val key = appKey(app)
                if (which == 0) {
                    val (nextApps, nextPages) = ShortcutPanelPages.removeApp(
                        prefs.feedShortcutApps, prefs.feedShortcutAppPages, key
                    )
                    viewModel.setAll(
                        listOf(
                            PrefWrite(Pref.feedShortcutApps, nextApps),
                            PrefWrite(Pref.feedShortcutAppPages, nextPages)
                        )
                    )
                    Toast.makeText(
                        context,
                        context.getString(R.string.shortcut_panel_app_removed, app.label),
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    val target = targets[which - 1]
                    val (nextApps, nextPages) = ShortcutPanelPages.moveApp(
                        prefs.feedShortcutApps, prefs.feedShortcutAppPages, key, target
                    )
                    viewModel.setAll(
                        listOf(
                            PrefWrite(Pref.feedShortcutApps, nextApps),
                            PrefWrite(Pref.feedShortcutAppPages, nextPages)
                        )
                    )
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun appKey(app: LaunchableApp): String =
        "${app.userSerial}/${app.packageName}/${app.className}"

    private fun chooseShortcutApps() {
        val apps = viewModel.appsForPicking().sortedBy { it.label.lowercase() }
        val prefs = viewModel.state.value.prefs
        val current = prefs.feedShortcutApps
        val currentPages = prefs.feedShortcutAppPages
        val pageKeys = ShortcutPanelPages.appsOnPage(current, currentPages, panelPage)
        val checked = BooleanArray(apps.size) { appKey(apps[it]) in pageKeys }
        val title = if (panelPageCount() > 1) {
            context.getString(R.string.shortcut_panel_choose_title_page, panelPage + 1)
        } else {
            context.getString(R.string.shortcut_panel_choose_title)
        }
        AppChecklist(
            context, apps, checked,
            iconFor = { viewModel.appCatalog().iconFor(it) },
            labelOf = { it.label }
        ).show(title) { ticks ->
            val selected = LinkedHashSet<String>()
            apps.forEachIndexed { index, app -> if (ticks[index]) selected += appKey(app) }
            val (nextApps, nextPages) = ShortcutPanelPages.replacePage(
                current, currentPages, panelPage, selected
            )
            viewModel.setAll(
                listOf(
                    PrefWrite(Pref.feedShortcutApps, nextApps),
                    PrefWrite(Pref.feedShortcutAppPages, nextPages)
                )
            )
        }
    }

    // ---- Feed pane drag ----

    private fun startDrag(currentX: Float, fromPanel: Boolean = false) {
        dragging = true
        edgeTracking = false
        pullTracking = false
        closeTracking = false
        panelEdgeTracking = false
        panelFeedTracking = false
        this.fromPanel = fromPanel
        val pane = ensureInflated().root
        pane.animate().cancel()
        if (isOpen) {
            dragOrigin = 0f
        } else {
            dragOrigin = closedX(paneWidth(), trackSide)
            beginShown()
            pane.visibility = View.VISIBLE
            if (fromPanel) {
                panelOpen = true
                isPanelOpen = true
                panelProgress = 1f
                panelUi?.root?.visibility = View.VISIBLE
                panelUi?.root?.alpha = 1f
            }
        }
        dragTo(currentX)
    }

    private fun dragTo(x: Float) {
        val pane = ui?.root ?: return
        val width = paneWidth().toFloat()
        val closed = closedX(width.toInt(), trackSide)
        val raw = dragOrigin + (x - downX)
        pane.translationX = if (closed < 0f) raw.coerceIn(-width, 0f) else raw.coerceIn(0f, width)
        val progress = (1f - abs(pane.translationX) / width).coerceIn(0f, 1f)
        applyHomeFade(progress)
        if (fromPanel && panelOpen) {
            panelUi?.root?.alpha = (1f - progress).coerceIn(0f, 1f)
        }
    }

    private fun xVelocity(): Float {
        val tracker = velocityTracker ?: return 0f
        tracker.computeCurrentVelocity(1000)
        return tracker.xVelocity
    }

    private fun settle(cancelled: Boolean) {
        val pane = ui?.root
        dragging = false
        val velocity = xVelocity()
        recycleVelocityTracker()
        if (pane == null) {
            fromPanel = false
            return
        }
        val width = paneWidth().toFloat()
        val progress = FeedEdgeGeometry.progress(pane.translationX, width.toInt())
        val shouldOpen = FeedEdgeGeometry.shouldOpen(
            cancelled, dragOrigin, velocity, trackSide, progress, minFlingVelocity.toFloat(), SWIPE_OPEN_THRESHOLD
        )
        val closed = closedX(width.toInt(), trackSide)
        val wasFromPanel = fromPanel
        fromPanel = false
        val nominal = Animations.duration(viewModel.state.value.prefs, SwipeSettle.NOMINAL_MS)
        val settle = if (shouldOpen) {
            SwipeSettle.of(abs(pane.translationX), velocity, nominal)
        } else {
            SwipeSettle.of(abs(closed - pane.translationX), -velocity, nominal)
        }
        if (shouldOpen) {
            finishOpen(pane, settle.durationMs, settle, wasFromPanel)
        } else {
            finishClosed(pane, closed, settle.durationMs, settle, wasFromPanel)
        }
    }

    private fun finishOpen(
        pane: View,
        duration: Long,
        settle: android.view.animation.Interpolator,
        fromPanel: Boolean
    ) {
        isOpen = true
        if (fromPanel) hidePanelForFeed()
        if (!Animations.enabled(viewModel.state.value.prefs)) {
            pane.translationX = 0f
            applyHomeFade(1f)
            return
        }
        pane.animate().translationX(0f).setDuration(duration).setInterpolator(settle).start()
        animateHomeFade(1f, duration, settle)
    }

    private fun finishClosed(
        pane: View,
        closed: Float,
        duration: Long,
        settle: android.view.animation.Interpolator,
        fromPanel: Boolean
    ) {
        isOpen = false
        endShown()
        if (fromPanel) restorePanel()
        if (!Animations.enabled(viewModel.state.value.prefs)) {
            pane.translationX = closed
            pane.visibility = View.GONE
            applyHomeFade(0f)
            return
        }
        pane.animate()
            .translationX(closed)
            .setDuration(duration)
            .setInterpolator(settle)
            .withEndAction { if (!isOpen && !dragging) pane.visibility = View.GONE }
            .start()
        animateHomeFade(0f, duration, settle)
    }

    private fun restorePanel() {
        panelUi?.root?.alpha = 1f
        panelUi?.root?.visibility = View.VISIBLE
        panelUi?.shortcutPanelRail?.translationX = 0f
        panelOpen = true
        isPanelOpen = true
        panelProgress = 1f
    }

    private fun recycleVelocityTracker() {
        velocityTracker?.recycle()
        velocityTracker = null
    }

    // ---- Shown lifecycle -------------------------------------------------

    private fun beginShown() {
        if (shown) return
        shown = true
        applyStyle()
        configureHeader()
        mediaSource.onShown()
        calendarSource.onShown()
        contactsSource.onShown()
        usageSource.onShown()
        notificationsSource.onShown()
        collectJob = scope.launch {
            launch {
                combine(
                    mediaSource.state, calendarSource.state, contactsSource.state,
                    usageSource.state, notificationsSource.state
                ) { _, _, _, _, _ -> Unit }.collect { rebuild() }
            }
            launch {
                // Launch counts move as apps open, a tap in this very card
                // included; the card is rebuilt when they do. Nothing runs
                // while the pane is hidden - this collector is cancelled with
                // the rest.
                viewModel.launchGeneration.collect { usageSource.refresh() }
            }
            launch {
                // The listener refreshes on posts and removals; the glance
                // follows while the pane is open, and stops with the rest.
                com.supernova.launcher.notification.SupernovaNotificationListener.badgeState
                    .collect { notificationsSource.refresh() }
            }
            launch {
                // Card edits made while the pane is open (editor sheet on top),
                // and moves. The first emission is where they stood as it
                // opened, which the rebuild below shows.
                viewModel.state.map { it.model.feedCards to it.model.feedOrder }
                    .distinctUntilChanged().drop(1).collect { rebuild() }
            }
        }
        rebuild()
    }

    // The activity stopped with the pane open: keep the pane state so it
    // returns as it was, but let go of its media/calendar/notification
    // listeners while another app is in front.
    fun pauseWhileHidden() {
        if (!isOpen || !shown) return
        pausedWhileHidden = true
        endShown()
    }

    fun resumeAfterHidden() {
        if (!pausedWhileHidden) return
        pausedWhileHidden = false
        if (isOpen) beginShown()
    }

    // The activity is being destroyed with the pane open: let go of every
    // source, or their system listeners keep the old activity alive.
    fun release() {
        pausedWhileHidden = false
        endShown()
    }

    private fun endShown() {
        if (!shown) return
        shown = false
        collectJob?.cancel()
        collectJob = null
        mediaSource.onHidden()
        calendarSource.onHidden()
        contactsSource.onHidden()
        usageSource.onHidden()
        notificationsSource.onHidden()
    }

    // In-card permission grants land while the pane is open; re-pull both
    // permission-gated sources.
    // A card's featured widget has one view, and a card shown elsewhere
    // meanwhile (search) takes it: the open pane binds its cards again to
    // get it back.
    fun rebindCards() = rebuild()

    fun refreshSources() {
        if (!shown) return
        calendarSource.refresh()
        contactsSource.refresh()
    }

    private fun rebuild() {
        if (!shown) return
        // Never under a held card: the rows it is being moved among would
        // be swapped for new ones mid-drag. The drop catches up.
        if (cardDrag.holding) {
            rebuildPending = true
            return
        }
        rebuildPending = false
        val prefs = viewModel.state.value.prefs
        // The built-in cards with something to show, by their order key.
        val builtIns = HashMap<String, FeedAdapter.Row>()
        if (prefs.feedShowMedia) {
            mediaSource.state.value?.let { builtIns[FeedOrder.MEDIA] = FeedAdapter.Row.Media(it) }
        }
        if (prefs.feedShowCalendar) {
            when (val state = calendarSource.state.value) {
                CalendarCardSource.CalendarState.NeedsPermission ->
                    builtIns[FeedOrder.CALENDAR] = FeedAdapter.Row.CalendarRow(state)
                is CalendarCardSource.CalendarState.Events ->
                    // Granted but empty week: no card beats an empty card.
                    if (state.events.isNotEmpty()) builtIns[FeedOrder.CALENDAR] = FeedAdapter.Row.CalendarRow(state)
                null -> Unit
            }
        }
        if (prefs.feedShowContacts) {
            when (val state = contactsSource.state.value) {
                ContactsCardSource.ContactsState.NeedsPermission ->
                    builtIns[FeedOrder.CONTACTS] = FeedAdapter.Row.Contacts(state)
                is ContactsCardSource.ContactsState.Contacts ->
                    if (state.contacts.isNotEmpty()) builtIns[FeedOrder.CONTACTS] = FeedAdapter.Row.Contacts(state)
                null -> Unit
            }
        }
        // Shown even with nothing counted: the card says so itself.
        if (prefs.feedShowUsage) {
            usageSource.state.value?.let { builtIns[FeedOrder.USAGE] = FeedAdapter.Row.Usage(it) }
        }
        if (prefs.feedShowNotifications) {
            notificationsSource.state.value?.let {
                builtIns[FeedOrder.NOTIFICATIONS] = FeedAdapter.Row.Notifications(it)
            }
        }
        val rows = ArrayList<FeedAdapter.Row>()
        FeedOrder.layout(viewModel.feedOrder(), viewModel.feedCards(), builtIns.keys).forEach { entry ->
            val card = entry.card
            rows.add(if (card != null) FeedAdapter.Row.Custom(card, entry.group) else builtIns.getValue(entry.key))
        }
        // Nothing to show: the page says what it is for, with the
        // ready-made cards that are off. Otherwise Add card and Feed
        // settings close the list.
        rows.add(if (rows.isEmpty()) FeedAdapter.Row.Empty(readyMadeOff(prefs)) else FeedAdapter.Row.Footer)
        adapter.submit(rows)
    }

    private fun readyMadeOff(prefs: LauncherPrefs): List<String> = listOfNotNull(
        FeedOrder.MEDIA.takeUnless { prefs.feedShowMedia },
        FeedOrder.CALENDAR.takeUnless { prefs.feedShowCalendar },
        FeedOrder.CONTACTS.takeUnless { prefs.feedShowContacts },
        FeedOrder.USAGE.takeUnless { prefs.feedShowUsage },
        FeedOrder.NOTIFICATIONS.takeUnless { prefs.feedShowNotifications }
    )

    // A ready-made card turned on from the empty page; calendar and contacts
    // ask for their access as they would from settings.
    private fun showBuiltIn(key: String) {
        when (key) {
            FeedOrder.MEDIA -> {
                viewModel.set(com.supernova.launcher.data.Pref.feedShowMedia, true)
                host.requestMediaAccess()
            }
            FeedOrder.CALENDAR -> {
                viewModel.set(com.supernova.launcher.data.Pref.feedShowCalendar, true)
                host.requestCalendarPermission()
            }
            FeedOrder.CONTACTS -> {
                viewModel.set(com.supernova.launcher.data.Pref.feedShowContacts, true)
                host.requestContactsPermission()
            }
            FeedOrder.USAGE -> viewModel.set(com.supernova.launcher.data.Pref.feedShowUsage, true)
            FeedOrder.NOTIFICATIONS ->
                viewModel.set(com.supernova.launcher.data.Pref.feedShowNotifications, true)
        }
    }

    private var rebuildPending = false

    // Moving cards: a long-press picks one up and a drag moves it.
    private val cardOrder = FeedCardOrder(adapter, viewModel)
    private val cardDrag = FeedCardDrag(adapter, viewModel, cardOrder) { if (rebuildPending) rebuild() }

    // ---- Chrome ----------------------------------------------------------

    private fun ensureInflated(): ViewFeedPaneBinding {
        ui?.let { return it }
        val root = binding.feedStub.inflate()
        val pane = ViewFeedPaneBinding.bind(root)
        ui = pane

        // System bar padding goes on the content column so the background
        // image and shade still run under the bars.
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            pane.feedContent.setPadding(bars.left, bars.top, bars.right, 0)
            val density = root.resources.displayMetrics.density
            pane.feedRecycler.setPadding(
                (12 * density).toInt(),
                (8 * density).toInt(),
                (12 * density).toInt(),
                (24 * density).toInt() + bars.bottom
            )
            insets
        }
        root.requestApplyInsets()

        pane.feedRecycler.adapter = adapter
        pane.feedRecycler.itemAnimator = null
        FeedFillPages(adapter, cardBinder) { cardDrag.holding }.attach(pane.feedRecycler)
        val list = pane.feedRecycler
        list.layoutManager = FeedLayoutManager(context) { list.widgetHolds && !cardDrag.holding }
        cardDrag.attach(pane.feedRecycler)
        pane.feedSearchBar.onTap = { host.onOpenSearch() }
        pane.feedSearchBar.prefs = { viewModel.state.value.prefs }
        // The feed's Settings button opens the Feed page.
        pane.feedSearchBar.onChip = { chip ->
            (chip == com.supernova.launcher.ui.SearchBarChip.SETTINGS).also { if (it) host.openFeedSettings() }
        }

        // Park closed and keep parked across relayouts (rotation, inset
        // changes) - but never fight an active drag or the open state.
        root.addOnLayoutChangeListener { view, left, _, right, _, _, _, _, _ ->
            if (!isOpen && !dragging) view.translationX = closedX(right - left, edgeSide())
        }
        root.translationX = closedX(paneWidth(), edgeSide())
        root.visibility = View.GONE
        return pane
    }

    private fun paneWidth(): Int {
        val width = ui?.root?.width ?: 0
        return if (width > 0) width else binding.root.width.coerceAtLeast(1)
    }

    // Settings reach an open pane or an open shortcut panel as well.
    fun onPrefs(prefs: LauncherPrefs) {
        if (!feedAllowed()) {
            close()
            return
        }
        if (!prefs.feedShortcutPanel && (panelOpen || panelDragging)) closePanel()
        updateEdgeSide(prefs.feedEdgeSide)
        syncPanelContents(prefs)
        stylePanel()
        if (!shown) return
        applyStyle()
        if (prefs.feedShowSearch != appliedHeader) {
            appliedHeader = prefs.feedShowSearch
            configureHeader()
        }
        val rows = listOf(
            prefs.feedShowMedia, prefs.feedShowCalendar, prefs.feedShowContacts, prefs.feedShowUsage
        )
        if (rows != appliedRows) {
            appliedRows = rows
            rebuild()
        }
    }

    private fun syncPanelContents(prefs: LauncherPrefs) {
        val pages = prefs.feedShortcutPages.coerceIn(1, ShortcutPanelPages.MAX_PAGES)
        if (panelPage >= pages) panelPage = pages - 1
        if (contextPanelPage != null && contextPanelPage !in 0 until pages) contextPanelPage = null
        if (panelUi == null) return
        val widgetsChanged = panelWidgetsKey() != appliedPanelWidgets
        val appsChanged = panelPageApps(prefs) != appliedPanelApps
        val pagesChanged = appliedPanelPages != pages
        if (widgetsChanged || appsChanged || pagesChanged) {
            rebuildPanelWidgets()
            rebuildPanelIcons()
            rebuildPanelDots()
            layoutPanel(prefs.feedEdgeSide)
        }
    }

    private fun updateEdgeSide(side: FeedEdgeSide) {
        val previous = appliedEdgeSide
        if (previous == side) return
        appliedEdgeSide = side
        if (previous == null) return
        closePanel()
        if (isOpen) close()
        layoutPanel(side)
        ui?.root?.let { root ->
            if (!isOpen && !dragging) root.translationX = closedX(paneWidth(), side)
        }
    }

    private var appliedHeader: Boolean? = null
    private var appliedRows: List<Any>? = null

    private fun applyStyle() {
        val prefs = viewModel.state.value.prefs
        wallpaperBlur?.setStrength(prefs.feedBgBlur)
        // The feed's bar wears the desktop bar's styling, so that is part of
        // the key: restyling the search bar never reached the feed's.
        val key = listOf(
            prefs.styleConfig, prefs.paletteSource, prefs.paletteSeed, prefs.accentColor, prefs.searchBarConfig,
            prefs.feedBarButtons, prefs.themedIcons, prefs.feedShadeColor, prefs.feedBgImage, prefs.feedBgBlur
        )
        if (key == appliedStyle) return
        appliedStyle = key
        val pane = ui ?: return
        val resolved = Styles.resolve(context, prefs)
        // The pane is a shade over the wallpaper (or the chosen background
        // picture); its text takes the DRAWER surface's text color, the
        // embedded bar wears SEARCH_BAR and the cards the CARDS surface,
        // keeping every color user-styleable through the pickers.
        val shade = shadeColor(prefs)
        val paneText = paneTextColor(prefs, shade)
        pane.root.setBackgroundColor(Color.TRANSPARENT)
        pane.feedShade.setBackgroundColor(shade)
        applyFeedBackground(pane, prefs)
        applyImageBlur(pane, prefs.feedBgBlur)
        val cards = resolved.of(SurfaceId.CARDS)
        adapter.setAppearance(cards.surface, cards.text, cards.accent, paneText)
        stylePanel()
        // The feed bar borrows the desktop bar's styling (radius, wireframe,
        // glass) - placement is this pane's own business, and so are its
        // buttons (feedBarButtons).
        val buttons = SearchBarButtons.decode(prefs.feedBarButtons).map { it.name }
        pane.feedSearchBar.apply(
            SearchBarConfig.decode(prefs.searchBarConfig).desktop.copy(chips = buttons),
            resolved.of(SurfaceId.SEARCH_BAR)
        )
    }

    private fun applyFeedBackground(pane: ViewFeedPaneBinding, prefs: LauncherPrefs) {
        val encoded = prefs.feedBgImage
        if (encoded.isBlank()) {
            backgroundJob?.cancel()
            backgroundJob = null
            appliedImageKey = ""
            backgroundShown = false
            pane.feedBgImage.setImageDrawable(null)
            pane.feedBgImage.visibility = View.GONE
            return
        }
        if (encoded == appliedImageKey && backgroundShown) return
        appliedImageKey = encoded
        backgroundJob?.cancel()
        backgroundJob = scope.launch {
            val bitmap = withContext(Dispatchers.Default) { FeedBackgroundCodec.decode(encoded) }
            if (ui !== pane || appliedImageKey != encoded) return@launch
            if (bitmap == null) {
                backgroundShown = false
                pane.feedBgImage.visibility = View.GONE
            } else {
                backgroundShown = true
                pane.feedBgImage.setImageBitmap(bitmap)
                pane.feedBgImage.visibility = View.VISIBLE
                applyImageBlur(pane, viewModel.state.value.prefs.feedBgBlur)
            }
        }
    }

    private fun applyImageBlur(pane: ViewFeedPaneBinding, percent: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val radius = context.resources.displayMetrics.density *
            (percent.coerceIn(0, Pref.BG_BLUR_MAX) / PERCENT_MAX_F * IMAGE_BLUR_MAX_DP)
        pane.feedBgImage.setRenderEffect(
            if (percent <= 0 || radius <= 0f) null
            else RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
        )
    }

    // Text drawn straight on the pane (the footer, the empty page) sits on
    // the shade. On a dark one a light drawer theme's dark text vanished, so
    // dark text falls back to white; on a light shade light text falls back
    // to black. A shade under half opaque leaves the wallpaper to decide,
    // which is usually dark behind a launcher, so it counts as dark.
    private fun paneTextColor(prefs: LauncherPrefs, shade: Int): Int {
        val text = Styles.resolve(context, prefs).of(SurfaceId.DRAWER).text
        val darkText = luminance(text) < DARK_TEXT_LUMINANCE
        val lightShade = android.graphics.Color.alpha(shade) >= HALF_ALPHA &&
            luminance(shade or OPAQUE) >= DARK_TEXT_LUMINANCE
        return when {
            lightShade -> if (darkText) text else android.graphics.Color.BLACK
            darkText -> android.graphics.Color.WHITE
            else -> text
        }
    }

    private fun luminance(color: Int) = androidx.core.graphics.ColorUtils.calculateLuminance(color)

    // Wallpaper-palette invalidation arrives without a prefs emission.
    fun invalidateStyle() {
        appliedStyle = null
        if (shown) applyStyle()
    }

    // The header is the search pill alone; with it off there is none.
    private fun configureHeader() {
        val pane = ui ?: return
        pane.feedHeaderRow.visibility = if (viewModel.state.value.prefs.feedShowSearch) View.VISIBLE else View.GONE
    }

    private companion object {
        // Horizontal must beat vertical by this much before a drag is ours.
        const val DIRECTION_BIAS = 2f
        const val EDGE_GUTTER_DP = 24
        const val OPEN_MS = 220L
        const val CLOSE_MS = 180L
        const val PANEL_WIDTH_DP = 92
        const val PANEL_WIDGET_WIDTH_DP = 280
        const val PANEL_WIDGET_SCREEN_FRACTION = 0.86f
        const val PANEL_WIDGET_COLUMNS = 4
        const val PANEL_WIDGET_SIDE_DP = 8
        const val PANEL_WIDGET_GAP_DP = 8
        const val PANEL_ICON_DP = 56
        const val PANEL_ICON_GAP_DP = 6
        const val PANEL_SHADE_DEFAULT = 0x80000000.toInt()
        const val PANEL_REMOVE_BG = 0x99000000.toInt()
        const val PANEL_OPEN_THRESHOLD = 0.45f
        const val SWIPE_OPEN_THRESHOLD = 0.5f
        const val PERCENT_MAX_F = 100f
        const val IMAGE_BLUR_MAX_DP = 22f
        const val PANEL_ICON_PADDING_DP = 6
        const val PANEL_ICON_EDGE_DP = 3
        const val PANEL_WIDGET_CONTROL_DP = 32
        const val PANEL_WIDGET_CONTROL_PAD_DP = 7
        const val PANEL_WIDGET_CONTROL_MARGIN_DP = 4
        const val PANEL_CONTROLS_PAD_DP = 20
        const val PANEL_CONTROLS_TOP_DP = 8
        const val PANEL_CONTROLS_TITLE_SP = 16f
        const val PANEL_DOT_DP = 6
        const val PANEL_DOT_TOUCH_DP = 16
        const val PANEL_DOT_INACTIVE_ALPHA = 0x66
        const val PANEL_RGB_MASK = 0x00FFFFFF
        const val PANEL_PAGE_SWIPE_DP = 32
        const val PANEL_PAGE_SLIDE = 0.16f
        const val PANEL_SCRIM = 0x33000000
        // Pane text darker than this can't be read on a dark shade, and a
        // shade lighter than this needs dark text.
        const val DARK_TEXT_LUMINANCE = 0.5
        private const val HALF_ALPHA = 0x80
        private const val OPAQUE = 0xFF000000.toInt()

        fun shadeColor(prefs: LauncherPrefs): Int =
            LabelStyler.parseColor(prefs.feedShadeColor, Pref.FEED_SHADE_DEFAULT)
    }
}
