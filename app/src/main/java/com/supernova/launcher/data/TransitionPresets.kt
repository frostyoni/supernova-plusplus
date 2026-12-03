@file:Suppress("MagicNumber", "MaxLineLength")

package com.supernova.launcher.data

// Transitions to start from, each one a spec a person can read and edit.
//
// The convention every preset follows, and the one the builder's hint states:
// a lane is an EXTRA on top of the pager's own slide, measured by distance
// from rest (0 = the page in view, 1 = a whole page away). So a lane is
// identity at 0, and whatever it does when far away is at 1. A chip that
// starts at 0 with a non-identity value snaps the page as it arrives.
object TransitionPresets {

    val nod: CustomTransition = CustomTransition.example

    // Both pages hold still and dissolve into one another: the move cancels
    // the pager's slide, so only the fade is left.
    val crossfade = CustomTransition(
        name = "Crossfade",
        incoming = listOf(
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.MOVE_X, 0f, -1f),
            CustomTransition.Chip(0f, 0.6f, CustomTransition.Channel.ALPHA, 1f, 0f, CustomTransition.Ease.EASE_OUT)
        ),
        outgoing = listOf(
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.MOVE_X, 0f, 1f),
            CustomTransition.Chip(0f, 0.7f, CustomTransition.Channel.ALPHA, 1f, 0f, CustomTransition.Ease.EASE_IN)
        )
    )

    // Two planes at different rates: the arriving page leads, the leaving
    // one trails farther and shrinks away.
    val drift = CustomTransition(
        name = "Drift",
        incoming = listOf(
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.MOVE_X, 0f, -0.32f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 0.8f, CustomTransition.Channel.SCALE, 1f, 0.96f, CustomTransition.Ease.EASE_OUT)
        ),
        outgoing = listOf(
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.MOVE_X, 0f, 0.45f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 0.9f, CustomTransition.Channel.SCALE, 1f, 0.9f, CustomTransition.Ease.EASE_IN),
            CustomTransition.Chip(0.2f, 1f, CustomTransition.Channel.ALPHA, 1f, 0f, CustomTransition.Ease.EASE_IN)
        )
    )

    // Arrives with a spring in its scale, from small and transparent, with a
    // brief overshoot as it lands.
    val pop = CustomTransition(
        name = "Pop",
        incoming = listOf(
            CustomTransition.Chip(0f, 0.6f, CustomTransition.Channel.SCALE, 1f, 0.85f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0.6f, 0.9f, CustomTransition.Channel.SCALE, 0.85f, 1.06f, CustomTransition.Ease.OVERSHOOT),
            CustomTransition.Chip(0.9f, 1f, CustomTransition.Channel.SCALE, 1.06f, 1f, CustomTransition.Ease.EASE_IN_OUT),
            CustomTransition.Chip(0f, 0.45f, CustomTransition.Channel.ALPHA, 1f, 0f, CustomTransition.Ease.EASE_OUT)
        ),
        outgoing = listOf(
            CustomTransition.Chip(0f, 0.7f, CustomTransition.Channel.SCALE, 1f, 0.94f, CustomTransition.Ease.EASE_IN),
            CustomTransition.Chip(0f, 0.6f, CustomTransition.Channel.ALPHA, 1f, 0f, CustomTransition.Ease.EASE_IN)
        )
    )

    // Rises into place from below, as a sheet would.
    val lift = CustomTransition(
        name = "Lift",
        incoming = listOf(
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.MOVE_Y, 0f, 0.22f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 0.5f, CustomTransition.Channel.ALPHA, 1f, 0f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 0.8f, CustomTransition.Channel.SCALE, 1f, 0.92f, CustomTransition.Ease.EASE_OUT)
        ),
        outgoing = listOf(
            CustomTransition.Chip(0f, 0.8f, CustomTransition.Channel.MOVE_Y, 0f, -0.06f, CustomTransition.Ease.EASE_IN),
            CustomTransition.Chip(0f, 0.7f, CustomTransition.Channel.ALPHA, 1f, 0f, CustomTransition.Ease.EASE_IN),
            CustomTransition.Chip(0f, 0.8f, CustomTransition.Channel.SCALE, 1f, 0.97f, CustomTransition.Ease.EASE_IN)
        )
    )

    // A full in-plane turn that unwinds as the page lands.
    val spin = CustomTransition(
        name = "Spin",
        incoming = listOf(
            CustomTransition.Chip(0f, 0.85f, CustomTransition.Channel.ROLL, 0f, -28f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 0.8f, CustomTransition.Channel.SCALE, 1f, 0.9f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 0.4f, CustomTransition.Channel.ALPHA, 1f, 0f, CustomTransition.Ease.EASE_OUT)
        ),
        outgoing = listOf(
            CustomTransition.Chip(0f, 0.8f, CustomTransition.Channel.ROLL, 0f, 14f, CustomTransition.Ease.EASE_IN),
            CustomTransition.Chip(0f, 0.7f, CustomTransition.Channel.ALPHA, 1f, 0f, CustomTransition.Ease.EASE_IN)
        )
    )

    // Drops in from above like a curtain, the old page dimming and receding
    // behind it.
    val curtain = CustomTransition(
        name = "Curtain",
        incoming = listOf(
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.MOVE_Y, 0f, -0.42f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 0.6f, CustomTransition.Channel.Z, 0f, 60f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 0.45f, CustomTransition.Channel.ALPHA, 1f, 0f, CustomTransition.Ease.EASE_OUT)
        ),
        outgoing = listOf(
            CustomTransition.Chip(0f, 0.6f, CustomTransition.Channel.ALPHA, 1f, 0f, CustomTransition.Ease.EASE_IN),
            CustomTransition.Chip(0f, 0.8f, CustomTransition.Channel.SCALE, 1f, 0.94f, CustomTransition.Ease.EASE_IN)
        )
    )

    // A deep vertical tilt from below: the page leans back in Z as it lands.
    val tilt = CustomTransition(
        name = "Tilt",
        incoming = listOf(
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.PITCH, 0f, 28f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 0.8f, CustomTransition.Channel.Z, 0f, 90f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 0.5f, CustomTransition.Channel.ALPHA, 1f, 0f, CustomTransition.Ease.EASE_OUT)
        ),
        outgoing = listOf(
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.PITCH, 0f, -24f, CustomTransition.Ease.EASE_IN),
            CustomTransition.Chip(0f, 0.7f, CustomTransition.Channel.ALPHA, 1f, 0f, CustomTransition.Ease.EASE_IN)
        )
    )

    // A near edge-on turn around the vertical axis: clearly a flip, not a
    // small horizontal tilt.
    val flip = CustomTransition(
        name = "Flip",
        incoming = listOf(
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.YAW, 0f, 68f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 0.8f, CustomTransition.Channel.SCALE, 1f, 0.94f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 0.35f, CustomTransition.Channel.ALPHA, 1f, 0f, CustomTransition.Ease.EASE_OUT)
        ),
        outgoing = listOf(
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.YAW, 0f, -68f, CustomTransition.Ease.EASE_IN),
            CustomTransition.Chip(0f, 0.6f, CustomTransition.Channel.ALPHA, 1f, 0f, CustomTransition.Ease.EASE_IN)
        )
    )

    val all: List<CustomTransition> =
        listOf(nod, crossfade, drift, pop, lift, spin, curtain, tilt, flip)

    // The preset a spec still is, if it has not been edited away from one.
    fun matching(spec: CustomTransition): CustomTransition? = all.firstOrNull { it == spec }
}
