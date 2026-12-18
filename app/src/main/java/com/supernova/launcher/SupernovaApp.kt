package com.supernova.launcher

import android.app.Application
import android.content.res.Resources
import android.os.LocaleList
import android.util.Log
import com.supernova.launcher.data.DeviceProfile
import com.supernova.launcher.ui.theme.ThemeEngine
import com.supernova.launcher.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import java.io.File

class SupernovaApp : Application() {

    // The app's one set of services (AppGraph); every screen draws from it.
    val graph: AppGraph by lazy { AppGraph(this) }

    // Shared automation evaluator/arbiter and its local state.
    val automation: com.supernova.launcher.automation.AutomationHub by lazy {
        com.supernova.launcher.automation.AutomationHub(this)
    }

    // Activities between onStart and onStop. A launcher stays bound by its
    // notification listener, so Android may not deliver TRIM_MEMORY_UI_HIDDEN
    // when another app covers it; the last stop is our reliable signal that
    // all of our UI is hidden.
    private var startedActivities = 0

    // True while any Supernova screen is started. Background listeners use
    // this to skip work that only matters for a visible launcher.
    @Volatile
    var uiVisible: Boolean = false
        private set

    override fun onCreate() {
        super.onCreate()
        installCrashHandler()
        Diagnostics.install(this)
        com.supernova.launcher.data.AnimationSpeedStore.init(this)
        com.supernova.launcher.data.StoreRecovery.install(this)
        com.supernova.launcher.data.LauncherPreferences.migrateLegacyStores(this)
        applyStoredTheme()
        AppLanguage.install(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: android.app.Activity) {
                startedActivities++
                if (startedActivities == 1) {
                    uiVisible = true
                    com.supernova.launcher.notification.SupernovaNotificationListener
                        .refreshForUi(this@SupernovaApp)
                }
            }

            override fun onActivityStopped(activity: android.app.Activity) {
                if (startedActivities > 0) startedActivities--
                if (startedActivities == 0) {
                    uiVisible = false
                    // Fully hidden: keep the pinned home/dock/neighbour set
                    // hot, drop the cold drawer/off-page tail. The disk cache
                    // refills on demand when the launcher returns.
                    runCatching {
                        graph.catalog.trimMemory(
                            com.supernova.launcher.data.IconMemoryBudget.BACKGROUND
                        )
                        com.supernova.launcher.ui.GlassPillDrawable.trimCaches()
                        com.supernova.launcher.ui.LiquidGlassDrawable.trimCaches()
                        com.supernova.launcher.ui.SearchMarks.forget()
                    }
                }
            }

            override fun onActivityCreated(activity: android.app.Activity, state: android.os.Bundle?) = Unit
            override fun onActivityResumed(activity: android.app.Activity) = Unit
            override fun onActivityPaused(activity: android.app.Activity) = Unit
            override fun onActivitySaveInstanceState(activity: android.app.Activity, state: android.os.Bundle) = Unit
            override fun onActivityDestroyed(activity: android.app.Activity) = Unit
        })
    }

    // Trim the process-wide icon cache even when no launcher activity is
    // alive to receive the callback (the notification listener can keep the
    // process around; the launcher activity itself may have been destroyed).
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        runCatching { graph.catalog.trimMemory(level) }
    }

    // Android 12 and older: the app's strings in the language picked in
    // Settings (AppLanguage), null while it follows the phone's.
    private var languageTags = ""
    private var languageResources: Resources? = null

    override fun getResources(): Resources = languageResources ?: super.getResources()

    // The phone's languages, best match for the app first, as Android sets
    // the process default from them (AppLanguage.keepPhoneDefault).
    val phoneLocales: LocaleList get() = super.getResources().configuration.locales

    // The language this process's own strings come in, as BCP 47 tags; ""
    // for the phone's. Android 13 and later do this themselves.
    fun useLanguage(tags: String) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU || tags == languageTags) return
        languageTags = tags
        languageResources = tags.takeIf { it.isNotEmpty() }?.let {
            // Follows the phone's other changes (dark theme, font size), as
            // any context made this way does.
            createConfigurationContext(AppLanguage.overrideFor(it)).resources
        }
    }

    // Night mode must be set before the first activity inflates anything, so
    // this one preference read is deliberately synchronous.
    private fun applyStoredTheme() {
        runLogged("apply stored theme") {
            val preferences = graph.preferences
            val prefs = runBlocking {
                com.supernova.launcher.data.FolderOpenMotionStore.migrateFromDataStore(this@SupernovaApp)
                // Before the first snapshot, so the launcher's first frame is
                // already on the grid this screen deserves.
                preferences.applyDeviceProfileOnce(DeviceProfile.forDevice(this@SupernovaApp))
                // An unreadable store came back empty: the newest automatic
                // backup goes in before anything reads the settings.
                com.supernova.launcher.data.StoreRecovery.recover(
                    this@SupernovaApp, graph.repository, preferences, graph.catalog
                )
                preferences.snapshot()
            }
            ThemeEngine.applyMode(this@SupernovaApp, prefs)
        }
    }

    private fun installCrashHandler() {
        val fallback = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                crashLog(this@SupernovaApp).appendText(
                    "\n$CRASH_ENTRY${java.time.Instant.now()} ===\n" +
                        "Version: ${versionLabel(this@SupernovaApp)}\n" +
                        "Thread: ${thread.name}\n" +
                        Log.getStackTraceString(throwable) +
                        "\n"
                )
            }
            fallback?.uncaughtException(thread, throwable)
        }
    }

    companion object {
        // Every entry opens with this marker, so a count of lines starting
        // with it is the number of crashes on record.
        const val CRASH_ENTRY = "=== "

        // Settings > About shares it: without a crash reporter, it is the
        // only way a tester's stack traces get back to the developer.
        fun crashLog(context: android.content.Context): File =
            File(context.filesDir, "supernova_crash.log")

        fun crashCount(context: android.content.Context): Int = runCatching {
            crashLog(context).takeIf { it.exists() }
                ?.useLines { lines -> lines.count { it.startsWith(CRASH_ENTRY) } }
        }.getOrNull() ?: 0

        // "0.1 (1)": versionName and versionCode, as About shows them.
        fun versionLabel(context: android.content.Context): String? = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "${info.versionName} (${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(info)})"
        }.getOrNull()
    }
}
