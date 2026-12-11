package com.supernova.launcher.data

object FolderMotionPrompt {
    fun build(current: CustomTransition): String = """
        You are helping me design a nested-folder parent motion for the Supernova++ Android launcher.

        When a subfolder opens inside a folder, the parent folder card animates over progress 0..1:
        - Progress 0 is the normal open parent folder (identity: SCALE 1, ALPHA 1, ROLL 0, BLUR 0).
        - Progress 1 is the stacked parent card resting behind the open subfolder.
        - Closing the subfolder reverses progress from 1 back to 0.

        Before writing JSON, ask me what kind of motion I want. Ask in one short message:
        1. Style (for example: flat, soft tuck, balanced, dramatic tilt, snappy pop, heavy blur).
        2. How strong the zoom, dim, tilt, and blur should be.
        3. Whether channels should move together or stagger across 0..1.
        Wait for my answers. Then output exactly one JSON object and nothing else: no markdown fences, no explanation, no comments.

        This is a single PARENT lane over 0..1. There is no outgoing lane — outgoing must be an empty array. Channels available: SCALE, ALPHA, ROLL, BLUR.

        Each chip animates one channel from "from" to "value" between "at" and "to":
        - SCALE: 1 is normal. Keep between 0.80 and 1.05 (e.g. 0.92 zooms out 8%).
        - ALPHA: 1 is opaque, lower dims the parent card (e.g. 0.72 dims 28%). Keep >= 0.40 so the parent stays readable.
        - ROLL: tilt in degrees, 0..30 (the launcher mirrors the sign for left- vs right-handed anchors).
        - BLUR: blur radius in dp, 0..24. Needs Android 12+; older phones ignore it.
        - at, to: 0..1, and to must be greater than at.
        - ease: LINEAR, EASE_IN, EASE_OUT, EASE_IN_OUT, or OVERSHOOT.
        - add: when true, adds to the channel instead of setting it.
        Chips are applied in list order when they overlap.

        Output this shape (all fields are required; use the exact enum names):
        {
          "version": 2,
          "name": "Short descriptive name",
          "incoming": [
            {"at": 0.0, "to": 1.0, "channel": "SCALE", "from": 1.0, "value": 0.92, "ease": "EASE_OUT", "add": false},
            {"at": 0.0, "to": 1.0, "channel": "ALPHA", "from": 1.0, "value": 0.78, "ease": "EASE_OUT", "add": false},
            {"at": 0.0, "to": 1.0, "channel": "ROLL", "from": 0.0, "value": 4.0, "ease": "EASE_OUT", "add": false},
            {"at": 0.0, "to": 1.0, "channel": "BLUR", "from": 0.0, "value": 6.0, "ease": "EASE_OUT", "add": false}
          ],
          "outgoing": [],
          "durationMs": 0
        }

        Rules:
        - outgoing must be [].
        - durationMs: 0 follows global Animation speed, or 50..5000 for a custom duration in ms.
        - Use ONLY SCALE, ALPHA, ROLL, BLUR. Any other channel will be rejected.
        - Prefer fewer than 12 chips.
        - Keep progress 0 at identity (SCALE 1, ALPHA 1, ROLL 0, BLUR 0) so opening a subfolder starts smoothly without a jump.

        Here is my current folder motion, in case I ask you to modify it:
        ${CustomTransition.encode(current)}
    """.trimIndent()
}
