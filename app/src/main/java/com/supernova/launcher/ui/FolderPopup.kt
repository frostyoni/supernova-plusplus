package com.supernova.launcher.ui

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.PopupWindow
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.GridLayoutManager
import com.supernova.launcher.data.LauncherItem
import com.supernova.launcher.databinding.PopupFolderBinding
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sqrt

// Opens a folder in place over the workspace instead of in a modal dialog.
// WINDOW mode is the classic anchored card; IMMERSIVE fills the screen over a
// dimmed scrim. Content lives in a RecyclerView grid that scrolls vertically
// or pages horizontally per FolderScroll. Reveal: the card expands
// out of the folder icon that was tapped and collapses back into it.
class FolderPopup(private val context: Context) {

    // Wired for drawer/nested folder press prewarm (#401); FolderParts is not
    // ported yet, so this is a no-op until then.
    fun onFolderTouched(@Suppress("UNUSED_PARAMETER") count: Int, @Suppress("UNUSED_PARAMETER") down: Boolean) = Unit

    fun show(
        anchor: View,
        title: String,
        members: List<LauncherItem>,
        adapter: FolderMemberAdapter,
        columnsOverride: Int = 0,
        mode: FolderMode = FolderMode.WINDOW,
        scroll: FolderScroll = FolderScroll.VERTICAL,
        // Resolved FOLDER surface; null keeps the drawable's default color.
        surfaceColor: Int? = null,
        // The resolved FOLDER text, for the name, its hint, the count and the
        // menu button; null keeps the theme's text color.
        textColor: Int? = null,
        // Style-engine radii/cuts for the card, in dp; null keeps bg_folder's
        // built-in 24dp round corners.
        cornerRadiiDp: FloatArray? = null,
        // folderShowName pref: hides the title row, its menu button too. The
        // folder's long-press menu still has what that menu held.
        showTitle: Boolean = true,
        // A folder inside another: a small folder mark beside the name, so a
        // nested card is not mistaken for a top-level one.
        nestedFolder: Boolean = false,
        // folderShowCount pref: the number of apps beside the name.
        showCount: Boolean = false,
        // The card's own shadow and border: spread (the card's elevation),
        // shadow colour, and an optional stroke. The window's background is
        // transparent, so the card's elevation is the shadow anyone sees.
        look: FolderLook = FolderLook(),
        // The folder glass settings (GlassPrefs.folder): the card as a glass
        // pane in place of its colour, with no shadow, which would show
        // through it. Null keeps the colour.
        glass: com.supernova.launcher.data.PaneGlass? = null,
        // The glass's Background blur in percent (GlassPrefs.folderBlur): what
        // lies behind the card, blurred, where the phone blurs. 0 = none.
        blurPercent: Int = 0,
        // Animations.enabled: false skips the open/close transition.
        animate: Boolean = true,
        // Duration multiplier from the animation-speed pref.
        speed: Float = 1f,
        // Folder open animation preset (or CUSTOM with openMotionSpec).
        openAnimation: FolderOpenAnimation = FolderOpenAnimation.DEFAULT,
        openMotionSpec: com.supernova.launcher.data.CustomTransition? = null,
        // Where a WINDOW-mode card sits relative to its icon.
        openOffset: FolderOpenOffset = FolderOpenOffset.COVER,
        // False: the title is a name to read, not a field to rename in (the
        // private space card's).
        titleEditable: Boolean = true,
        // A text button on the title row, before the menu (the private space
        // card's Lock).
        actionLabel: CharSequence? = null,
        onAction: ((View) -> Unit)? = null,
        onRename: (String) -> Unit,
        // The title row's overflow button, handed over to anchor a menu on.
        onMenu: ((View) -> Unit)? = null,
        // Called as the card starts to close (the scrim tap), before the
        // collapse animation: a nested folder's parent can come forward in
        // the same beat. Back and other dismiss paths call onDismiss only.
        onClosing: (() -> Unit)? = null,
        onDismiss: (() -> Unit)? = null,
        // The screen y the card stays above: the dock's top, so a folder
        // opened from the dock or the home grid never covers the dock's
        // icons. Null leaves the whole screen to it.
        keepAboveScreenY: Int? = null,
        // The view whose window hosts the popup. The anchor is in the
        // activity's window normally; a folder opened from inside another
        // folder has an anchor in that folder's window, and anchoring the
        // new card to a window that is going away was a BadToken crash.
        windowAnchor: View = anchor
    ): PopupWindow {
        // A drawer folder can be opened with the drawer's search keyboard up;
        // the card takes focus and would drop it a step late otherwise.
        anchor.hideKeyboardForWindow()

        val binding = PopupFolderBinding.inflate(LayoutInflater.from(context))
        binding.folderTitle.setText(title)
        var titleDirty = false
        binding.folderTitle.doAfterTextChanged { text ->
            if (text?.toString() != title) titleDirty = true
        }

        if (cornerRadiiDp != null) {
            // Style-engine corners replace the stock drawable outright.
            val density = context.resources.displayMetrics.density
            binding.folderCard.background = com.supernova.launcher.ui.theme.SurfaceShapes.background(
                surfaceColor ?: context.getColor(com.supernova.launcher.R.color.drawerBackground),
                FloatArray(4) { cornerRadiiDp[it] * density },
                context.dp(24).toFloat()
            )
        } else {
            surfaceColor?.let { color ->
                // The card shares bg_drawer's constant state with the drawer
                // sheet; mutate before recoloring so the sheet keeps its color.
                (binding.folderCard.background?.mutate() as? GradientDrawable)?.setColor(color)
            }
        }
        if (glass != null) {
            val density = context.resources.displayMetrics.density
            binding.folderCard.background = GlassPillDrawable(
                glass,
                context.dp(DEFAULT_WINDOW_RADIUS_DP).toFloat(),
                cornerRadiiDp?.let { dp -> FloatArray(dp.size) { dp[it] * density } },
                edgePx = GLASS_EDGE_DP * density
            )
            binding.folderCard.elevation = 0f
        } else {
            // The card's shadow: elevation is its spread; its colour is settable
            // from Android 9 (the app's floor). The border is a stroke on the
            // same shape, so the corners follow it.
            binding.folderCard.elevation = if (look.shadow) context.dp(look.shadowSpreadDp).toFloat() else 0f
            if (look.shadow) {
                // The stored colour or the default: the settings' swatch shows
                // the same colour the card draws with.
                val shadow = LabelStyler.parseColor(look.shadowColor, FOLDER_SHADOW_COLOR_DEFAULT)
                binding.folderCard.outlineAmbientShadowColor = shadow
                binding.folderCard.outlineSpotShadowColor = shadow
            }
            if (look.borderWidthDp > 0) {
                (binding.folderCard.background?.mutate() as? GradientDrawable)?.setStroke(
                    context.dp(look.borderWidthDp),
                    LabelStyler.parseColor(look.borderColor, FOLDER_BORDER_COLOR_DEFAULT)
                )
            }
        }
        // The title row reads on the card's own color: a fixed hint was white
        // on the light theme's white card, so an unnamed folder showed nothing.
        val text = textColor ?: context.getColor(com.supernova.launcher.R.color.textPrimary)
        binding.folderTitle.setTextColor(text)
        binding.folderTitle.setHintTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(text, HINT_ALPHA))
        binding.folderCount.setTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(text, COUNT_ALPHA))
        binding.folderEditButton.imageTintList = android.content.res.ColorStateList.valueOf(text)
        binding.folderNestedIcon.imageTintList = android.content.res.ColorStateList.valueOf(text)
        binding.folderNestedIcon.visibility =
            if (showTitle && nestedFolder) View.VISIBLE else View.GONE
        binding.folderAction.setTextColor(text)
        binding.folderTitle.visibility = if (showTitle) View.VISIBLE else View.GONE
        if (!titleEditable) {
            binding.folderTitle.apply {
                isFocusable = false
                isFocusableInTouchMode = false
                isLongClickable = false
                isCursorVisible = false
                keyListener = null
            }
        }

        val immersive = mode == FolderMode.IMMERSIVE
        val metrics = context.resources.displayMetrics
        val columns = columnsFor(context, members.size, columnsOverride, immersive, adapter.iconScale)

        // Cells are wide enough for a typical label at 12sp, and the grid
        // width is fixed so GridLayoutManager centres each tile in its span
        // instead of packing wrap_content tiles against the left edge.
        val gridWidth = gridWidthPx(context, columns, adapter.iconScale)
        val rowsNeeded = ceil(members.size / columns.toFloat()).toInt().coerceAtLeast(1)
        // Window folders cap at ~60% of the screen so long folders scroll;
        // immersive gets most of the height. Over the dock, no more than
        // the room above it (less the title row and the card's padding,
        // estimated: the card isn't measured yet).
        val screenTop = IntArray(2).also(anchor.rootView::getLocationOnScreen)[1]
        val roomAboveDock = keepAboveScreenY?.let { y ->
            y - screenTop - context.dp(STATUS_ROOM_DP) - context.dp(DOCK_GAP_DP) - 2 * context.dp(CARD_MARGIN_DP) -
                context.dp(if (showTitle) CARD_CHROME_DP else CARD_PADDING_DP)
        }
        val maxGridHeight = minOf(
            (metrics.heightPixels * if (immersive) 0.72f else 0.6f).toInt(),
            roomAboveDock ?: Int.MAX_VALUE
        ).coerceAtLeast(context.dp(MIN_GRID_DP))
        // A full-screen card centres between the bars and, over the dock,
        // above it.
        val dockClearance = keepAboveScreenY?.let { y ->
            screenTop + anchor.rootView.height - y + context.dp(DOCK_GAP_DP)
        } ?: 0
        adapter.cellWidthPx = gridWidth / columns

        when (scroll) {
            FolderScroll.VERTICAL -> {
                binding.folderGrid.layoutManager = GridLayoutManager(context, columns)
                // Content-sized up to the cap, scrolling beyond it.
                binding.folderGrid.maxHeight = maxGridHeight
                binding.folderGrid.layoutParams = binding.folderGrid.layoutParams.apply {
                    width = gridWidth
                }
            }
            FolderScroll.HORIZONTAL -> {
                val cellHeight = measureCellHeight(adapter, members, gridWidth / columns)
                val visibleRows = rowsNeeded.coerceAtMost((maxGridHeight / cellHeight).coerceAtLeast(1))
                // Pages filled row by row, the order the preview reads.
                binding.folderGrid.layoutManager = PagedGridLayoutManager(columns, visibleRows)
                // Fixed viewport so paging has a page to snap to.
                binding.folderGrid.layoutParams = binding.folderGrid.layoutParams.apply {
                    width = gridWidth
                    height = visibleRows * cellHeight
                }
                attachColumnPaging(binding.folderGrid, gridWidth, smooth = animate) { page, pages ->
                    binding.folderCard.accessibilityPaneTitle = context.folderPagePaneTitle(title, page, pages)
                }
            }
        }
        // A screen reader says it as the card shows, and its page as that
        // changes (#605). Set once its window has focus: set any sooner, the
        // window was not yet the screen reader's, the card never appeared to
        // it, and the window's own title ("Popup Window") was said instead.
        // A card used before still has its last one. The pages are counted
        // before the grid has laid out.
        val perPage = (binding.folderGrid.layoutManager as? PagedGridLayoutManager)?.perPage ?: members.size
        val pages = ceil(members.size / perPage.coerceAtLeast(1).toFloat()).toInt()
        binding.folderCard.accessibilityPaneTitle = null
        val nameOnFocus = object : ViewTreeObserver.OnWindowFocusChangeListener {
            override fun onWindowFocusChanged(hasFocus: Boolean) {
                if (!hasFocus) return
                binding.folderCard.viewTreeObserver.removeOnWindowFocusChangeListener(this)
                binding.folderCard.accessibilityPaneTitle = context.folderOpenedPaneTitle(title, pages)
            }
        }
        binding.folderCard.viewTreeObserver.addOnWindowFocusChangeListener(nameOnFocus)


        binding.folderGrid.adapter = adapter
        binding.folderGrid.itemAnimator = FolderItemAnimator()
        adapter.submit(members)
        if (showTitle && showCount) {
            // Kept to the folder's contents as apps leave or are added.
            fun showCount() {
                binding.folderCount.text = com.supernova.launcher.AppFormat.number(context, adapter.itemCount)
            }
            binding.folderCount.visibility = View.VISIBLE
            showCount()
            adapter.registerAdapterDataObserver(
                object : androidx.recyclerview.widget.RecyclerView.AdapterDataObserver() {
                    override fun onChanged() = showCount()
                }
            )
        }

        if (actionLabel != null && onAction != null && showTitle) {
            binding.folderAction.text = actionLabel
            binding.folderAction.visibility = View.VISIBLE
            binding.folderAction.setOnClickListener { onAction(it) }
        }

        if (onMenu != null && showTitle) {
            binding.folderEditButton.visibility = View.VISIBLE
            binding.folderEditButton.setOnClickListener { onMenu(it) }
        }

        val popup = PopupWindow(
            binding.root,
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            true
        ).apply {
            setBackgroundDrawable(ColorDrawable(0))
            elevation = 16f
            isOutsideTouchable = true
            // The expand-from-icon enter animation is driven in-view below.
            // The window style keeps a generic shrink+fade for the dismiss
            // paths that bypass the animated close (back key, launching an
            // app from the folder); 0 restores the old instant pop when
            // animations are disabled.
            animationStyle = if (animate) com.supernova.launcher.R.style.FolderPopupAnimation else 0
            // Below Android 11 a resizing window is what reports the keyboard
            // at all; the card is lifted clear of it below either way. From
            // 11 the keyboard arrives as an inset, so the window keeps its
            // size: resized, it squeezed a long full-screen card into the
            // space above the keyboard, centred on the middle of its grid.
            softInputMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            } else {
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            }
        }

        // Under the glass, in a window of its own (FolderBlur); null where
        // there's no glass, no blur asked for, or the phone doesn't blur.
        val blurDensity = context.resources.displayMetrics.density
        val blurCornersPx = if (cornerRadiiDp != null) {
            FloatArray(4) { (cornerRadiiDp[it] * blurDensity).coerceAtLeast(0f) }
        } else {
            val r = context.dp(DEFAULT_WINDOW_RADIUS_DP).toFloat()
            FloatArray(4) { r }
        }
        val blurAsked = if (glass != null && WindowBlur.isSupported(context)) blurPercent else 0
        val blur = if (blurAsked > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            FolderBlur(context, blurPercent, blurCornersPx)
        } else {
            null
        }

        // The blur onto the card as it is drawn now: its outline's box, through
        // its scale, move and rotation, on screen.
        val blurOutline = android.graphics.Outline()
        val blurBox = android.graphics.Rect()
        val blurOnScreen = android.graphics.RectF()
        val blurTopLeft = FloatArray(2)
        fun coverBlur() {
            val card = binding.folderCard
            if (blur == null || !card.isLaidOut) return
            blurOutline.setEmpty()
            card.outlineProvider?.getOutline(card, blurOutline)
            if (!blurOutline.getRect(blurBox)) blurBox.set(0, 0, card.width, card.height)
            val rootAt = IntArray(2).also(binding.root::getLocationOnScreen)
            if (card.rotation != 0f) {
                blurTopLeft[0] = blurBox.left.toFloat()
                blurTopLeft[1] = blurBox.top.toFloat()
                card.matrix.mapPoints(blurTopLeft)
                val sx = kotlin.math.abs(card.scaleX)
                val sy = kotlin.math.abs(card.scaleY)
                val left = rootAt[0] + card.left + blurTopLeft[0]
                val top = rootAt[1] + card.top + blurTopLeft[1]
                blurOnScreen.set(left, top, left + blurBox.width() * sx, top + blurBox.height() * sy)
                blur.cover(blurOnScreen, card.rotation)
            } else {
                blurOnScreen.set(blurBox)
                card.matrix.mapRect(blurOnScreen)
                blurOnScreen.offset(rootAt[0] + card.left.toFloat(), rootAt[1] + card.top.toFloat())
                blur.cover(blurOnScreen, 0f)
            }
        }
        if (blur != null) {
            binding.folderCard.setTag(com.supernova.launcher.R.id.tag_folder_blur_sync, Runnable { coverBlur() })
        }

        // The root always fills the window so the card can expand from the
        // icon underneath it; WINDOW mode just keeps the scrim transparent.
        if (immersive) binding.folderScrim.setBackgroundColor(IMMERSIVE_SCRIM)
        binding.folderCard.layoutParams = FrameLayout.LayoutParams(
            if (immersive) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            if (immersive) Gravity.CENTER else Gravity.TOP or Gravity.START
        ).apply { if (immersive) setMargins(context.dp(24), context.dp(24), context.dp(24), context.dp(24)) }
        // The card swallows taps; only true outside taps reach the scrim.
        binding.folderCard.isClickable = true

        // Where the card rests once positioned: over its icon in WINDOW mode,
        // centred in IMMERSIVE.
        var restingX = 0f
        var restingY = 0f

        val resolvedMotion: com.supernova.launcher.data.CustomTransition? = when (openAnimation) {
            FolderOpenAnimation.DEFAULT -> null
            FolderOpenAnimation.POP -> com.supernova.launcher.data.FolderOpenMotionStore.pop()
            FolderOpenAnimation.FADE -> com.supernova.launcher.data.FolderOpenMotionStore.fade()
            FolderOpenAnimation.SLIDE_UP -> com.supernova.launcher.data.FolderOpenMotionStore.slideUp()
            FolderOpenAnimation.ZOOM -> com.supernova.launcher.data.FolderOpenMotionStore.zoom()
            FolderOpenAnimation.CUSTOM -> openMotionSpec ?: com.supernova.launcher.data.FolderOpenMotionStore.resolve(context)
        }

        fun applyMotionFrame(card: View, progress: Float) {
            val motion = resolvedMotion ?: return
            val frame = motion.sample(incomingLane = true, progress = progress.coerceIn(0f, 1f))
            val density = context.resources.displayMetrics.density
            card.pivotX = card.width / 2f
            card.pivotY = card.height / 2f
            card.cameraDistance = 8_000f * density
            card.scaleX = frame.scale
            card.scaleY = frame.scale
            card.alpha = frame.alpha
            card.rotation = frame.roll
            card.rotationX = frame.pitch
            card.rotationY = frame.yaw
            card.translationX = restingX + frame.moveX * card.width
            card.translationY = restingY + frame.moveY * card.height
            card.translationZ = frame.z * density
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                card.setRenderEffect(
                    if (frame.blur > 0.1f) {
                        val r = (frame.blur * density).coerceAtLeast(1f)
                        android.graphics.RenderEffect.createBlurEffect(r, r, android.graphics.Shader.TileMode.CLAMP)
                    } else null
                )
            }
            coverBlur()
        }

        // Collapse back into the folder icon, then dismiss for real. The
        // pivot/scale captured at open time make close the exact reverse.
        var openScale = 0.3f
        var closing = false
        var activeMotionAnimator: android.animation.ValueAnimator? = null
        val scrubbed = animate && com.supernova.launcher.data.ScrubbedTimelineStore.isEnabled(context)
        val folderSpring = TimelineSpring.Runner()
        var motionProgress = 0f
        var predictiveHandle: PredictiveBack.Handle? = null
        var predictiveActive = false
        var predictiveAnimator: android.animation.ValueAnimator? = null

        fun applyFolderProgress(card: View, p: Float) {
            val clamped = p.coerceIn(0f, 1f)
            motionProgress = clamped
            binding.root.alpha = clamped
            if (resolvedMotion != null) {
                applyMotionFrame(card, clamped)
            } else {
                val s = openScale + (1f - openScale) * clamped
                card.scaleX = s
                card.scaleY = s
                card.translationY = restingY
                coverBlur()
            }
        }

        @Suppress("LongMethod", "ReturnCount")
        fun animateClose(initialVelocity: Float = 0f) {
            if (closing) return
            closing = true
            onClosing?.invoke()
            activeMotionAnimator?.cancel()
            predictiveAnimator?.cancel()
            predictiveAnimator = null
            val live = folderSpring.cancel()
            if (!animate) {
                blur?.fadeOut(0L)
                popup.dismiss()
                return
            }
            if (scrubbed) {
                blur?.fadeOut((CLOSE_MS * speed * BLUR_OUT).toLong())
                val startVal = motionProgress.coerceIn(0f, 1f)
                val startVel = if (initialVelocity != 0f) initialVelocity else live.velocity
                folderSpring.start(
                    initialValue = startVal,
                    initialVelocity = startVel,
                    target = 0f,
                    speed = speed,
                    onUpdate = { applyFolderProgress(binding.folderCard, it) },
                    onSettled = { popup.dismiss() }
                )
                return
            }
            val duration = if (resolvedMotion != null && resolvedMotion.durationMs > 0) {
                resolvedMotion.durationMs.coerceIn(
                    com.supernova.launcher.data.CustomTransition.MIN_DURATION_MS,
                    com.supernova.launcher.data.CustomTransition.MAX_DURATION_MS
                ).toLong()
            } else {
                (CLOSE_MS * speed).toLong().coerceAtLeast(1L)
            }
            blur?.fadeOut((duration * BLUR_OUT).toLong())
            if (resolvedMotion != null) {
                binding.root.animate().alpha(0f).setDuration(duration).start()
                activeMotionAnimator = android.animation.ValueAnimator.ofFloat(1f, 0f).apply {
                    this.duration = duration
                    interpolator = android.view.animation.LinearInterpolator()
                    addUpdateListener { applyMotionFrame(binding.folderCard, it.animatedValue as Float) }
                    addListener(object : android.animation.AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: android.animation.Animator) {
                            popup.dismiss()
                        }
                    })
                    start()
                }
                return
            }
            binding.root.animate().alpha(0f).setDuration(duration).start()
            binding.folderCard.animate()
                .scaleX(openScale).scaleY(openScale)
                // Down from above the keyboard too, if the title had it up.
                .translationY(restingY)
                .setDuration(duration)
                .setInterpolator(COLLAPSE)
                .setUpdateListener { coverBlur() }
                .withEndAction { popup.dismiss() }
                .start()
        }

        fun predictiveOpenBack() {
            predictiveAnimator?.cancel()
            val start = motionProgress.coerceIn(0f, 1f)
            if (!animate || start >= 1f) {
                applyFolderProgress(binding.folderCard, 1f)
                return
            }
            predictiveAnimator = android.animation.ValueAnimator.ofFloat(start, 1f).apply {
                duration = (CLOSE_MS * speed * (1f - start)).toLong().coerceAtLeast(1L)
                interpolator = EXPAND
                addUpdateListener { applyFolderProgress(binding.folderCard, it.animatedValue as Float) }
                start()
            }
        }

        fun predictiveClose() {
            if (closing) return
            closing = true
            onClosing?.invoke()
            activeMotionAnimator?.cancel()
            folderSpring.cancel()
            predictiveAnimator?.cancel()
            val start = motionProgress.coerceIn(0f, 1f)
            if (!animate) {
                blur?.fadeOut(0L)
                popup.dismiss()
                return
            }
            blur?.fadeOut((CLOSE_MS * speed * BLUR_OUT).toLong())
            predictiveAnimator = android.animation.ValueAnimator.ofFloat(start, 0f).apply {
                duration = (CLOSE_MS * speed * start).toLong().coerceAtLeast(1L)
                interpolator = COLLAPSE
                addUpdateListener { applyFolderProgress(binding.folderCard, it.animatedValue as Float) }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        popup.dismiss()
                    }
                })
                start()
            }
        }

        if (scrubbed) {
            val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop
            var downY = 0f
            var downX = 0f
            var dragging = false
            var tracker: android.view.VelocityTracker? = null
            binding.folderScrim.setOnTouchListener { v, ev ->
                if (closing) return@setOnTouchListener false
                val scrubDist = (binding.folderCard.height.takeIf { it > 0 } ?: context.dp(240)).toFloat()
                when (ev.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        downX = ev.rawX
                        downY = ev.rawY
                        dragging = false
                        tracker?.recycle()
                        tracker = android.view.VelocityTracker.obtain().also { it.addMovement(ev) }
                        true
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        tracker?.addMovement(ev)
                        val dy = ev.rawY - downY
                        val dx = ev.rawX - downX
                        if (!dragging && dy > touchSlop && dy > kotlin.math.abs(dx)) {
                            dragging = true
                            folderSpring.cancel()
                        }
                        if (dragging) {
                            val p = (1f - dy / scrubDist).coerceIn(0f, 1f)
                            applyFolderProgress(binding.folderCard, p)
                        }
                        true
                    }
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                        val velY = tracker?.let {
                            it.computeCurrentVelocity(1000)
                            it.yVelocity
                        } ?: 0f
                        tracker?.recycle()
                        tracker = null
                        if (!dragging) {
                            if (ev.actionMasked == android.view.MotionEvent.ACTION_UP) {
                                v.performClick()
                                animateClose()
                            }
                        } else {
                            dragging = false
                            val velProgress = -velY / scrubDist
                            val stayOpen = TimelineSpring.shouldFinishOpen(
                                motionProgress, velProgress, cancelled = false
                            )
                            if (stayOpen) {
                                folderSpring.start(
                                    initialValue = motionProgress,
                                    initialVelocity = velProgress,
                                    target = 1f,
                                    speed = speed,
                                    onUpdate = { applyFolderProgress(binding.folderCard, it) }
                                )
                            } else {
                                animateClose(initialVelocity = velProgress)
                            }
                        }
                        true
                    }
                    else -> false
                }
            }
        } else {
            binding.folderScrim.setOnClickListener { animateClose() }
        }

        // Renaming in the title brings up the keyboard, which covered a card
        // opened low on the screen, title and all. While it is up the card
        // rises until its title row clears it, as a panned window would, and
        // it settles back when the keyboard goes.
        var imeBottom = 0
        fun clearKeyboard() {
            val card = binding.folderCard
            if (!card.isLaidOut || closing) return
            val keyboardTop = binding.root.height - imeBottom
            val cardBottom = card.top + restingY + card.height + context.dp(KEYBOARD_GAP_DP)
            val target = restingY - (cardBottom - keyboardTop).coerceAtLeast(0f)
            if (card.translationY == target) return
            if (animate) {
                card.animate().translationY(target)
                    .setDuration((LIFT_MS * speed).toLong()).setInterpolator(EXPAND)
                    .setUpdateListener { coverBlur() }
                    .withEndAction { coverBlur() }.start()
            } else {
                card.translationY = target
                coverBlur()
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { root, insets ->
            imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            if (immersive) {
                // The scrim runs behind the bars (layOutBehindBars); the card
                // centres in what is left between them.
                val bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                )
                root.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, dockClearance))
            }
            clearKeyboard()
            insets
        }
        // A window the keyboard resized (below Android 11) reports no
        // overlap, only a shorter root.
        binding.root.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) clearKeyboard()
        }

        popup.setOnDismissListener {
            predictiveHandle?.unregister()
            predictiveHandle = null
            predictiveActive = false
            predictiveAnimator?.cancel()
            predictiveAnimator = null
            folderSpring.cancel()
            if (closing) blur?.dismiss() else blur?.fadeOut(if (animate) (CLOSE_MS * speed * BLUR_OUT).toLong() else 0L)
            val newName = binding.folderTitle.text?.toString().orEmpty()
            if (titleDirty && newName.isNotBlank() && newName != title) onRename(newName)
            onDismiss?.invoke()
        }

        // Start invisible either way: WINDOW mode can only be positioned once
        // the card has a measured size, and showing it centred for one frame
        // before that would flash.
        binding.root.alpha = 0f
        if (animate) {
            binding.folderCard.scaleX = 0f
            binding.folderCard.scaleY = 0f
        }

        fun startExpand(card: View) {
            if (scrubbed) {
                if (resolvedMotion == null) {
                    val anchorAt = IntArray(2).also(anchor::getLocationOnScreen)
                    val rootAt = IntArray(2).also(binding.root::getLocationOnScreen)
                    val anchorCenterX = anchorAt[0] + anchor.width / 2f
                    val anchorCenterY = anchorAt[1] + anchor.height / 2f
                    card.pivotX = (anchorCenterX - (rootAt[0] + card.left + card.translationX))
                        .coerceIn(0f, card.width.toFloat())
                    card.pivotY = (anchorCenterY - (rootAt[1] + card.top + card.translationY))
                        .coerceIn(0f, card.height.toFloat())
                    openScale = (anchor.width.toFloat() / card.width.coerceAtLeast(1))
                        .coerceIn(0.15f, 0.45f)
                }
                applyFolderProgress(card, 0f)
                folderSpring.start(
                    initialValue = 0f,
                    initialVelocity = 0f,
                    target = 1f,
                    speed = speed,
                    onUpdate = { applyFolderProgress(card, it) }
                )
                return
            }
            binding.root.animate().alpha(1f).setDuration((SCRIM_MS * speed).toLong()).start()
            if (!animate) return
            if (resolvedMotion != null) {
                val duration = if (resolvedMotion.durationMs > 0) {
                    resolvedMotion.durationMs.coerceIn(
                        com.supernova.launcher.data.CustomTransition.MIN_DURATION_MS,
                        com.supernova.launcher.data.CustomTransition.MAX_DURATION_MS
                    ).toLong()
                } else {
                    (OPEN_MS * speed).toLong().coerceAtLeast(1L)
                }
                applyMotionFrame(card, 0f)
                activeMotionAnimator?.cancel()
                activeMotionAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                    this.duration = duration
                    interpolator = android.view.animation.LinearInterpolator()
                    addUpdateListener { applyMotionFrame(card, it.animatedValue as Float) }
                    start()
                }
                return
            }
            val anchorAt = IntArray(2).also(anchor::getLocationOnScreen)
            // The card is mid-transform, so derive its untransformed screen
            // position from the (unscaled) root plus layout left/top and the
            // positioning translation applied below.
            val rootAt = IntArray(2).also(binding.root::getLocationOnScreen)
            val anchorCenterX = anchorAt[0] + anchor.width / 2f
            val anchorCenterY = anchorAt[1] + anchor.height / 2f
            card.pivotX = (anchorCenterX - (rootAt[0] + card.left + card.translationX))
                .coerceIn(0f, card.width.toFloat())
            card.pivotY = (anchorCenterY - (rootAt[1] + card.top + card.translationY))
                .coerceIn(0f, card.height.toFloat())
            openScale = (anchor.width.toFloat() / card.width.coerceAtLeast(1))
                .coerceIn(0.15f, 0.45f)
            card.scaleX = openScale
            card.scaleY = openScale
            card.animate()
                .scaleX(1f).scaleY(1f)
                .setDuration((OPEN_MS * speed).toLong())
                .setInterpolator(EXPAND)
                .setUpdateListener { coverBlur() }
                .withEndAction { coverBlur() }
                .start()
        }

        binding.folderCard.doOnLayout { card ->
            if (!immersive) {
                val anchorAt = IntArray(2).also(anchor::getLocationOnScreen)
                val rootAt = IntArray(2).also(binding.root::getLocationOnScreen)
                val margin = context.dp(CARD_MARGIN_DP)
                val gap = context.dp(OFFSET_GAP_DP)
                val maxLeft = (binding.root.width - card.width - margin).coerceAtLeast(margin)
                val bottom = keepAboveScreenY?.let { y -> y - rootAt[1] - context.dp(DOCK_GAP_DP) }
                    ?.coerceAtMost(binding.root.height - margin) ?: (binding.root.height - margin)
                val maxTop = (bottom - card.height).coerceAtLeast(margin)

                val aLeft = anchorAt[0] - rootAt[0]
                val aRight = aLeft + anchor.width
                val aTop = anchorAt[1] - rootAt[1]
                val aBottom = aTop + anchor.height
                val centeredX = (aLeft + (anchor.width - card.width) / 2).coerceIn(margin, maxLeft)
                val centeredY = (aTop + (anchor.height - card.height) / 2).coerceIn(margin, maxTop)

                // Flip-then-clamp: try preferred side, flip to opposite if it
                // would clip an edge, then clamp inside the safe viewport.
                fun pickAxis(preferred: Int, opposite: Int, minVal: Int, maxVal: Int, fallback: Int): Int = when {
                    preferred in minVal..maxVal -> preferred
                    opposite in minVal..maxVal -> opposite
                    else -> fallback.coerceIn(minVal, maxVal)
                }
                val xLeft = aLeft - gap - card.width
                val xRight = aRight + gap
                val yAbove = aTop - gap - card.height
                val yBelow = aBottom + gap

                val (left, top) = when (openOffset) {
                    FolderOpenOffset.COVER -> centeredX to centeredY
                    FolderOpenOffset.ABOVE ->
                        centeredX to pickAxis(yAbove, yBelow, margin, maxTop, yAbove)
                    FolderOpenOffset.BELOW ->
                        centeredX to pickAxis(yBelow, yAbove, margin, maxTop, yBelow)
                    FolderOpenOffset.TOP_LEFT ->
                        pickAxis(xLeft, xRight, margin, maxLeft, centeredX) to
                            pickAxis(yAbove, yBelow, margin, maxTop, yAbove)
                    FolderOpenOffset.TOP_RIGHT ->
                        pickAxis(xRight, xLeft, margin, maxLeft, centeredX) to
                            pickAxis(yAbove, yBelow, margin, maxTop, yAbove)
                    FolderOpenOffset.BOTTOM_LEFT ->
                        pickAxis(xLeft, xRight, margin, maxLeft, centeredX) to
                            pickAxis(yBelow, yAbove, margin, maxTop, yBelow)
                    FolderOpenOffset.BOTTOM_RIGHT ->
                        pickAxis(xRight, xLeft, margin, maxLeft, centeredX) to
                            pickAxis(yBelow, yAbove, margin, maxTop, yBelow)
                }
                restingX = left.toFloat()
                restingY = top.toFloat()
                card.translationX = restingX
                card.translationY = restingY
            }
            startExpand(card)
            coverBlur()
            if (animate) {
                val openMs = (OPEN_MS * speed).toLong()
                blur?.fadeIn((openMs * BLUR_IN_FROM).toLong(), (openMs * BLUR_IN_FOR).toLong())
            } else {
                blur?.fadeIn(0L, 0L)
            }
        }
        binding.folderCard.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> coverBlur() }
        if (blur != null) {
            binding.root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit

                override fun onViewDetachedFromWindow(v: View) {
                    v.removeOnAttachStateChangeListener(this)
                    blur.dismiss()
                }
            })
        }

        if (immersive) layOutInScreen(popup, binding.root)
        blur?.show()
        try {
            popup.showAtLocation(windowAnchor, Gravity.CENTER, 0, 0)
        } catch (e: WindowManager.BadTokenException) {
            blur?.dismiss()
            throw e
        }
        if (immersive) layOutBehindBars(binding.root)
        predictiveHandle = PredictiveBack.register(
            binding.root,
            onStart = {
                if (closing) return@register
                predictiveAnimator?.cancel()
                predictiveAnimator = null
                activeMotionAnimator?.cancel()
                activeMotionAnimator = null
                folderSpring.cancel()
                binding.folderCard.animate().cancel()
                binding.root.animate().cancel()
                predictiveActive = true
                applyFolderProgress(binding.folderCard, 1f)
            },
            onProgress = { fraction ->
                if (!predictiveActive || closing) return@register
                applyFolderProgress(binding.folderCard, 1f - fraction.coerceIn(0f, 1f))
            },
            onCancel = {
                if (!predictiveActive || closing) return@register
                predictiveActive = false
                predictiveOpenBack()
            },
            onInvoke = {
                if (!predictiveActive) {
                    animateClose()
                    return@register
                }
                predictiveActive = false
                predictiveClose()
            }
        )
        return popup
    }

    // A popup window fits inside the system bars by default, so the
    // full-screen scrim stopped at them and transparent bars showed the
    // undimmed wallpaper as two bright bands (#256). These let the window
    // run under the bars; the insets listener pads the card back clear.
    @Suppress("DEPRECATION")
    private fun layOutInScreen(popup: PopupWindow, root: View) {
        popup.isClippingEnabled = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) popup.setIsLaidOutInScreen(true)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            // Before insets types, the layout flags are what reach the nav bar.
            root.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    // From Android 11 the window's own fit-insets types decide, and
    // PopupWindow has no setter for them: clear them on the shown window's
    // params, which PopupWindow.update() edits in place and so keeps.
    private fun layOutBehindBars(root: View) {
        val decor = root.rootView
        val params = decor.layoutParams as? WindowManager.LayoutParams ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            params.setFitInsetsTypes(0)
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        context.getSystemService(WindowManager::class.java)?.updateViewLayout(decor, params)
    }


    // Real height of one member tile at the cell width, from a probe holder
    // bound off-screen with the longest label (the one most likely to wrap)
    // and its icon box sized as every member's is. Horizontal paging needs
    // it to size a viewport of whole rows.
    // Horizontal folders page by the viewport: a whole page of columns per
    // swipe, settling with its columns square to the edges. PagerSnapHelper
    // centred a single column instead, so with an even column count the
    // tiles at both edges were cut in half after every swipe, and a fling
    // moved one column.
    // onPage: the page come to rest, and how many there are.
    private fun attachColumnPaging(
        grid: androidx.recyclerview.widget.RecyclerView,
        pageWidth: Int,
        smooth: Boolean,
        onPage: (page: Int, pages: Int) -> Unit
    ) {
        if (pageWidth <= 0) return
        // With animations off a page lands at once.
        fun scrollBy(rv: androidx.recyclerview.widget.RecyclerView, dx: Int) =
            if (smooth) rv.smoothScrollBy(dx, 0) else rv.scrollBy(dx, 0)
        fun maxOffset(rv: androidx.recyclerview.widget.RecyclerView) =
            (rv.computeHorizontalScrollRange() - rv.computeHorizontalScrollExtent()).coerceAtLeast(0)
        grid.onFlingListener = object : androidx.recyclerview.widget.RecyclerView.OnFlingListener() {
            override fun onFling(velocityX: Int, velocityY: Int): Boolean {
                val offset = grid.computeHorizontalScrollOffset()
                val page = offset / pageWidth
                val target = (if (velocityX > 0) page + 1 else page) * pageWidth
                scrollBy(grid, target.coerceIn(0, maxOffset(grid)) - offset)
                return true
            }
        }
        grid.addOnScrollListener(object : androidx.recyclerview.widget.RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: androidx.recyclerview.widget.RecyclerView, newState: Int) {
                if (newState != androidx.recyclerview.widget.RecyclerView.SCROLL_STATE_IDLE) return
                // A drag let go without a fling settles on the nearer page.
                val offset = rv.computeHorizontalScrollOffset()
                val target = (((offset + pageWidth / 2) / pageWidth) * pageWidth).coerceIn(0, maxOffset(rv))
                if (target != offset) {
                    scrollBy(rv, target - offset)
                } else {
                    onPage(offset / pageWidth, (rv.computeHorizontalScrollRange() + pageWidth - 1) / pageWidth)
                }
            }
        })
    }

    private fun measureCellHeight(adapter: FolderMemberAdapter, members: List<LauncherItem>, cellWidth: Int): Int {
        val sample = members.maxByOrNull { it.label.length } ?: return context.dp(72)
        adapter.submit(listOf(sample))
        val holder = adapter.createViewHolder(FrameLayout(context), 0)
        adapter.bindViewHolder(holder, 0)
        holder.itemView.measure(
            View.MeasureSpec.makeMeasureSpec(cellWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        return holder.itemView.measuredHeight.coerceAtLeast(1)
    }

    companion object {
        private const val HINT_ALPHA = 0x80
        private const val COUNT_ALPHA = 0xB3

        // A member's icon box grows with the folder's icon size
        // (FolderMemberAdapter), so its cell grows with it, as the drawer's
        // automatic cell does; a smaller icon keeps the base cell for its
        // label.
        private fun cellWidthPx(context: Context, iconScale: Float): Int =
            (context.dp(CELL_WIDTH_DP) * iconScale.coerceAtLeast(1f)).toInt()

        // The member grid's width: a cell per column, as wide as the icon
        // size needs, held inside the screen. The settings preview draws
        // its window at this width too.
        fun gridWidthPx(context: Context, columns: Int, iconScale: Float): Int =
            min(
                columns * cellWidthPx(context, iconScale),
                context.resources.displayMetrics.widthPixels - context.dp(48)
            )

        // How many columns a folder of `count` apps opens with. The preview
        // asks too, to show the window's top-left corner.
        fun columnsFor(context: Context, count: Int, columnsOverride: Int, immersive: Boolean, iconScale: Float): Int {
            if (columnsOverride > 0) return columnsOverride
            val metrics = context.resources.displayMetrics
            val narrowest = (context.dp(MIN_CELL_WIDTH_DP) * iconScale.coerceAtLeast(1f)).toInt()
            val fits = (metrics.widthPixels - context.dp(48)) / narrowest
            val portraitColumns = if (immersive) 4 else autoColumns(count, fits)
            // Landscape has width to spare and very little height: the same
            // column count there makes a tall card that has to scroll before
            // it has shown four apps, so the members lay out wider instead.
            // Capped by what the window can actually hold, and never wider
            // than the folder has members to fill.
            return if (metrics.widthPixels <= metrics.heightPixels) {
                portraitColumns
            } else {
                val fitsWidth = ((metrics.widthPixels - context.dp(48)) / cellWidthPx(context, iconScale))
                    .coerceAtLeast(2)
                (portraitColumns + LANDSCAPE_EXTRA_COLUMNS)
                    .coerceAtMost(fitsWidth)
                    .coerceAtMost(count.coerceAtLeast(2))
            }
        }

        // Auto: the squarest grid for the folder's size, as the reference
        // launcher's folders open (#517): 4 apps 2x2, 9 apps 3x3, 12 apps
        // 4x3, 25 apps 5x5. Past what the screen fits, as many as fit.
        fun autoColumns(count: Int, fits: Int): Int =
            ceil(sqrt(count.toDouble())).toInt().coerceAtLeast(2).coerceAtMost(fits.coerceAtLeast(MIN_AUTO_COLUMNS))

        // 70%-black dim behind the immersive card (#B3000000).
        private const val IMMERSIVE_SCRIM = -0x4D000000

        // Member tile width at the base icon size: the 48dp icon plus room
        // for a one-line 12sp label.
        private const val CELL_WIDTH_DP = 76

        // The narrowest cell Auto packs a big folder into, its label
        // shortened to fit; gridWidthPx narrows the cells to the screen.
        private const val MIN_CELL_WIDTH_DP = 64

        // Auto's columns on the narrowest screen, as before #517.
        private const val MIN_AUTO_COLUMNS = 4

        // Columns a landscape folder gains over its portrait count, trading
        // the height it does not have for the width it does.
        private const val LANDSCAPE_EXTRA_COLUMNS = 2

        private const val OPEN_MS = 240L
        private const val CLOSE_MS = 160L
        private const val SCRIM_MS = 120L
        private const val LIFT_MS = 200L
        const val DEFAULT_WINDOW_RADIUS_DP = 24
        const val GLASS_EDGE_DP = 1.25f
        private const val BLUR_IN_FROM = 0.15f
        private const val BLUR_IN_FOR = 0.5f
        private const val BLUR_OUT = 0.6f

        // Room left between the card's title row and the keyboard's top.
        private const val KEYBOARD_GAP_DP = 12
        // A window card's distance from the screen's edges, wide enough for
        // its shadow to fade out inside the window.
        private const val CARD_MARGIN_DP = 20
        private const val OFFSET_GAP_DP = 10
        // Between a card and the dock it stays above.
        private const val DOCK_GAP_DP = 8
        // Estimates for sizing the grid above the dock before the card is
        // measured: the status bar, the title row with the card's padding,
        // the padding alone, and the least grid left to scroll in.
        private const val STATUS_ROOM_DP = 48
        private const val CARD_CHROME_DP = 88
        private const val CARD_PADDING_DP = 32
        private const val MIN_GRID_DP = 96

        // Material fast-out-slow-in out, and its accelerating counterpart
        // for collapsing back into the icon.
        private val EXPAND = PathInterpolator(0.4f, 0f, 0.2f, 1f)
        private val COLLAPSE = PathInterpolator(0.4f, 0f, 1f, 1f)
    }
}
