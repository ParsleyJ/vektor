package knotary.buildlogic.rules

/**
 * One rule of the registry (`GV-02`): what must hold, why, what checks it and where, how to comply, and whether its
 * check is a judgment trigger (`trigger`): that test runs only in the repo lane (`@Tag(TRIGGER)`), whatever lane the
 * rule sits in, and a signed verdict may clear it (`GV-01`).
 */
data class Rule(
    val id: String,
    val title: String,
    val statement: List<String>,
    val why: String,
    val check: String,
    val lane: Lane,
    val fix: String,
    val trigger: Boolean = false,
)

/**
 * The earliest lane (`FV-06`) that runs any part of a rule's check today. `Module`: `./gradlew :<m>:gate`, the module's
 * Detekt with its ledger, ktlint, the compiler and its own tests, and what looks across modules: the graph check,
 * Konsist, the ignored-file check and the gate of `build-logic`. `Repo`: only `./gate.sh` (the diff against the base,
 * `SM-06` orphans, the trigger tests, TLC and Apalache), and a check left to review, which comes before merging.
 * `Full`: only `./gate.sh --full`. `Edit` checks nothing. [command] gives the lane's invocation, with `<m>` as a
 * module's Gradle path.
 */
enum class Lane(
    val command: String,
) {
    Edit(command = "./gradlew :<m>:fix"),
    Module(command = "./gradlew :<m>:gate"),
    Repo(command = "./gate.sh"),
    Full(command = "./gate.sh --full"),
}

data class Table(
    val columns: List<String>,
    val rows: List<List<String>>,
)

/** A part of a rule file: an optional heading, text (paragraphs and list items), a table, then its rules. */
data class Section(
    val heading: String? = null,
    val text: List<String> = emptyList(),
    val table: Table? = null,
    val rules: List<Rule> = emptyList(),
)

/** One generated file, `.claude/rules/<name>.md`; `paths` limits it to the files Claude Code edits there. */
data class RuleFile(
    val name: String,
    val title: String,
    val paths: List<String> = emptyList(),
    val sections: List<Section> = emptyList(),
)

/**
 * A project's own rules: a class in `build-logic/convention/src/shared/kotlin/` that
 * `build-logic/convention/src/shared/resources/META-INF/services/knotary.buildlogic.rules.ProjectRules` names.
 */
interface ProjectRules {
    val files: List<RuleFile>
}
