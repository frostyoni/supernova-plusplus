package com.supernova.launcher.ui

import android.view.animation.DecelerateInterpolator
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.RecyclerView

class FolderItemAnimator : DefaultItemAnimator() {
    init {
        addDuration = DURATION_MS
        removeDuration = DURATION_MS
        moveDuration = DURATION_MS
        changeDuration = DURATION_MS
    }

    override fun animateRemove(holder: RecyclerView.ViewHolder): Boolean {
        endAnimation(holder)
        val view = holder.itemView
        view.animate()
            .alpha(0f)
            .scaleX(REMOVE_SCALE)
            .scaleY(REMOVE_SCALE)
            .setDuration(removeDuration)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                dispatchRemoveFinished(holder)
                view.alpha = 1f
                view.scaleX = 1f
                view.scaleY = 1f
            }
            .start()
        return false
    }

    private companion object {
        const val DURATION_MS = 180L
        const val REMOVE_SCALE = 0.82f
    }
}
