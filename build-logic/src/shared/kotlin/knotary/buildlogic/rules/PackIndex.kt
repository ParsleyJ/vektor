package knotary.buildlogic.rules

/** Renders the pack index from the rule registry: one row per pack, its rule files and every rule ID (`GV-02`). */
internal fun renderPackIndex(packs: Map<String, List<RuleFile>>): String =
    buildString {
        appendLine(value = RULES_HEADER)
        appendLine(value = "# Knotary packs")
        appendLine()
        appendLine(value = "| Pack | Rule files | Rule IDs |")
        appendLine(value = "| :--- | :--- | :--- |")
        for ((pack, files) in packs) {
            val links = files.joinToString { "[${it.title}]($pack/rules/${it.name}.md)" }
            val ids = files.flatMap(transform = ::ruleIds).distinct().joinToString(separator = ", ") { "`$it`" }
            appendLine(value = "| `$pack` | $links | $ids |")
        }
    }
