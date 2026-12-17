@file:Suppress("ReturnCount")

package com.supernova.launcher.ui

import android.os.Build
import android.view.View
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.RequiresApi

// Thin wrapper over the platform back dispatcher so overlays (drawer,
// folders, bottom sheets) can follow a predictive back gesture from API 34
// and still handle plain back from API 33. Below 33 callers keep their
// existing key/BackPressed handling.
object PredictiveBack {

    class Handle internal constructor(
        private val dispatcher: OnBackInvokedDispatcher,
        private val callback: OnBackInvokedCallback
    ) {
        private var registered = true

        fun unregister() {
            if (!registered) return
            registered = false
            runCatching { dispatcher.unregisterOnBackInvokedCallback(callback) }
        }
    }

    @Suppress("NewApi")
    fun register(
        view: View,
        onStart: () -> Unit,
        onProgress: (Float) -> Unit,
        onCancel: () -> Unit,
        onInvoke: () -> Unit
    ): Handle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val dispatcher = runCatching { view.findOnBackInvokedDispatcher() }.getOrNull() ?: return null
        return register(dispatcher, onStart, onProgress, onCancel, onInvoke)
    }

    @Suppress("NewApi")
    fun register(
        dispatcher: OnBackInvokedDispatcher,
        onStart: () -> Unit,
        onProgress: (Float) -> Unit,
        onCancel: () -> Unit,
        onInvoke: () -> Unit
    ): Handle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val callback: OnBackInvokedCallback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            animationCallback(onStart, onProgress, onCancel, onInvoke)
        } else {
            OnBackInvokedCallback { onInvoke() }
        }
        runCatching {
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
        }.onFailure { return null }
        return Handle(dispatcher, callback)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun animationCallback(
        onStart: () -> Unit,
        onProgress: (Float) -> Unit,
        onCancel: () -> Unit,
        onInvoke: () -> Unit
    ): OnBackInvokedCallback = object : OnBackAnimationCallback {
        override fun onBackStarted(backEvent: BackEvent) {
            onStart()
            onProgress(0f)
        }

        override fun onBackProgressed(backEvent: BackEvent) {
            onProgress(backEvent.progress.coerceIn(0f, 1f))
        }

        override fun onBackCancelled() = onCancel()

        override fun onBackInvoked() = onInvoke()
    }
}
