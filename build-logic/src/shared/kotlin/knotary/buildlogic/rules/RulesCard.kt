package knotary.buildlogic.rules

private const val CARD_MAX_LINES: Int = 60
private const val LABEL_FIELDS: Int = 3

/** Whether [card] fits the rules card's line budget. */
internal fun cardWithinLineLimit(card: String): Boolean = card.trimEnd('\n').lines().size <= CARD_MAX_LINES

/** Limits of active K-18 rules, as produced by detektRules. */
internal fun cardLimits(lines: List<String>): List<String> =
    lines
        .map { it.split(" ") }
        .filter { it.size > LABEL_FIELDS && "K-18" in it[2].split(",") }
        .map { (listOf(element = it[1]) + it.drop(n = LABEL_FIELDS)).joinToString(separator = " ") }

/** Edgepxl findings: MagicNumber 93, Named Arguments 75, BracesOnIfStatements 60. */
private val frequentOrder: List<String> = listOf("K-07", "K-03", "K-10")

/** A compact index of checked rules, generated from the same registry as the full rule files. */
internal fun renderCard(
    files: List<RuleFile>,
    limits: List<String>,
): String {
    val checked = files.flatMap { it.sections }.flatMap { it.rules }.filter { it.check != "Review" }
    val ordered =
        checked.sortedBy {
            frequentOrder.indexOf(element = it.id).let { index ->
                if (index < 0) {
                    frequentOrder.size
                } else {
                    index
                }
            }
        }
    val selected = mutableListOf<Rule>()
    val limitLines = cardLimits(lines = limits)
    for (rule in ordered.filter { it.fix.isNotBlank() }) {
        val ids = (selected + rule).map { it.id }.toSet()
        val remainingFiles =
            files.count { file ->
                file.sections.flatMap { it.rules }.any { it.check != "Review" && it.id !in ids }
            }
        val limitsCount =
            if (limitLines.isEmpty()) {
                0
            } else {
                1
            }
        if (1 + Lane.entries.size + limitsCount + selected.size + 1 + remainingFiles + 1 <= CARD_MAX_LINES) {
            selected.add(element = rule)
        }
    }
    val selectedIds = selected.map { it.id }.toSet()
    return buildString {
        appendLine(value = RULES_HEADER)
        for (lane in Lane.entries) {
            appendLine(value = "${lane.name.lowercase()}: `${lane.command}`")
        }
        if (limitLines.isNotEmpty()) {
            appendLine(value = "Size and complexity: ${limitLines.joinToString(separator = "; ")}")
        }
        for (rule in selected) {
            appendLine(value = "${rule.id} ${rule.title} — ${rule.fix}")
        }
        for (file in files) {
            val rules = file.sections.flatMap { it.rules }.filter { it.check != "Review" && it.id !in selectedIds }
            if (rules.isNotEmpty()) {
                appendLine(
                    value = "${file.name}.md: ${rules.joinToString(separator = "; ") { "${it.id} ${it.title}" }}",
                )
            }
        }
        appendLine(value = "Full rules: .claude/rules/")
    }
}
