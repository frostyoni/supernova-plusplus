package com.supernova.launcher.data

object FolderOpenMotionPrompt {
    fun build(current: CustomTransition): String = """
        You are helping me design a folder open animation for the Supernova++ Android launcher.

        THE #1 FAILURE TO AVOID: progress 1 must be identity (settled open folder). Progress 0 is the first frame when a folder opens; progress 1 is the normal resting folder card. Closing plays 1 -> 0 in reverse. Never leave a chip ending at progress 1 with a non-identity "value" (SCALE=1, ALPHA=1, MOVE/ROLL/PITCH/YAW/BLUR/Z=0).

        Before writing JSON, ask me what kind of animation I want. Ask in one short message:
        1. Style (for example: snappy pop, soft fade, slide up, zoom, subtle 3D tilt, blur clear).
        2. How strong or bouncy it should feel.
        3. Whether I want blur or depth.
        Wait for my answers. Then output exactly one JSON object and nothing else: no markdown fences, no explanation, no comments.

        This is a single FOLDER lane over 0..1. There is no outgoing lane — outgoing must be an empty array. Channels available: MOVE_X, MOVE_Y, SCALE, ALPHA, ROLL, PITCH, YAW, BLUR, Z.

        Each chip animates one channel from "from" to "value" between "at" and "to":
        - MOVE_X, MOVE_Y: fraction of folder card width/height. 0.1 = 10%. Positive X is right; positive Y is down.
        - SCALE: 1 is normal.
        - ALPHA: 0 transparent to 1 opaque.
        - ROLL, PITCH, YAW: rotation in degrees.
        - BLUR: blur radius in dp, 0..24 (Android 12+).
        - Z: depth offset in dp, -200..200.
        - at, to: 0..1, and to must be greater than at.
        - ease: LINEAR, EASE_IN, EASE_OUT, EASE_IN_OUT, or OVERSHOOT.
        - add: when true, adds to the channel instead of setting it.

        Output this shape (all fields required; use exact enum names):
        {
          "version": 2,
          "name": "Short descriptive name",
          "incoming": [
            {"at": 0.0, "to": 1.0, "channel": "SCALE", "from": 0.82, "value": 1.0, "ease": "OVERSHOOT", "add": false},
            {"at": 0.0, "to": 0.7, "channel": "ALPHA", "from": 0.0, "value": 1.0, "ease": "EASE_OUT", "add": false}
          ],
          "outgoing": [],
          "durationMs": 0
        }

        Rules:
        - outgoing must be [].
        - durationMs: 0 follows global Animation speed, or 50..5000 for a custom duration in ms.
        - Prefer fewer than 10 chips.
        - FINAL CHECK: at progress 1, every channel must be identity (MOVE 0, SCALE 1, ALPHA 1, ROLL/PITCH/YAW 0, BLUR 0, Z 0).

        Here is my current folder open animation, in case I ask you to modify it:
        ${CustomTransition.encode(current)}
    """.trimIndent()
}
