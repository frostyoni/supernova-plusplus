@file:Suppress("MagicNumber")

package com.supernova.launcher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.ColorUtils
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.launcher.R
import com.supernova.launcher.data.LauncherPrefs
import com.supernova.launcher.data.LauncherRepository
import com.supernova.launcher.runLogged
import com.supernova.launcher.ui.theme.Styles
import com.supernova.launcher.ui.theme.SurfaceId
import kotlin.math.min

// The Pages sheet behind the DESKTOP_PREVIEWS action and the compact page
// pill. A page grid with a number strip, live previews for pages the pager
// still has attached, and numbered placeholders for the rest. Previews are
// captured only while a tile is built: with a 100-page desktop, building a
// bitmap for every page would cost more than the sheet is worth.
class DesktopPreviewsOverlay(
    private val context: Context,
    private val container: ViewGroup,
    private val host: Host
) {

    @Suppress("TooManyFunctions")
    interface Host {
        fun pageCount(): Int
        fun currentPage(): Int
        fun defaultPage(): Int
        fun isSwipeHidden(page: Int): Boolean
        // The live view rendering this page, when the pager still has one.
        fun pageViewFor(page: Int): View?
        // A small preview captured when the page was last in view; null for a
        // page never visited.
        fun pagePreview(page: Int): Bitmap?
        fun accentColor(): Int
        fun jumpToPage(page: Int)
        fun addPage()
        fun addHiddenPage()
        fun removePage(page: Int)
        fun movePage(from: Int, to: Int)
        fun setDefaultPage(page: Int)
        fun setSwipeHidden(page: Int, hidden: Boolean)
        fun prefs(): LauncherPrefs
    }

    private var overlay: FrameLayout? = null
    private var strip: LinearLayout? = null
    private var stripScroll: HorizontalScrollView? = null
    private var grid: LinearLayout? = null
    private val previews = mutableMapOf<Int, Bitmap>()

    val isShowing: Boolean get() = overlay != null

    private fun chrome() = Styles.resolve(context, host.prefs()).of(SurfaceId.POPUP)

    @Suppress("LongMethod")
    fun show() {
        if (isShowing) return
        val surface = chrome()
        val radius = surface.cornerRadiiDp?.average()?.toFloat()?.takeIf { it > 0f }
            ?: context.dp(20).toFloat()
        val scrim = FrameLayout(context).apply {
            setBackgroundColor(SCRIM_COLOR)
            isClickable = true
            setOnClickListener { dismiss() }
        }
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(surface.surface)
                cornerRadius = radius
            }
            isClickable = true
            setOnClickListener { }
            setPadding(context.dp(12), context.dp(10), context.dp(12), context.dp(8))
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(6), 0, context.dp(4), context.dp(4))
        }
        header.addView(
            TextView(context).apply {
                text = context.getString(R.string.pages_title)
                setTextColor(surface.text)
                textSizeOf(R.dimen.text_title)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(
            ImageView(context).apply {
                setImageDrawable(AppCompatResources.getDrawable(context, android.R.drawable.ic_menu_close_clear_cancel))
                imageTintList = android.content.res.ColorStateList.valueOf(surface.text)
                contentDescription = context.getString(android.R.string.cancel)
                setPadding(context.dp(10), context.dp(4), context.dp(10), context.dp(4))
                setOnClickListener { dismiss() }
            }
        )
        panel.addView(header)

        val numbers = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = false
            setPadding(0, 0, 0, context.dp(4))
        }
        val numberRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        numbers.addView(numberRow)
        panel.addView(numbers)

        val scroll = ScrollView(context).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val pageGrid = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, context.dp(2), 0, context.dp(4))
        }
        scroll.addView(
            pageGrid,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        panel.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        scrim.addView(
            panel,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ).apply {
                val margin = context.dp(10)
                setMargins(margin, context.dp(24), margin, margin)
            }
        )
        container.addView(
            scrim,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        scrim.elevation = context.dp(24).toFloat()
        overlay = scrim
        strip = numberRow
        stripScroll = numbers
        grid = pageGrid
        rebuild()
    }

    fun dismiss() {
        val scrim = overlay ?: return
        overlay = null
        strip = null
        stripScroll = null
        grid = null
        container.removeView(scrim)
        recyclePreviews()
    }

    // Repository ops round-trip through DataStore; the caller re-invokes this
    // once the new model lands (or after a short beat).
    @Suppress("CyclomaticComplexMethod")
    fun rebuild() {
        val numbers = strip ?: return
        val pageGrid = grid ?: return
        numbers.removeAllViews()
        pageGrid.removeAllViews()
        recyclePreviews()

        val pages = host.pageCount().coerceAtLeast(1)
        val current = host.currentPage()
        val default = host.defaultPage()
        val surface = chrome()
        val accent = host.accentColor().takeUnless { it == 0 } ?: surface.accent
        val muted = ColorUtils.setAlphaComponent(surface.text, 160)
        var currentChip: View? = null

        for (page in 0 until pages) {
            val hidden = host.isSwipeHidden(page)
            val chip = TextView(context).apply {
                text = if (hidden) {
                    context.getString(R.string.page_hidden_chip, page + 1)
                } else {
                    (page + 1).toString()
                }
                gravity = Gravity.CENTER
                setTextColor(if (page == current) surface.text else muted)
                textSizeOf(R.dimen.text_secondary)
                isClickable = true
                contentDescription = if (hidden) {
                    context.getString(R.string.page_hidden_desc, page + 1, pages)
                } else {
                    context.getString(R.string.page_desc, page + 1, pages)
                }
                background = GradientDrawable().apply {
                    setColor(if (page == current) withAlpha(accent, 0.55f) else Color.TRANSPARENT)
                    cornerRadius = context.dp(8).toFloat()
                    if (hidden) setStroke(context.dp(1), muted)
                }
                setOnClickListener {
                    host.jumpToPage(page)
                    dismiss()
                }
                setOnLongClickListener {
                    showPageMenu(page)
                    true
                }
            }
            numbers.addView(
                chip,
                LinearLayout.LayoutParams(context.dp(34), context.dp(32)).apply {
                    marginEnd = context.dp(2)
                }
            )
            if (page == current) currentChip = chip
        }
        // The strip is easy to lose the current page in once there are dozens.
        currentChip?.let { chip ->
            stripScroll?.post {
                val x = (chip.left - (stripScroll?.width ?: 0) / 2 + chip.width / 2)
                    .coerceAtLeast(0)
                stripScroll?.smoothScrollTo(x, 0)
            }
        }

        val metrics = context.resources.displayMetrics
        val tileHeight = min((metrics.widthPixels * 1.15f / 2f).toInt(), context.dp(300))
        var row: LinearLayout? = null
        fun flushRow() {
            row?.let {
                if (it.childCount < 2) {
                    it.addView(
                        View(context),
                        LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = context.dp(4) }
                    )
                }
                pageGrid.addView(it)
            }
            row = null
        }
        fun addTile(tile: View) {
            val currentRow = row ?: LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
                setPadding(0, 0, 0, context.dp(8))
            }.also { row = it }
            currentRow.addView(tile)
            if (currentRow.childCount == 2) flushRow()
        }

        for (page in 0 until pages) {
            addTile(buildTile(page, pages, current, default, accent, surface.text, tileHeight))
        }
        addTile(buildAddTile(pages, surface.text, muted, tileHeight))
        flushRow()
    }

    @Suppress("LongMethod", "LongParameterList", "CyclomaticComplexMethod")
    private fun buildTile(
        page: Int,
        pages: Int,
        current: Int,
        default: Int,
        accent: Int,
        ink: Int,
        tileHeight: Int
    ): View {
        val tile = FrameLayout(context).apply {
            background = tileBackground(highlighted = page == current, accent = accent)
            layoutParams = LinearLayout.LayoutParams(0, tileHeight, 1f).apply {
                marginEnd = context.dp(4)
                marginStart = context.dp(4)
            }
            isClickable = true
            contentDescription = context.getString(R.string.page_desc, page + 1, pages)
            setOnClickListener {
                host.jumpToPage(page)
                dismiss()
            }
        }
        // Prefer a live page view for the page in the pager's window; the
        // small cache is for pages that have been visited but are no longer
        // attached. Copy a cached bitmap: a page move/removal recycles the
        // cache while this sheet is still showing, and an ImageView must not
        // hold a bitmap the cache owns.
        val livePreview = if (host.pageViewFor(page) != null) capturePage(page, tileHeight) else null
        // Stay on RGB_565; copy so the LRU can recycle its own bitmaps.
        val preview = livePreview ?: host.pagePreview(page)?.copy(Bitmap.Config.RGB_565, false)
        if (preview != null && preview !== livePreview) previews[page] = preview
        if (preview != null) {
            tile.addView(
                ImageView(context).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setImageBitmap(preview)
                },
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                ).apply { setMargins(context.dp(4), context.dp(4), context.dp(4), context.dp(4)) }
            )
        } else {
            tile.addView(
                TextView(context).apply {
                    text = (page + 1).toString()
                    setTextColor(ink)
                    textSizeOf(R.dimen.text_headline)
                    gravity = Gravity.CENTER
                },
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }

        tile.addView(
            TextView(context).apply {
                text = (page + 1).toString()
                setTextColor(ink)
                textSizeOf(R.dimen.text_secondary)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(0x99000000.toInt())
                    cornerRadius = context.dp(9).toFloat()
                }
                setPadding(context.dp(8), context.dp(2), context.dp(8), context.dp(2))
            },
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply { setMargins(context.dp(8), context.dp(8), 0, 0) }
        )

        if (page == default) {
            tile.addView(
                TextView(context).apply {
                    text = "★"
                    setTextColor(accent)
                    textSizeOf(R.dimen.text_body)
                    contentDescription = context.getString(R.string.set_default_page)
                },
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.START
                ).apply { setMargins(context.dp(9), 0, 0, context.dp(8)) }
            )
        }

        if (host.isSwipeHidden(page)) {
            tile.addView(
                TextView(context).apply {
                    text = context.getString(R.string.page_hidden_badge)
                    setTextColor(ink)
                    textSizeOf(R.dimen.text_secondary)
                    contentDescription = context.getString(R.string.page_hidden_desc, page + 1, pages)
                    background = GradientDrawable().apply {
                        setColor(0x99000000.toInt())
                        cornerRadius = context.dp(9).toFloat()
                    }
                    setPadding(context.dp(8), context.dp(2), context.dp(8), context.dp(2))
                },
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.END
                ).apply { setMargins(0, 0, context.dp(8), context.dp(8)) }
            )
        }

        tile.addView(
            TextView(context).apply {
                text = "⋯"
                setTextColor(ink)
                textSizeOf(R.dimen.text_title)
                gravity = Gravity.CENTER
                contentDescription = context.getString(R.string.page_options)
                setPadding(context.dp(8), 0, context.dp(8), context.dp(4))
                isClickable = true
                setOnClickListener { showPageOptions(page, pages, default) }
            },
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            )
        )
        return tile
    }

    private fun buildAddTile(pages: Int, ink: Int, muted: Int, tileHeight: Int): View {
        val atLimit = pages >= LauncherRepository.MAX_PAGES
        return TextView(context).apply {
            text = if (atLimit) "×" else "+"
            gravity = Gravity.CENTER
            setTextColor(if (atLimit) muted else ink)
            textSizeOf(R.dimen.text_headline)
            background = tileBackground(highlighted = false, accent = 0)
            layoutParams = LinearLayout.LayoutParams(0, tileHeight, 1f).apply {
                marginEnd = context.dp(4)
                marginStart = context.dp(4)
            }
            isClickable = true
            contentDescription = context.getString(
                if (atLimit) R.string.page_limit_reached else R.string.add_page
            )
            setOnClickListener {
                if (atLimit) {
                    Toast.makeText(context, R.string.page_limit_reached, Toast.LENGTH_SHORT).show()
                } else {
                    host.addPage()
                }
            }
            setOnLongClickListener {
                if (atLimit) {
                    Toast.makeText(context, R.string.page_limit_reached, Toast.LENGTH_SHORT).show()
                } else {
                    host.addHiddenPage()
                    Toast.makeText(context, R.string.page_added_hidden, Toast.LENGTH_SHORT).show()
                }
                true
            }
        }
    }

    private fun showPageMenu(page: Int) {
        showPageOptions(page, host.pageCount().coerceAtLeast(1), host.defaultPage())
    }

    private fun showPageOptions(page: Int, pages: Int, default: Int) {
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        if (page != default) {
            actions += context.getString(R.string.set_default_page) to {
                if (host.isSwipeHidden(page)) {
                    Toast.makeText(context, R.string.page_hidden_default_warn, Toast.LENGTH_LONG).show()
                }
                host.setDefaultPage(page)
            }
        }
        if (host.isSwipeHidden(page)) {
            actions += context.getString(R.string.page_show_in_swipe) to {
                host.setSwipeHidden(page, false)
            }
        } else {
            actions += context.getString(R.string.page_hide_from_swipe) to {
                host.setSwipeHidden(page, true)
            }
        }
        if (page > 0) {
            actions += context.getString(R.string.move_page_left) to { host.movePage(page, page - 1) }
        }
        if (page < pages - 1) {
            actions += context.getString(R.string.move_page_right) to { host.movePage(page, page + 1) }
        }
        if (pages > 1) {
            actions += context.getString(R.string.remove_page) to { host.removePage(page) }
        }
        if (actions.isEmpty()) return
        MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.page_number, page + 1))
            .setItems(actions.map { it.first }.toTypedArray()) { _, which ->
                actions[which].second()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ~1/3-scale live render of an attached page. Offscreen pages have no view
    // to draw and stay numbered placeholders until the pager attaches one.
    @Suppress("ReturnCount")
    private fun capturePage(page: Int, tileHeight: Int): Bitmap? {
        val view = host.pageViewFor(page) ?: return null
        if (view.width <= 0 || view.height <= 0) return null
        val maxWidth = (view.width.toFloat() * tileHeight / view.height).toInt().coerceAtLeast(1)
        val scale = min(
            maxWidth / view.width.toFloat(),
            tileHeight / view.height.toFloat()
        )
        val bitmap = Bitmap.createBitmap(
            (view.width * scale).toInt().coerceAtLeast(1),
            (view.height * scale).toInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bitmap)
        canvas.scale(scale, scale)
        runLogged("draw page preview") { view.draw(canvas) }
        previews[page] = bitmap
        return bitmap
    }

    private fun tileBackground(highlighted: Boolean, accent: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(THUMB_BG)
            cornerRadius = context.dp(12).toFloat()
            if (highlighted) setStroke(context.dp(2), accent) else setStroke(context.dp(1), THUMB_STROKE)
        }

    private fun withAlpha(color: Int, alpha: Float): Int {
        val value = (Color.alpha(color) * alpha).toInt().coerceIn(0, 255)
        return Color.argb(value, Color.red(color), Color.green(color), Color.blue(color))
    }

    private fun recyclePreviews() {
        previews.values.forEach { it.recycle() }
        previews.clear()
    }

    private companion object {
        // 70%-black dim, matching the immersive folder scrim.
        const val SCRIM_COLOR = -0x4D000000
        const val THUMB_BG = 0x33000000
        const val THUMB_STROKE = 0x66FFFFFF
    }
}
