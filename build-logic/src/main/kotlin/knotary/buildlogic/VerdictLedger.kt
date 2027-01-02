package knotary.buildlogic

internal val INVALID_LEDGER_CHARACTERS: Set<Char> = setOf('"', '\\', '$', '\n', '\r')

/** Rewrites one entry in the ledger's required literal-map form. */
internal fun verdictLedger(
    source: String,
    rule: String,
    place: String,
    count: Int,
    why: String,
): String {
    require(value = place.none { it in INVALID_LEDGER_CHARACTERS }) { "Place cannot be written in the ledger: $place" }
    val objectStart = source.indexOf(string = "public object KnownEntries")
    require(value = objectStart >= 0) { "KnownEntries object not found" }
    val ruleMatch =
        Regex(pattern = """"${Regex.escape(literal = rule)}"\s+to\s+Known\s*\(""")
            .find(input = source, startIndex = objectStart)
    val entry = """"$place" to Known.Entry(count = $count, why = "$why")"""
    if (ruleMatch == null) {
        val byRule = source.indexOf(string = "byRule", startIndex = objectStart)
        require(value = byRule >= 0) { "KnownEntries.byRule not found" }
        val newRule = """"$rule" to Known(entries = mapOf($entry))"""
        return addMapEntry(source = source, start = byRule, entry = newRule)
    }
    val ruleEnd = closingParen(source = source, open = ruleMatch.range.last)
    val entryMatch =
        Regex(pattern = """"${Regex.escape(literal = place)}"\s+to\s+Known\.Entry\s*\(""")
            .find(input = source, startIndex = ruleMatch.range.last + 1)
    if (entryMatch != null && entryMatch.range.first < ruleEnd) {
        val end = closingParen(source = source, open = entryMatch.range.last)
        return source.replaceRange(startIndex = entryMatch.range.first, endIndex = end + 1, replacement = entry)
    }
    val start = source.indexOf(string = "entries", startIndex = ruleMatch.range.last)
    require(value = start in (ruleMatch.range.last + 1)..<ruleEnd) { "Known entries map not found for $rule" }
    return addMapEntry(source = source, start = start, entry = entry)
}

private fun addMapEntry(
    source: String,
    start: Int,
    entry: String,
): String {
    val map = Regex(pattern = """\b(emptyMap|mapOf)\s*\(""").find(input = source, startIndex = start)
    requireNotNull(value = map) { "Ledger map not found" }
    val end = closingParen(source = source, open = map.range.last)
    if (map.groupValues[1] == "emptyMap") {
        return source.replaceRange(startIndex = map.range.first, endIndex = end + 1, replacement = "mapOf($entry)")
    }
    val inside = source.substring(startIndex = map.range.last + 1, endIndex = end)
    val clean = inside.replaceFirst(regex = Regex(pattern = """^(\s*)pair\s*=\s*"""), replacement = "$1")
    val separator =
        if (clean.isBlank() || clean.trimEnd().endsWith(suffix = ",")) {
            ""
        } else {
            ","
        }
    return source.replaceRange(
        startIndex = map.range.last + 1,
        endIndex = end,
        replacement = "$clean$separator\n$entry,\n",
    )
}

private fun closingParen(
    source: String,
    open: Int,
): Int {
    var depth = 0
    var quoted = false
    var escaped = false
    for (index in open until source.length) {
        val char = source[index]
        if (quoted) {
            if (escaped) {
                escaped = false
            } else if (char == '\\') {
                escaped = true
            } else if (char == '"') {
                quoted = false
            }
        } else if (char == '"') {
            quoted = true
        } else if (char == '(') {
            depth++
        } else if (char == ')') {
            depth--
            if (depth == 0) {
                return index
            }
        }
    }
    error(message = "Unclosed ledger expression")
}
