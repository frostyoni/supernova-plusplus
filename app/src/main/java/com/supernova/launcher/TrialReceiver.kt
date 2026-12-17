package com.supernova.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.supernova.launcher.data.TrialStore
import com.supernova.launcher.notification.TrialNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

// Shade actions and the trial timer. When a launcher activity is live it
// owns the wipe + dock restore; otherwise this receiver restores a scene
// baseline directly so Revert still works from a cold process.
class TrialReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val app = context.applicationContext
        when (action) {
            TrialNotification.ACTION_KEEP -> {
                TrialStore.clear(app)
                com.supernova.launcher.data.SceneWallpapers.delete(
                    app, "${com.supernova.launcher.data.SceneWallpapers.SCENE_TRIAL_SLOT}.jpg"
                )
                com.supernova.launcher.data.SceneWallpapers.delete(
                    app, "${com.supernova.launcher.data.SceneWallpapers.SCENE_TRIAL_APPLIED_SLOT}.jpg"
                )
                TrialNotification.cancel(app)
                LauncherActivity.live()?.onTrialKept()
                Toast.makeText(app, R.string.trial_kept, Toast.LENGTH_SHORT).show()
            }
            TrialNotification.ACTION_REVERT, TrialNotification.ACTION_EXPIRE -> {
                val timedOut = action == TrialNotification.ACTION_EXPIRE
                val live = LauncherActivity.live()
                if (live != null) {
                    live.onTrialRevert(timedOut)
                    return
                }
                val pending = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        revertWithoutActivity(app, timedOut)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    private suspend fun revertWithoutActivity(app: Context, timedOut: Boolean) {
        val active = TrialStore.read(app) ?: run {
            TrialNotification.cancel(app)
            return
        }
        val graph = (app as? SupernovaApp)?.graph
        var unavailable = false
        when (active.kind) {
            TrialStore.Kind.SCENE -> if (active.baselineJson.isNotBlank() && graph != null) {
                val prefs = graph.preferences.snapshot()
                val outcome = runCatching {
                    graph.repository.restoreSceneBaseline(
                        active.baselineJson,
                        prefs,
                        active.appliedJson.takeIf { it.isNotBlank() },
                        { pkg, serial -> graph.catalog.isInstalled(pkg, serial) },
                        widgetBound(app)
                    )
                }
                unavailable = outcome.getOrNull()?.baselineUnavailable == true
                outcome.onFailure { Diagnostics.caught("trial revert scene", it) }
            }
            TrialStore.Kind.CONTEXT -> if (graph != null) {
                // The live activity restores its in-memory dock page; with no
                // activity alive the forced page may still be the remembered
                // one, so put the saved baseline back on disk.
                val prefs = runCatching { graph.preferences.snapshot() }.getOrNull()
                if (prefs?.dockRememberPosition == true) {
                    runCatching {
                        graph.preferences.setDockPageState(active.baselineDockPage)
                    }.onFailure { Diagnostics.caught("trial revert dock page", it) }
                }
            }
        }
        TrialStore.clear(app)
        com.supernova.launcher.data.SceneWallpapers.delete(
            app, "${com.supernova.launcher.data.SceneWallpapers.SCENE_TRIAL_SLOT}.jpg"
        )
        com.supernova.launcher.data.SceneWallpapers.delete(
            app, "${com.supernova.launcher.data.SceneWallpapers.SCENE_TRIAL_APPLIED_SLOT}.jpg"
        )
        TrialNotification.cancel(app)
        val msg = when {
            unavailable -> R.string.automation_baseline_applied_missing
            timedOut -> R.string.trial_expired
            else -> R.string.trial_reverted
        }
        CoroutineScope(Dispatchers.Main).launch {
            Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
        }
    }

    private fun widgetBound(app: Context): (Int, String?) -> Boolean {
        val manager = android.appwidget.AppWidgetManager.getInstance(app)
        val hostIds = com.supernova.launcher.widget.SupernovaWidgetHost(
            app, com.supernova.launcher.widget.SupernovaWidgetHost.HOST_ID
        ).appWidgetIds.toSet()
        return { id, provider ->
            id in hostIds && provider != null &&
                manager.getAppWidgetInfo(id)?.provider?.flattenToString() == provider
        }
    }
}
