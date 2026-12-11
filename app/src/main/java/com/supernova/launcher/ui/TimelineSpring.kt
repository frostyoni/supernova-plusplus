package com.supernova.launcher.ui

import android.view.Choreographer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt

// Critically-damped, velocity-coupled spring over normalized 0..1 timeline
// progress. Runs on Choreographer so frame pacing matches the display (60/90/
// 120/144Hz), and can be cancelled mid-flight to hand its exact (value,
// velocity) back to a new gesture without any jump.
object TimelineSpring {

    data class State(val value: Float, val velocity: Float)

    // Natural stiffness & damping ratio for a crisp, zero-overshoot settle on
    // normalized 0..1 progress.
    const val DEFAULT_STIFFNESS = 340f
    const val DEFAULT_DAMPING_RATIO = 0.96f

    // Projected lookahead when deciding whether a released drag finishes open
    // or closed. A moderate flick past 0.25 projects over 0.5 and finishes.
    const val PROJECTION_SEC = 0.14f

    private const val MAX_FRAME_DT = 0.032f
    private const val MAX_SUBSTEP_DT = 1f / 240f
    private const val VALUE_EPS = 0.0015f
    private const val VELOCITY_EPS = 0.01f

    // Decides target (true = 1f open, false = 0f closed) from the current
    // normalized progress and release velocity (progress units / second).
    fun shouldFinishOpen(progress: Float, velocityPerSec: Float, cancelled: Boolean): Boolean {
        if (cancelled) return false
        val projected = progress + velocityPerSec * PROJECTION_SEC
        return projected >= 0.5f
    }

    // Advances the spring by dtSec using sub-stepped semi-implicit Euler so
    // high stiffness remains unconditionally stable even on a dropped frame.
    fun step(
        state: State,
        target: Float,
        dtSec: Float,
        stiffness: Float = DEFAULT_STIFFNESS,
        dampingRatio: Float = DEFAULT_DAMPING_RATIO
    ): State {
        val dt = dtSec.coerceIn(0f, MAX_FRAME_DT)
        if (dt <= 0f) return state
        val steps = ceil(dt / MAX_SUBSTEP_DT).toInt().coerceAtLeast(1)
        val h = dt / steps
        val damping = 2f * dampingRatio * sqrt(stiffness)
        var x = state.value
        var v = state.velocity
        repeat(steps) {
            val accel = -stiffness * (x - target) - damping * v
            v += accel * h
            x += v * h
        }
        return State(x, v)
    }

    fun isSettled(state: State, target: Float): Boolean =
        abs(state.value - target) <= VALUE_EPS && abs(state.velocity) <= VELOCITY_EPS

    // Effective stiffness scaled for the user's animation speed multiplier
    // (speed = 1f normal, 0.5f twice as fast, 2f twice as slow).
    fun scaledStiffness(speed: Float, baseStiffness: Float = DEFAULT_STIFFNESS): Float {
        val clamped = speed.coerceIn(0.25f, 3f)
        return baseStiffness / (clamped * clamped)
    }

    class Runner {
        private var running = false
        private var state = State(0f, 0f)
        private var goal = 0f
        private var stiffness = DEFAULT_STIFFNESS
        private var dampingRatio = DEFAULT_DAMPING_RATIO
        private var lastFrameNanos = 0L
        private var onUpdate: ((Float) -> Unit)? = null
        private var onSettled: (() -> Unit)? = null

        val isRunning: Boolean get() = running
        val target: Float get() = goal
        val currentValue: Float get() = state.value
        val currentVelocity: Float get() = state.velocity

        private val frameCallback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (!running) return
                val dt = if (lastFrameNanos == 0L) {
                    1f / 60f
                } else {
                    ((frameTimeNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, MAX_FRAME_DT)
                }
                lastFrameNanos = frameTimeNanos
                state = step(state, goal, dt, stiffness, dampingRatio)
                if (isSettled(state, goal)) {
                    state = State(goal, 0f)
                    running = false
                    val update = onUpdate
                    val settled = onSettled
                    onUpdate = null
                    onSettled = null
                    update?.invoke(goal)
                    settled?.invoke()
                } else {
                    onUpdate?.invoke(state.value.coerceIn(0f, 1f))
                    Choreographer.getInstance().postFrameCallback(this)
                }
            }
        }

        fun start(
            initialValue: Float,
            initialVelocity: Float,
            target: Float,
            speed: Float = 1f,
            dampingRatio: Float = DEFAULT_DAMPING_RATIO,
            onUpdate: (Float) -> Unit,
            onSettled: () -> Unit = {}
        ) {
            cancel()
            val clampedTarget = target.coerceIn(0f, 1f)
            if (speed <= 0f) {
                state = State(clampedTarget, 0f)
                goal = clampedTarget
                onUpdate(clampedTarget)
                onSettled()
                return
            }
            this.state = State(initialValue.coerceIn(0f, 1f), initialVelocity)
            this.goal = clampedTarget
            this.stiffness = scaledStiffness(speed)
            this.dampingRatio = dampingRatio
            this.lastFrameNanos = 0L
            this.onUpdate = onUpdate
            this.onSettled = onSettled
            this.running = true
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }

        // Stops the spring immediately without firing onSettled and returns
        // the exact live (value, velocity) so a new drag or reversal can pick
        // up seamlessly.
        fun cancel(): State {
            if (running) {
                running = false
                Choreographer.getInstance().removeFrameCallback(frameCallback)
            }
            onUpdate = null
            onSettled = null
            return state
        }
    }
}
