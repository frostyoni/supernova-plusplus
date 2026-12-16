@file:Suppress("LongMethod")

package com.supernova.launcher.data

// Copyable prompt for an external chat model, mirroring the motion builders'
// prompt cards. Nothing is sent from the app: the user copies this text, gets
// an expression back and pastes it into the condition text editor, where the
// parser validates it before Save is possible.
object ConditionPrompt {
    fun build(
        current: ConditionNode,
        groups: List<ConditionGroup>,
        allowEmpty: Boolean
    ): String {
        fun quote(value: String): String = buildString {
            append('"')
            value.forEach { ch ->
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
            append('"')
        }
        val nameCounts = groups.groupingBy { it.name.trim().lowercase() }.eachCount()
        val groupRefs = groups.map { group ->
            val name = group.name.trim()
            when {
                name.isEmpty() -> "group id ${quote(group.id)}"
                nameCounts[name.lowercase()] == 1 -> "group ${quote(name)}"
                else -> "group id ${quote(group.id)}"
            }
        }.distinct()
        val groupLine = if (groupRefs.isEmpty()) "none" else groupRefs.joinToString(", ")
        val emptyLine = if (allowEmpty) {
            "The expression may be empty (or ALWAYS) when no conditions are wanted."
        } else {
            "At least one real condition is required; never output an empty expression or ALWAYS."
        }
        val currentText = ConditionText.format(current, groups)
        return """
            You are helping me write a condition expression for the Supernova++ Android launcher's scenes and contexts.

            Before writing an expression, ask me what situation should make the rule active, in one short message:
            1. What signals should be involved (Bluetooth/wired audio, media playing, charging state, calendar keyword, time window, launcher usage)?
            2. Should they be combined with AND or OR, and does anything need to be excluded with NOT?
            3. Any device names/MACs, calendar keywords, days/times or launch counts?
            Wait for my answers. Then output exactly one condition expression and nothing else: no markdown fences, no explanation, no comments, no wrapping quotes around the whole expression.

            Grammar:
            - AND, OR, NOT (case-insensitive). NOT binds tightest, then AND, then OR. Use parentheses to group.
            - ALWAYS matches everything (no conditions). NEVER matches nothing.
            - Leaf conditions (use one exact token per condition):
              wired
              bluetooth
              device "Car"
              device mac "AA:BB:CC:DD:EE:FF"
              device mac "AA:BB:CC:DD:EE:FF" name "Car"
              media
              charging cable
              charging wireless
              charging fast
              charging slow
              charging any
              charging full
              charging not
              uncharged
              calendar "keyword"
              time <days> <range>
                days: any | weekdays | weekend | comma list (mon,wed,fri) | ascending range (mon-fri)
                range: all-day | HH:MM-HH:MM in 24-hour time
                examples: time any all-day, time weekdays 09:00-17:00, time weekend all-day
              usage >= N
                (at least N apps opened from this launcher this clock hour; N is 1..999; never Android Usage Access)
            - Saved reusable group: only from the exact references listed below; never invent a group or use group id unless listed.
            - Optional per-leaf delay: append [entry=2s exit=5s] (seconds or ms; omit when no delay is needed).
            - Quoted strings use double quotes; escape embedded quotes or backslashes with a backslash.

            Available saved groups (exact references): $groupLine
            $emptyLine

            Examples:
            - charging any AND NOT charging wireless
            - (device "Car" OR device "Android Auto") AND NOT charging wireless
            - time weekdays 09:00-17:00 AND calendar "Standup"
            - (wired OR bluetooth) AND media
            - charging any [entry=2s exit=5s]

            Rules:
            - Use ONLY the grammar and tokens above. Do not invent conditions, fields, comments, aliases or unknown groups.
            - Prefer the simplest expression that matches my description; do not add extra conditions to be safe.
            - If my request cannot be expressed, output exactly "UNSUPPORTED: <short reason>" and nothing else.
            - Output one line only. No markdown. No trailing explanation.
            - Before answering, mentally parse your expression and check every quote, parenthesis and token.

            Here is my current condition expression, in case I ask you to modify it:
            $currentText
        """.trimIndent()
    }
}
