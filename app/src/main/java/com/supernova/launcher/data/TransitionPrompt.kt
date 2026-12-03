package com.supernova.launcher.data

object TransitionPrompt {
    fun build(current: CustomTransition): String = """
        You are helping me design a custom page transition for the Supernova++ Android launcher.

        THE #1 FAILURE TO AVOID: a lane that is not identity at progress 0 makes the page snap flat when the swipe finishes. Progress 0 is the page in view, not the start of the animation. Never start a chip at 0 with a non-identity "from" value. For example, a YAW chip must start at 0 degrees, a SCALE chip at 1, an ALPHA chip at 1, and MOVE/BLUR/Z at 0. The incoming page may be rotated, scaled or moved at progress 1; it must be normal at 0.

        Before writing JSON, ask me what kind of motion I want. Ask in one short message:
        1. Direction and style (for example: lift, depth, flip, drift, curtain, exaggerated bounce).
        2. 2D or 3D, and how strong it should be.
        3. Fast, normal, or slow feel, and whether it should fade.
        4. Whether I want any blur or depth effect.
        Wait for my answers. Then output exactly one JSON object and nothing else: no markdown fences, no explanation, no comments.

        The transition is a timeline measured by distance from rest, from 0 (the page is in view) to 1 (a whole page away). It has two lanes:
        - incoming: the page arriving from the right on a forward swipe.
        - outgoing: the page leaving to the left.
        A backward swipe uses the lanes with the opposite sign.
        The pager already slides pages horizontally. These lanes are extra motion on top. CRITICAL: at progress 0 both lanes MUST be identity: MOVE_X/MOVE_Y 0, SCALE 1, ALPHA 1, ROLL/PITCH/YAW 0, BLUR 0, Z 0. If they are not, the page will visibly snap flat when the swipe finishes. Do not animate MOVE_X with a whole-page offset unless you deliberately want to fight the pager.

        Each chip animates one channel from "from" to "value" between "at" and "to":
        - MOVE_X, MOVE_Y: fraction of page width/height. 0.1 = 10%. Positive X is right; positive Y is down.
        - SCALE: 1 is normal. Keep between 0.7 and 1.2 unless the effect explicitly needs more.
        - ALPHA: 0 transparent to 1 opaque.
        - ROLL: rotation in the screen plane, in degrees.
        - PITCH: tilt forward/back, in degrees.
        - YAW: turn left/right, in degrees.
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
            {"at": 0.2, "to": 0.5, "channel": "ROLL", "from": 0.0, "value": 8.0, "ease": "EASE_OUT", "add": false},
            {"at": 0.5, "to": 0.8, "channel": "ROLL", "from": 8.0, "value": 0.0, "ease": "EASE_IN_OUT", "add": false}
          ],
          "outgoing": [
            {"at": 0.0, "to": 1.0, "channel": "ALPHA", "from": 1.0, "value": 0.0, "ease": "EASE_IN", "add": false}
          ]
        }

        Rules:
        - Use only the channels listed above. Do not invent fields or channels.
        - BLUR is expensive: prefer short, low-radius blurs and never leave a page blurred at rest.
        - Use at most 64 chips per lane; prefer fewer than 20.
        - Keep 3D angles at or below 25 degrees unless I ask for an extreme effect.
        - FINAL CHECK: before output, evaluate your own spec at progress 0 for both lanes. Every channel must be identity: MOVE 0, SCALE 1, ALPHA 1, ROLL/PITCH/YAW 0, BLUR 0, Z 0. If any chip has at=0 with a non-identity from, move its at later or change from. Do this silently, then output only the corrected JSON.
        - The outgoing page may be gone at progress 1; the incoming page may be transformed far away at 1. That is fine. Non-identity at progress 0 is not.
        - Respect reduced-motion and low-end devices: avoid constant blur, large scale, or extreme rotation for a normal swipe.
        - ALPHA, SCALE, MOVE, ROLL, PITCH and YAW must be finite numbers.
        - If I ask for blur, keep it brief and low-radius; it is ignored before Android 12.

        Here is my current transition, in case I ask you to modify it:
        ${CustomTransition.encode(current)}
    """.trimIndent()
}
