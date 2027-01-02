package knotary.buildlogic.rules

import java.io.File

/**
 * Writes `.claude/rules/<name>.md`, and `packs/<pack>/rules/<name>.md` where there is `packs/`, from the
 * registry (`GV-02`), plus `generated/rules-card.md`: `./gradlew writeRules`. It deletes nothing, and names rule files
 * the registry doesn't write.
 */
fun main(args: Array<String>) {
    val root = File(args.single())
    val expected =
        expectedRuleFiles(
            knotary = knotaryRules,
            project = projectRules(loader = Thread.currentThread().contextClassLoader),
            hasPacks = File(root, "packs").isDirectory,
            limits = File(root, DETEKT_RULES_PATH).readLines(),
        )
    for (entry in expected) {
        val file = File(root, entry.key)
        file.parentFile.mkdirs()
        file.writeText(text = entry.value)
    }
    if (File(root, "packs").isDirectory) {
        File(root, "packs/README.md").writeText(text = renderPackIndex(packs = knotaryRules))
    }
    val extra = staleRuleFiles(root = root, expected = expected)
    if (extra.isNotEmpty()) {
        println(message = "GV-02: not written by the registry; move them into it or delete them: $extra")
    }
}
