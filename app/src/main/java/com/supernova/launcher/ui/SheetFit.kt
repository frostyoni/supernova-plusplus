package com.supernova.launcher.ui

import android.os.Build
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.isGone
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams

// Keeps a fixed-height list in a bottom sheet clear of the keyboard.
// Material's edge-to-edge sheet pads itself for the IME instead of shrinking
// its window, so the list takes its height from the inset rather than from
// the window or the coordinator changing size.
object SheetFit {

    fun listHeight(available: Int, chrome: Int, gap: Int, minHeight: Int, maxHeight: Int): Int =
        (available - chrome - gap).coerceIn(minHeight, maxHeight)
}

@Suppress("DEPRECATION")
private fun imeBottom(insets: WindowInsetsCompat): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
    } else {
        insets.systemWindowInsetBottom
    }

private fun View.availableHeight(insets: WindowInsetsCompat): Int {
    val bars = insets.getInsets(
        WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
    )
    val screen = resources.displayMetrics.heightPixels
    return (screen - bars.top - maxOf(bars.bottom, imeBottom(insets))).coerceAtLeast(0)
}

private fun chromeHeight(root: View, frame: View): Int {
    var total = root.paddingTop + root.paddingBottom
    val group = root as? ViewGroup ?: return total
    for (index in 0 until group.childCount) {
        val child = group.getChildAt(index)
        if (child === frame || child.isGone) continue
        total += child.height
        val params = child.layoutParams as? ViewGroup.MarginLayoutParams
        if (params != null) total += params.topMargin + params.bottomMargin
    }
    return total
}

internal fun View.fitListAboveKeyboard(
    frame: View,
    maxHeight: Int,
    gap: Int,
    minHeight: Int
) {
    val root = this
    var scheduled = false

    fun applyFit() {
        val insets = ViewCompat.getRootWindowInsets(root) ?: return
        val chrome = chromeHeight(root, frame)
        if (chrome <= 0) return
        val fits = SheetFit.listHeight(
            root.availableHeight(insets), chrome, gap, minHeight, maxHeight
        )
        if (frame.layoutParams?.height != fits) {
            frame.updateLayoutParams { height = fits }
        }
    }

    fun scheduleFit() {
        if (scheduled) return
        scheduled = true
        if (!root.post {
                scheduled = false
                applyFit()
            }
        ) {
            scheduled = false
        }
    }

    ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
        scheduleFit()
        insets
    }
    root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> scheduleFit() }
    root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) {
            view.removeOnAttachStateChangeListener(this)
            ViewCompat.requestApplyInsets(view)
        }

        override fun onViewDetachedFromWindow(view: View) = Unit
    })
    if (root.isAttachedToWindow) ViewCompat.requestApplyInsets(root)
    scheduleFit()
}
