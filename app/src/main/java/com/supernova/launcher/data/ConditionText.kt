@file:Suppress(
    "MaxLineLength", "MagicNumber", "ReturnCount", "CyclomaticComplexMethod",
    "TooManyFunctions", "LongMethod", "NestedBlockDepth", "ComplexCondition",
    "ThrowsCount", "LoopWithTooManyJumpStatements"
)

package com.supernova.launcher.data

// Canonical text form for grouped condition trees. The grammar is deliberately
// small and locale-independent so it can round-trip the same ConditionNode
// tree as the visual editor:
//
//   expr      = or
//   or        = and (OR and)*
//   and       = not (AND not)*
//   not       = NOT not | primary
//   primary   = "(" expr ")" | group | condition | ALWAYS | NEVER
//   condition = leaf-token [ "[" delay (","? delay)* "]" ]
//   delay     = (entry | exit) "=" duration (e.g. 5s, 500ms)
//
// Leaf tokens cover every ContextTrigger and its parameters; quoted strings
// hold device names, MAC addresses, calendar keywords and group names.
object ConditionText {

    data class ParseResult(val node: ConditionNode?, val error: String?)

    private data class Token(val kind: Kind, val text: String, val pos: Int) {
        enum class Kind { WORD, STRING, LPAREN, RPAREN, LBRACKET, RBRACKET, COMMA, EQUALS, GTE, END }
    }

    private class ParseError(message: String, val pos: Int) : Exception(message)

    private val DAY_NAMES = mapOf(
        "mon" to 1, "monday" to 1,
        "tue" to 2, "tues" to 2, "tuesday" to 2,
        "wed" to 3, "wednesday" to 3,
        "thu" to 4, "thur" to 4, "thurs" to 4, "thursday" to 4,
        "fri" to 5, "friday" to 5,
        "sat" to 6, "saturday" to 6,
        "sun" to 7, "sunday" to 7
    )
    private val DAY_SHORT = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")
    private val DELAY_PATTERN = Regex("^(\\d+(?:\\.\\d+)?)(ms|s)$", RegexOption.IGNORE_CASE)
    private val CLOCK_PATTERN = Regex("^(\\d{1,2}):(\\d{2})$")

    fun parse(
        text: String,
        groups: List<ConditionGroup>,
        allowEmpty: Boolean = false,
        reuseIdsFrom: ConditionNode? = null
    ): ParseResult = try {
        val tokens = lex(text)
        val parser = Parser(tokens, groups)
        if (parser.atEnd()) {
            if (allowEmpty) {
                val node = ConditionNode(kind = ConditionNodeKind.AND, id = ConditionTrees.newId())
                ParseResult(reuseIdsFrom?.let { copyIds(node, it) } ?: node, null)
            } else {
                ParseResult(null, "Add a condition expression")
            }
        } else {
            val node = parser.parseExpression()
            ParseResult(reuseIdsFrom?.let { copyIds(node, it) } ?: node, null)
        }
    } catch (error: ParseError) {
        ParseResult(null, "${error.message} (at character ${error.pos + 1})")
    }

    // Gives parsed nodes the IDs of existing nodes at matching pre-order
    // positions/kinds so a text round-trip (or a small text edit) does not
    // churn node IDs and reset pending hysteresis timers.
    private fun copyIds(parsed: ConditionNode, existing: ConditionNode): ConditionNode {
        val old = mutableListOf<ConditionNode>()
        fun collect(node: ConditionNode) {
            old += node
            node.children.forEach(::collect)
        }
        collect(existing)
        var cursor = 0
        val used = mutableSetOf<String>()
        fun rebuild(node: ConditionNode): ConditionNode {
            val oldNode = old.getOrNull(cursor++)
            val candidate = oldNode?.takeIf { it.kind == node.kind && it.id.isNotBlank() }?.id
            val id = when {
                candidate != null && used.add(candidate) -> candidate
                node.id.isNotBlank() && used.add(node.id) -> node.id
                else -> ConditionTrees.newId().also(used::add)
            }
            return node.copy(id = id, children = node.children.map(::rebuild))
        }
        return rebuild(parsed)
    }

    fun format(node: ConditionNode, groups: List<ConditionGroup>): String {
        val byId = groups.associateBy { it.id }
        val nameCounts = groups.groupingBy { it.name.trim().lowercase() }.eachCount()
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
        fun duration(ms: Long): String =
            if (ms % 1000L == 0L) "${ms / 1000L}s" else "${ms}ms"
        fun daysText(days: Set<Int>): String {
            val clean = days.filter { it in 1..7 }.toSet()
            if (clean.isEmpty() || clean.size == 7) return "any"
            if (clean == setOf(1, 2, 3, 4, 5)) return "weekdays"
            if (clean == setOf(6, 7)) return "weekend"
            val sorted = clean.sorted()
            val parts = mutableListOf<String>()
            var index = 0
            while (index < sorted.size) {
                var end = index
                while (end + 1 < sorted.size && sorted[end + 1] == sorted[end] + 1) end++
                parts += if (end > index) "${DAY_SHORT[sorted[index] - 1]}-${DAY_SHORT[sorted[end] - 1]}"
                else DAY_SHORT[sorted[index] - 1]
                index = end + 1
            }
            return parts.joinToString(",")
        }
        fun clock(minute: Int): String {
            val safe = minute.coerceIn(0, 23 * 60 + 59)
            val hour = (safe / 60).toString().padStart(2, '0')
            val minutePart = (safe % 60).toString().padStart(2, '0')
            return "$hour:$minutePart"
        }
        fun leafText(condition: ContextCondition): String {
            val base = when (condition.trigger) {
                ContextTrigger.WIRED_HEADPHONES -> "wired"
                ContextTrigger.BLUETOOTH_AUDIO -> "bluetooth"
                ContextTrigger.AUDIO_DEVICE -> buildString {
                    append("device")
                    val address = condition.deviceAddress?.takeIf { it.isNotBlank() }
                    val name = condition.deviceName?.takeIf { it.isNotBlank() }
                    if (address != null) append(" mac ").append(quote(address))
                    if (name != null) append(" name ").append(quote(name))
                    if (address == null && name == null) append(" \"\"")
                }
                ContextTrigger.MEDIA_PLAYING -> "media"
                ContextTrigger.CHARGING_CABLE -> "charging cable"
                ContextTrigger.CHARGING_WIRELESS -> "charging wireless"
                ContextTrigger.CHARGING_FAST -> "charging fast"
                ContextTrigger.CHARGING_SLOW -> "charging slow"
                ContextTrigger.CHARGING_ANY -> "charging any"
                ContextTrigger.CHARGING_FULL -> "charging full"
                ContextTrigger.NOT_CHARGING -> "uncharged"
                ContextTrigger.CALENDAR_KEYWORD -> "calendar ${quote(condition.keyword.orEmpty())}"
                ContextTrigger.TIME_WINDOW -> {
                    val range = if (condition.fromMinute == condition.toMinute) {
                        "all-day"
                    } else {
                        "${clock(condition.fromMinute)}-${clock(condition.toMinute)}"
                    }
                    "time ${daysText(condition.days)} $range"
                }
                ContextTrigger.HOURLY_USAGE -> "usage >= ${condition.minLaunches.coerceAtLeast(1)}"
            }
            val delays = buildList {
                condition.entryDelayMs?.let { add("entry=${duration(it)}") }
                condition.exitDelayMs?.let { add("exit=${duration(it)}") }
            }
            return if (delays.isEmpty()) base else "$base [${delays.joinToString(" ")}]"
        }
        fun precedence(kind: ConditionNodeKind): Int = when (kind) {
            ConditionNodeKind.OR -> 1
            ConditionNodeKind.AND -> 2
            ConditionNodeKind.NOT -> 3
            ConditionNodeKind.LEAF, ConditionNodeKind.GROUP -> 4
        }
        fun render(node: ConditionNode): String = when (node.kind) {
            ConditionNodeKind.LEAF -> node.condition?.let(::leafText) ?: "NEVER"
            ConditionNodeKind.AND, ConditionNodeKind.OR -> {
                if (node.children.isEmpty()) {
                    if (node.kind == ConditionNodeKind.AND) "ALWAYS" else "NEVER"
                } else {
                    val ownPrecedence = precedence(node.kind)
                    val joiner = if (node.kind == ConditionNodeKind.AND) " AND " else " OR "
                    node.children.joinToString(joiner) { child ->
                        val text = render(child)
                        if (precedence(child.kind) < ownPrecedence) "($text)" else text
                    }
                }
            }
            ConditionNodeKind.NOT -> {
                val child = node.children.firstOrNull()
                if (child == null) {
                    "NEVER"
                } else {
                    val text = render(child)
                    val needsParens = child.kind == ConditionNodeKind.AND ||
                        child.kind == ConditionNodeKind.OR ||
                        child.kind == ConditionNodeKind.NOT
                    if (needsParens) "NOT ($text)" else "NOT $text"
                }
            }
            ConditionNodeKind.GROUP -> {
                val group = byId[node.groupId]
                val name = group?.name?.trim().orEmpty()
                if (name.isNotEmpty() && nameCounts[name.lowercase()] == 1) "group ${quote(name)}"
                else "group id ${quote(node.groupId)}"
            }
        }
        return render(node)
    }

    // ---- Lexer -------------------------------------------------------------

    private fun lex(input: String): List<Token> {
        val tokens = mutableListOf<Token>()
        var index = 0
        while (index < input.length) {
            val start = index
            val ch = input[index]
            when {
                ch.isWhitespace() -> index++
                ch == '(' -> { tokens += Token(Token.Kind.LPAREN, "(", start); index++ }
                ch == ')' -> { tokens += Token(Token.Kind.RPAREN, ")", start); index++ }
                ch == '[' -> { tokens += Token(Token.Kind.LBRACKET, "[", start); index++ }
                ch == ']' -> { tokens += Token(Token.Kind.RBRACKET, "]", start); index++ }
                ch == ',' -> { tokens += Token(Token.Kind.COMMA, ",", start); index++ }
                ch == '=' -> { tokens += Token(Token.Kind.EQUALS, "=", start); index++ }
                ch == '>' -> {
                    if (index + 1 < input.length && input[index + 1] == '=') {
                        tokens += Token(Token.Kind.GTE, ">=", start)
                        index += 2
                    } else {
                        throw ParseError("Expected '>='", start)
                    }
                }
                ch == '"' || ch == '\'' -> {
                    val quote = ch
                    index++
                    val value = StringBuilder()
                    var closed = false
                    while (index < input.length) {
                        val c = input[index]
                        when {
                            c == '\\' && index + 1 < input.length -> {
                                index++
                                value.append(
                                    when (val escaped = input[index]) {
                                        'n' -> '\n'
                                        'r' -> '\r'
                                        't' -> '\t'
                                        else -> escaped
                                    }
                                )
                                index++
                            }
                            c == quote -> {
                                closed = true
                                index++
                                break
                            }
                            else -> {
                                value.append(c)
                                index++
                            }
                        }
                    }
                    if (!closed) throw ParseError("Unterminated quoted string", start)
                    tokens += Token(Token.Kind.STRING, value.toString(), start)
                }
                ch == '<' || ch == '!' || ch == ';' -> throw ParseError("Unexpected '$ch'", start)
                else -> {
                    val word = StringBuilder()
                    while (index < input.length) {
                        val c = input[index]
                        if (c.isWhitespace() || c in "()[],=<>\"'") break
                        word.append(c)
                        index++
                    }
                    if (word.isEmpty()) throw ParseError("Unexpected '$ch'", start)
                    tokens += Token(Token.Kind.WORD, word.toString(), start)
                }
            }
        }
        tokens += Token(Token.Kind.END, "", input.length)
        return tokens
    }

    // ---- Recursive descent parser -----------------------------------------

    private class Parser(private val tokens: List<Token>, private val groups: List<ConditionGroup>) {
        private var index = 0

        fun atEnd(): Boolean = peek().kind == Token.Kind.END
        private fun peek(): Token = tokens[index.coerceAtMost(tokens.lastIndex)]
        private fun next(): Token = tokens[index.coerceAtMost(tokens.lastIndex)].also {
            if (index < tokens.lastIndex) index++
        }
        private fun error(message: String, token: Token = peek()): Nothing =
            throw ParseError(message, token.pos)

        private fun accept(kind: Token.Kind): Boolean {
            if (peek().kind == kind) {
                next()
                return true
            }
            return false
        }

        private fun expect(kind: Token.Kind, description: String): Token {
            val token = peek()
            if (token.kind != kind) error("Expected $description", token)
            return next()
        }

        private fun isWord(token: Token, word: String): Boolean =
            token.kind == Token.Kind.WORD && token.text.equals(word, ignoreCase = true)

        private fun acceptWord(word: String): Boolean {
            if (isWord(peek(), word)) {
                next()
                return true
            }
            return false
        }

        private fun expectWord(context: String): Token {
            val token = peek()
            if (token.kind != Token.Kind.WORD) error("Expected $context", token)
            return next()
        }

        private fun expectValue(context: String): String {
            val token = peek()
            if (token.kind != Token.Kind.STRING && token.kind != Token.Kind.WORD) {
                error("Expected $context", token)
            }
            next()
            return token.text
        }

        fun parseExpression(): ConditionNode {
            val node = parseOr()
            if (!atEnd()) error("Unexpected '${peek().text}'")
            return node
        }

        private fun parseOr(): ConditionNode {
            val parts = mutableListOf(parseAnd())
            while (acceptWord("or")) parts += parseAnd()
            return if (parts.size == 1) parts.single()
            else ConditionNode(kind = ConditionNodeKind.OR, id = ConditionTrees.newId(), children = parts)
        }

        private fun parseAnd(): ConditionNode {
            val parts = mutableListOf(parseNot())
            while (acceptWord("and")) parts += parseNot()
            return if (parts.size == 1) parts.single()
            else ConditionNode(kind = ConditionNodeKind.AND, id = ConditionTrees.newId(), children = parts)
        }

        private fun parseNot(): ConditionNode {
            if (acceptWord("not")) {
                val child = parseNot()
                return ConditionTrees.not(child)
            }
            return parsePrimary()
        }

        private fun parsePrimary(): ConditionNode {
            val token = peek()
            return when (token.kind) {
                Token.Kind.LPAREN -> {
                    next()
                    val inner = parseOr()
                    expect(Token.Kind.RPAREN, "')'")
                    inner
                }
                Token.Kind.WORD -> parseWordPrimary()
                else -> error("Expected a condition, '(', NOT or a group", token)
            }
        }

        private fun parseWordPrimary(): ConditionNode {
            val word = next().text.lowercase()
            return when (word) {
                "always" -> ConditionNode(kind = ConditionNodeKind.AND, id = ConditionTrees.newId())
                "never" -> ConditionNode(kind = ConditionNodeKind.OR, id = ConditionTrees.newId())
                "group" -> parseGroup()
                else -> {
                    val condition = parseCondition(word)
                    ConditionTrees.leaf(parseDelays(condition))
                }
            }
        }

        private fun parseGroup(): ConditionNode {
            if (acceptWord("id")) {
                val id = expectValue("group id")
                if (id.isBlank()) error("Group id cannot be blank")
                return ConditionTrees.ref(id)
            }
            val name = expectValue("group name").trim()
            val matches = groups.filter { it.name.trim().equals(name, ignoreCase = true) }
            if (matches.isEmpty()) error("Unknown condition group \"$name\"")
            if (matches.size > 1) error("Group name \"$name\" is ambiguous; use group id \"<id>\"")
            return ConditionTrees.ref(matches.single().id)
        }

        private fun parseCondition(word: String): ContextCondition {
            return when (word) {
                "wired" -> ContextCondition(ContextTrigger.WIRED_HEADPHONES)
                "bluetooth", "bt" -> ContextCondition(ContextTrigger.BLUETOOTH_AUDIO)
                "device" -> parseDevice()
                "media" -> ContextCondition(ContextTrigger.MEDIA_PLAYING)
                "charging" -> parseCharging()
                "uncharged", "notcharging", "not_charging" ->
                    ContextCondition(ContextTrigger.NOT_CHARGING)
                "calendar" -> {
                    val keyword = expectValue("calendar keyword")
                    ContextCondition(ContextTrigger.CALENDAR_KEYWORD, keyword = keyword)
                }
                "time" -> parseTimeWindow()
                "usage", "launches" -> parseUsage()
                else -> error("Unknown condition '$word'", Token(Token.Kind.WORD, word, peek().pos))
            }
        }

        private fun parseDevice(): ContextCondition {
            var address: String? = null
            var name: String? = null
            var parsedAny = false
            while (true) {
                when {
                    acceptWord("mac") -> {
                        if (address != null) error("Device MAC given twice")
                        address = expectValue("MAC address").trim().ifEmpty { null }
                        parsedAny = true
                    }
                    acceptWord("name") -> {
                        if (name != null) error("Device name given twice")
                        name = expectValue("device name").trim().ifEmpty { null }
                        parsedAny = true
                    }
                    !parsedAny -> {
                        name = expectValue("device name").trim().ifEmpty { null }
                        parsedAny = true
                    }
                    else -> break
                }
            }
            if (!parsedAny) error("device needs a name or mac \"AA:BB:...\"")
            return ContextCondition(
                ContextTrigger.AUDIO_DEVICE,
                deviceAddress = address,
                deviceName = name
            )
        }

        private fun parseCharging(): ContextCondition {
            val kind = expectWord("charging type (cable, wireless, fast, slow, any, full, not)").text.lowercase()
            val trigger = when (kind) {
                "cable" -> ContextTrigger.CHARGING_CABLE
                "wireless" -> ContextTrigger.CHARGING_WIRELESS
                "fast" -> ContextTrigger.CHARGING_FAST
                "slow" -> ContextTrigger.CHARGING_SLOW
                "any" -> ContextTrigger.CHARGING_ANY
                "full" -> ContextTrigger.CHARGING_FULL
                "not", "off", "uncharged" -> ContextTrigger.NOT_CHARGING
                else -> error("Unknown charging type '$kind'")
            }
            return ContextCondition(trigger)
        }

        private fun parseUsage(): ContextCondition {
            expect(Token.Kind.GTE, "'>=' after usage")
            val raw = expectWord("launch count").text
            val count = raw.toIntOrNull() ?: error("Expected a whole number after '>='", Token(Token.Kind.WORD, raw, peek().pos))
            if (count !in 1..999) error("Usage threshold must be 1–999")
            return ContextCondition(ContextTrigger.HOURLY_USAGE, minLaunches = count)
        }

        private fun parseTimeWindow(): ContextCondition {
            val days = parseDays()
            val range = expectValue("time range (HH:MM-HH:MM or all-day)")
            val from: Int
            val to: Int
            if (range.equals("all-day", true) || range.equals("allday", true) || range.equals("any", true)) {
                from = 0
                to = 0
            } else {
                val pieces = range.split('-')
                if (pieces.size != 2) error("Time range must look like 09:00-17:00 or all-day")
                from = parseClock(pieces[0])
                to = parseClock(pieces[1])
            }
            return ContextCondition(
                ContextTrigger.TIME_WINDOW,
                days = days,
                fromMinute = from,
                toMinute = to
            )
        }

        private fun parseDays(): Set<Int> {
            if (acceptWord("any") || acceptWord("daily") || acceptWord("all")) return emptySet()
            if (acceptWord("weekdays") || acceptWord("weekday")) return setOf(1, 2, 3, 4, 5)
            if (acceptWord("weekend") || acceptWord("weekends")) return setOf(6, 7)
            val days = mutableSetOf<Int>()
            while (true) {
                val token = peek()
                if (token.kind != Token.Kind.WORD && token.kind != Token.Kind.STRING) {
                    error("Expected weekday list (any, weekdays, weekend, mon-fri, mon,wed)", token)
                }
                next()
                addDaySpec(token.text, days)
                if (!accept(Token.Kind.COMMA)) break
            }
            if (days.isEmpty()) error("Expected at least one weekday")
            return days
        }

        private fun addDaySpec(spec: String, out: MutableSet<Int>) {
            val pieces = spec.split('-')
            if (pieces.size == 1) {
                out += dayNumber(pieces[0])
            } else if (pieces.size == 2) {
                val start = dayNumber(pieces[0])
                val end = dayNumber(pieces[1])
                if (start > end) error("Weekday range '$spec' must ascend")
                for (day in start..end) out += day
            } else {
                error("Bad weekday '$spec'")
            }
        }

        private fun dayNumber(raw: String): Int =
            DAY_NAMES[raw.trim().lowercase()]
                ?: raw.toIntOrNull()?.takeIf { it in 1..7 }
                ?: error("Unknown weekday '$raw'")

        private fun parseClock(raw: String): Int {
            val match = CLOCK_PATTERN.matchEntire(raw.trim())
                ?: error("Bad time '$raw' (use HH:MM)")
            val hour = match.groupValues[1].toInt()
            val minute = match.groupValues[2].toInt()
            if (hour !in 0..23 || minute !in 0..59) error("Time '$raw' is out of range")
            return hour * 60 + minute
        }

        private fun parseDelays(condition: ContextCondition): ContextCondition {
            if (!accept(Token.Kind.LBRACKET)) return condition
            var entry: Long? = null
            var exit: Long? = null
            while (true) {
                if (accept(Token.Kind.RBRACKET)) break
                if (accept(Token.Kind.COMMA)) continue
                val key = expectWord("delay name (entry or exit)").text.lowercase()
                if (key != "entry" && key != "exit") error("Unknown delay '$key'")
                expect(Token.Kind.EQUALS, "'='")
                val duration = parseDuration(expectWord("delay duration, e.g. 5s or 500ms").text)
                if (key == "entry") {
                    if (entry != null) error("entry delay given twice")
                    entry = duration
                } else {
                    if (exit != null) error("exit delay given twice")
                    exit = duration
                }
            }
            return condition.copy(entryDelayMs = entry, exitDelayMs = exit)
        }

        private fun parseDuration(raw: String): Long {
            val match = DELAY_PATTERN.matchEntire(raw) ?: error("Bad duration '$raw' (use 5s or 500ms)")
            val value = match.groupValues[1].toDoubleOrNull() ?: error("Bad duration '$raw'")
            val unit = match.groupValues[2].lowercase()
            val ms = if (unit == "s") value * 1000.0 else value
            if (ms.isNaN() || ms.isInfinite() || ms < 0 || ms > 86_400_000.0) error("Duration '$raw' is out of range")
            return ms.toLong()
        }
    }
}
