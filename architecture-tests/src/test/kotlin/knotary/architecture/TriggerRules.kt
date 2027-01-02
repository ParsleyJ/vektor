package knotary.architecture

import java.io.File

/**
 * The IDs of the rules whose check is a judgment trigger, read from the committed rule files exactly as `gate.sh`
 * reads them (`GV-02`): a check heading that ends in `lane, trigger)`, under the heading that names the rule's ID.
 */
internal object TriggerRules {
    private val HEADING: Regex = Regex(pattern = """^#+ """)
    private val ID: Regex = Regex(pattern = """^[A-Z]+-[0-9][0-9]$""")
    private const val CHECK: String = "**Check ("
    private const val MARKER: String = " lane, trigger):**"

    val ids: Set<String> by lazy {
        buildSet {
            for (file in File(locateRepoRoot(), ".claude/rules").listFiles().orEmpty()) {
                if (!file.name.endsWith(suffix = ".md")) {
                    continue
                }
                var id = ""
                for (line in file.readLines()) {
                    if (HEADING.containsMatchIn(input = line)) {
                        val word = line.split(regex = Regex(pattern = "\\s+")).getOrNull(index = 1).orEmpty()
                        id =
                            if (ID.matches(input = word)) {
                                word
                            } else {
                                ""
                            }
                    }
                    if (line.startsWith(prefix = CHECK) && MARKER in line && id.isNotEmpty()) {
                        add(element = id)
                    }
                }
            }
        }
    }
}
