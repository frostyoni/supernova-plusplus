@file:Suppress("MagicNumber", "ReturnCount", "CyclomaticComplexMethod", "TooManyFunctions", "LongParameterList")

package com.supernova.launcher.automation

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

// UI/launcher operations a macro step can perform. LauncherActivity supplies
// the implementation; MacroRuntime owns sequencing, waits, conditions,
// cancellation and reentrancy protection.
interface MacroHost {
    fun applyMacroScene(target: String, origin: SceneApplySource, onDone: (Boolean) -> Unit)
    fun releaseManualOverride()
    fun launchMacroApp(target: String): Boolean
    fun showMacroPopupWidget(target: String): Boolean
    fun selectMacroStackMember(target: String, number: Int?): Boolean
    fun navigateMacroPage(number: Int?): Boolean
    fun navigateMacroWidget(target: String): Boolean
    fun openMacroFolder(target: String): Boolean
    suspend fun macroFacts(): AutomationFacts?
    suspend fun sceneActive(target: String): Boolean
    fun manualOverrideActive(): Boolean
    fun logMacro(type: AutomationEventType, title: String, detail: String)
}

object MacroRuntime {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val running = ConcurrentHashMap<String, Job>()
    private val lastStartedAt = ConcurrentHashMap<String, Long>()
    private const val MAX_STEPS = 64
    private const val MAX_WAIT_SECONDS = 30
    private const val MAX_TOTAL_MS = 60_000L
    private const val COOLDOWN_MS = 400L

    fun isRunning(key: String): Boolean = running[key]?.isActive == true

    fun runByToken(
        context: Context,
        query: String,
        origin: SceneApplySource,
        host: MacroHost,
        onDone: ((Boolean) -> Unit)? = null
    ): Boolean {
        val macro = AutomationMacros.match(context, query) ?: return false
        val args = AutomationMacros.parseArguments(AutomationMacros.argumentText(query))
        runMacro(
            macro,
            origin,
            host,
            resolveMacro = { findByIdOrToken(context, it) },
            args = args,
            onDone = onDone
        )
        return true
    }

    fun runById(
        context: Context,
        macroIdOrToken: String,
        origin: SceneApplySource,
        host: MacroHost,
        args: List<String> = emptyList(),
        onDone: ((Boolean) -> Unit)? = null
    ) {
        val macro = findByIdOrToken(context, macroIdOrToken)
        if (macro == null) {
            host.logMacro(AutomationEventType.FAILED, macroIdOrToken, "Macro not found")
            onDone?.invoke(false)
            return
        }
        runMacro(
            macro,
            origin,
            host,
            resolveMacro = { findByIdOrToken(context, it) },
            args = args,
            onDone = onDone
        )
    }

    private fun findByIdOrToken(context: Context, target: String): AutomationMacro? =
        AutomationMacros.list(context).firstOrNull {
            it.id == target || it.token.equals(target.removePrefix("!"), ignoreCase = true)
        }

    fun cancelAll() {
        running.values.forEach { it.cancel() }
        running.clear()
    }

    internal fun runMacro(
        macro: AutomationMacro,
        origin: SceneApplySource,
        host: MacroHost,
        resolveMacro: (String) -> AutomationMacro? = { null },
        args: List<String> = emptyList(),
        onDone: ((Boolean) -> Unit)? = null
    ) {
        val key = macro.id.ifBlank { macro.token }
        val now = System.currentTimeMillis()
        val last = lastStartedAt[key] ?: 0L
        if (isRunning(key) || now - last < COOLDOWN_MS) {
            // Reentrancy/cooldown guard: a scene -> macro -> scene loop is
            // suppressed and explained instead of running away.
            host.logMacro(
                AutomationEventType.SUPPRESSED, macroLabel(macro),
                if (isRunning(key)) "Macro already running; loop prevented" else "Cooldown after recent run"
            )
            onDone?.invoke(false)
            return
        }
        lastStartedAt[key] = now
        val job = scope.launch(start = CoroutineStart.LAZY) {
            var ok = false
            var failure: String? = null
            var cancelled = false
            try {
                val outcome = withTimeoutOrNull(MAX_TOTAL_MS) {
                    execute(resolveMacro, macro, origin, host, args)
                }
                if (outcome == null) {
                    // Timed out: withTimeoutOrNull only returns null for the
                    // cancellation; execute reports success as an empty string.
                    failure = "Macro failed or timed out"
                    ok = false
                } else {
                    ok = outcome.isEmpty()
                    failure = outcome.ifEmpty { null }
                }
            } catch (cancel: CancellationException) {
                cancelled = true
                throw cancel
            } finally {
                running.remove(key, coroutineContext[Job])
                if (cancelled) {
                    host.logMacro(AutomationEventType.SUPPRESSED, macroLabel(macro), "Macro cancelled")
                } else {
                    host.logMacro(
                        if (ok) AutomationEventType.APPLIED else AutomationEventType.FAILED,
                        macroLabel(macro),
                        if (ok) "Macro finished" else failure ?: "Macro failed or timed out"
                    )
                }
                onDone?.invoke(ok)
            }
        }
        running[key] = job
        job.start()
    }

    private fun macroLabel(macro: AutomationMacro): String =
        macro.name.ifBlank { "!${macro.token}" }

    // Returns an empty string on success, or the failure reason for the
    // history log. Callers use timeout wrapper's null to tell timeout apart.
    private suspend fun execute(
        resolveMacro: (String) -> AutomationMacro?,
        macro: AutomationMacro,
        origin: SceneApplySource,
        host: MacroHost,
        args: List<String>
    ): String {
        if (macro.steps.isEmpty()) return "Macro has no steps"
        for (step in macro.steps.take(MAX_STEPS)) {
            if (!conditionHolds(step.onlyIf, host)) continue
            val target = AutomationMacros.substitute(step.target, args)
                ?: return "Missing macro argument in target"
            val number = if (step.numberArg != null) {
                AutomationMacros.resolveNumber(step, args)
                    ?: return "Missing or invalid macro argument {${step.numberArg}}"
            } else {
                step.number
            }
            // Stack member is stored 0-based; a supplied argument is typed as
            // the 1-based member number shown in the picker/labels.
            val stackIndex = if (step.action == MacroActionKind.SELECT_WIDGET_STACK_MEMBER &&
                step.numberArg != null
            ) {
                number?.minus(1)
            } else {
                number
            }
            val ok = when (step.action) {
                MacroActionKind.APPLY_SCENE -> applyScene(target, origin, host)
                MacroActionKind.RELEASE_MANUAL_OVERRIDE -> {
                    host.releaseManualOverride()
                    true
                }
                MacroActionKind.LAUNCH_APP -> host.launchMacroApp(target)
                MacroActionKind.SHOW_POPUP_WIDGET -> host.showMacroPopupWidget(target)
                MacroActionKind.SELECT_WIDGET_STACK_MEMBER ->
                    host.selectMacroStackMember(target, stackIndex)
                MacroActionKind.NAVIGATE_PAGE -> host.navigateMacroPage(number)
                MacroActionKind.NAVIGATE_WIDGET -> host.navigateMacroWidget(target)
                MacroActionKind.OPEN_FOLDER -> host.openMacroFolder(target)
                MacroActionKind.RUN_MACRO -> runNested(resolveMacro, host, target, origin, args)
                MacroActionKind.WAIT -> {
                    val seconds = (number ?: 0).coerceIn(0, MAX_WAIT_SECONDS)
                    if (seconds > 0) delay(seconds * 1_000L)
                    true
                }
            }
            if (!ok) return "Macro step failed"
        }
        return ""
    }

    private suspend fun applyScene(target: String, origin: SceneApplySource, host: MacroHost): Boolean =
        suspendCancellableCoroutine { cont ->
            host.applyMacroScene(target, origin) { ok ->
                if (cont.isActive) cont.resume(ok)
            }
        }

    private suspend fun runNested(
        resolveMacro: (String) -> AutomationMacro?,
        host: MacroHost,
        target: String,
        origin: SceneApplySource,
        args: List<String>
    ): Boolean {
        val macro = resolveMacro(target) ?: return false
        val deferred = CompletableDeferred<Boolean>()
        runMacro(macro, origin, host, resolveMacro, args) { deferred.complete(it) }
        return deferred.await()
    }

    private suspend fun conditionHolds(condition: MacroCondition?, host: MacroHost): Boolean {
        condition ?: return true
        return when (condition.kind) {
            MacroConditionKind.MANUAL_OVERRIDE -> host.manualOverrideActive()
            MacroConditionKind.SCENE_ACTIVE -> host.sceneActive(condition.value)
            MacroConditionKind.CHARGING_ANY -> {
                val facts = host.macroFacts() ?: return false
                facts.charging == com.supernova.launcher.data.ChargingCondition.CHARGING
            }
            MacroConditionKind.NOT_CHARGING -> {
                val facts = host.macroFacts() ?: return false
                facts.charging == com.supernova.launcher.data.ChargingCondition.NOT_CHARGING
            }
            MacroConditionKind.BLUETOOTH_AUDIO -> {
                val facts = host.macroFacts() ?: return false
                facts.outputs.any { it.kind == com.supernova.launcher.data.OutputKind.BLUETOOTH }
            }
            MacroConditionKind.WIRED_HEADPHONES -> {
                val facts = host.macroFacts() ?: return false
                facts.outputs.any { it.kind == com.supernova.launcher.data.OutputKind.WIRED }
            }
            MacroConditionKind.MEDIA_PLAYING -> (host.macroFacts()?.mediaPlaying == true)
        }
    }
}
