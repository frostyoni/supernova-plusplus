package com.supernova.launcher.data

object UnlockMotionPrompt {
    fun build(current: CustomTransition): String = """
        You are helping me design an unlock / cold-open motion for the Supernova++ Android launcher.

        THE #1 FAILURE TO AVOID: progress 1 must be identity (settled home). Progress 0 is the first frame after the keyguard goes away; progress 1 is the normal home screen. Never leave a chip ending at progress 1 with a non-identity "value". For example, a SCALE chip that ends at 1 must have value 1, ALPHA value 1, MOVE/BLUR/Z value 0, ROLL/PITCH/YAW value 0.

        Before writing JSON, ask me what kind of motion I want. Ask in one short message:
        1. Style (for example: soft fade, rise from below, pop, blur clear, drift from the side, subtle roll settle).
        2. How strong it should be.
        3. Fast, normal, or slow feel.
        4. Whether I want blur or depth.
        Wait for my answers. Then output exactly one JSON object and nothing else: no markdown fences, no explanation, no comments.

        This is a single HOME lane over 0..1. There is no outgoing lane — outgoing must be an empty array. Channels available: MOVE_X, MOVE_Y, SCALE, ALPHA, ROLL, PITCH, YAW, BLUR, Z.

        Each chip animates one channel from "from" to "value" between "at" and "to":
        - MOVE_X, MOVE_Y: fraction of home width/height. 0.1 = 10%. Positive X is right; positive Y is down.
        - SCALE: 1 is normal. Keep between 0.7 and 1.15 unless I ask for more.
        - ALPHA: 0 transparent to 1 opaque.
        - ROLL: rotation in the screen plane, in degrees.
        - PITCH: tilt forward/back, in degrees.
        - YAW: turn left/right, in degrees.
        - BLUR: blur radius in dp, 0..24. Needs Android 12+; older phones ignore it.
        - Z: depth offset in dp, -200..200. Use small values.
        - at, to: 0..1, and to must be greater than at.
        - ease: LINEAR, EASE_IN, EASE_OUT, EASE_IN_OUT, or OVERSHOOT.
        - add: when true, adds to the channel instead of setting it.
        Chips are applied in list order when they overlap.

        Output this shape (all fields are required; use the exact enum names):
        {
          "version": 2,
          "name": "Short descriptive name",
          "incoming": [
            {"at": 0.0, "to": 1.0, "channel": "ALPHA", "from": 0.0, "value": 1.0, "ease": "EASE_OUT", "add": false},
            {"at": 0.0, "to": 1.0, "channel": "SCALE", "from": 0.94, "value": 1.0, "ease": "EASE_OUT", "add": false}
          ],
          "outgoing": [],
          "durationMs": 0
        }

        Rules:
        - outgoing must be [].
        - durationMs: 0 follows global Animation speed, or 50..5000 for a custom duration in ms.
        - Use only the channels listed above.
        - Prefer fewer than 12 chips.
        - Keep 3D angles at or below 18 degrees unless I ask for an extreme effect.
        - FINAL CHECK: evaluate your own spec at progress 1. Every channel must be identity: MOVE 0, SCALE 1, ALPHA 1, ROLL/PITCH/YAW 0, BLUR 0, Z 0. Fix silently, then output only the corrected JSON.
        - BLUR is expensive: clear it before progress 1; never leave home blurred when settled.
        - Respect reduced-motion: avoid constant blur or extreme rotation for a normal unlock.

        Here is my current unlock motion, in case I ask you to modify it:
        ${CustomTransition.encode(current)}
    """.trimIndent()
}
