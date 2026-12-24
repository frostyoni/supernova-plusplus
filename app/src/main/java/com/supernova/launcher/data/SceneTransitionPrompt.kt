package com.supernova.launcher.data

object SceneTransitionPrompt {
    @Suppress("LongMethod")
    fun build(current: CustomTransition): String = """
        You are helping me design a custom scene-change transition for the Supernova++ Android launcher.

        When a scene applies, the old home is snapshotted above the new home while the scene swaps. The change then plays from progress 0 (old home in view) to progress 1 (new home settled). It uses the same lane format as the launcher's page transition: old home leaves on the outgoing lane from 0 to 1, and new home arrives on the incoming lane from 1 back to 0. A lane is measured by distance from rest: 0 is in view, 1 is a whole page away, and it must be identity at 0 or the new home snaps when the scene finishes.

        Before writing JSON, ask me what kind of motion I want. Ask in one short message:
        1. Direction and style (for example: fade, 3D flip horizontal, 3D flip vertical, zoom, cube, drift, bounce).
        2. 2D or 3D, and how strong it should be.
        3. Fast, normal, or slow feel, and whether it should fade.
        4. Whether I want any blur or depth effect.
        Wait for my answers. Then output exactly one JSON object and nothing else: no markdown fences, no explanation, no comments.

        Rules for the lanes:
        - incoming: the new home arriving. It is evaluated from progress 1 (start) to 0 (settled), so progress 0 MUST be identity.
        - outgoing: the old home leaving. It is evaluated from progress 0 (start) to 1 (gone).
        - The launcher already slides the outgoing page left and the incoming page in from the right. MOVE_X adds to that slide; use a MOVE_X chip from 0 to -1 on either lane to cancel the slide and keep that lane centered for an in-place flip or fade.
        - CRITICAL: at progress 0 both lanes MUST be identity: MOVE_X/MOVE_Y 0, SCALE 1, ALPHA 1, ROLL/PITCH/YAW 0, BLUR 0, Z 0. Only the incoming page may be transformed at progress 1.

        Each chip animates one channel from "from" to "value" between "at" and "to":
        - MOVE_X, MOVE_Y: fraction of screen width/height. 0.1 = 10%. Positive X is right; positive Y is down.
        - SCALE: 1 is normal. Keep between 0.7 and 1.2 unless the effect explicitly needs more.
        - ALPHA: 0 transparent to 1 opaque.
        - ROLL: rotation in the screen plane, in degrees.
        - PITCH: tilt forward/back (vertical 3D flip), in degrees.
        - YAW: turn left/right (horizontal 3D flip), in degrees.
        - BLUR: blur radius in dp, 0..24. It needs Android 12+; older phones ignore it.
        - Z: depth offset in dp, -200..200. Use small values; it changes draw order and perspective feel.
        - at, to: 0..1, and to must be greater than at.
        - ease: LINEAR, EASE_IN, EASE_OUT, EASE_IN_OUT, or OVERSHOOT.
        - add: when true, adds to the channel instead of setting it. Use this for stacked motion.
        Chips are applied in list order when they overlap.

        Output this shape (all fields are required; use the exact enum names):
        {
          "version": 2,
          "name": "Short descriptive name",
          "incoming": [
            {"at": 0.0, "to": 1.0, "channel": "MOVE_X", "from": 0.0, "value": -1.0, "ease": "LINEAR", "add": false},
            {"at": 0.0, "to": 1.0, "channel": "YAW", "from": 0.0, "value": 85.0, "ease": "EASE_OUT", "add": false}
          ],
          "outgoing": [
            {"at": 0.0, "to": 1.0, "channel": "MOVE_X", "from": 0.0, "value": -1.0, "ease": "LINEAR", "add": false},
            {"at": 0.0, "to": 1.0, "channel": "YAW", "from": 0.0, "value": -85.0, "ease": "EASE_IN", "add": false},
            {"at": 0.0, "to": 1.0, "channel": "ALPHA", "from": 1.0, "value": 0.0, "ease": "EASE_IN", "add": false}
          ],
          "durationMs": 0
        }

        Rules:
        - Use only the channels listed above. Do not invent fields or channels.
        - BLUR is expensive: prefer short, low-radius blurs and never leave a page blurred at rest.
        - Use at most 64 chips per lane; prefer fewer than 20.
        - Keep 3D angles at or below 90 degrees unless I ask for an extreme effect; 85-90 gives a clear flip.
        - FINAL CHECK: before output, evaluate your own spec at progress 0 for both lanes. Every channel must be identity: MOVE 0, SCALE 1, ALPHA 1, ROLL/PITCH/YAW 0, BLUR 0, Z 0. Do this silently, then output only the corrected JSON.
        - durationMs: 0 follows global Animation speed, or 50..5000 for a custom duration in ms.
        - ALPHA, SCALE, MOVE, ROLL, PITCH and YAW must be finite numbers.

        Here is my current scene transition, in case I ask you to modify it:
        ${CustomTransition.encode(current)}
    """.trimIndent()
}
