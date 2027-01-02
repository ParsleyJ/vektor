package knotary.architecture

import knotary.buildlogic.rules.judgmentCase
import knotary.buildlogic.rules.rulePath
import java.io.File
import java.util.Base64
import kotlin.test.assertTrue

public data class Offence(
    val path: String,
    val what: String,
)

/**
 * Exact-count exception ledger (FV-04).
 * Fails whenever an offence count goes up, goes down, or reaches zero so exemptions cannot rot.
 * Only while a reason starts with `planned: ` there may be fewer offences: their code is still to come (GV-01).
 */
public class Known(
    internal val entries: Map<String, Entry>,
) {
    public data class Entry(
        val count: Int,
        val why: String,
    ) {
        internal val isPlanned: Boolean = why.startsWith(prefix = "planned: ")

        init {
            require(value = count > 0 && why.isNotBlank()) {
                "Known entry requires count > 0 and a non-blank reason"
            }
        }
    }

    /** Fails on unknown or miscounted offences, ending the diagnostic with the registered rule's file when known. */
    public fun assertNone(
        rule: String,
        offences: List<Offence>,
        where: String,
    ) {
        require(value = RULE_ID.containsMatchIn(input = rule)) {
            "Rule message must start with a canonical rule ID (e.g. 'LP-01: ...'): $rule"
        }
        val byPath = offences.groupBy { it.path }
        val unknown =
            byPath
                .filterKeys { it !in entries }
                .values
                .flatten()
                .map { "${it.path}: ${it.what}" }
        val miscounted =
            entries.mapNotNull { (path, entry) ->
                miscount(path = path, entry = entry, found = byPath[path].orEmpty().size)
            }
        val problems = unknown + miscounted + unnamed(rule = rule, byPath = byPath) + judgeCases(rule = rule)
        val path =
            rulePath(id = rule.substringBefore(delimiter = ':'), loader = Thread.currentThread().contextClassLoader)
        assertTrue(
            actual = problems.isEmpty(),
            message =
                "$rule (see $where)\n" + problems.joinToString(separator = "\n") +
                    path?.let { "\n→ $it" }.orEmpty(),
        )
    }

    private fun judgeCases(rule: String): List<String> {
        val id = rule.substringBefore(delimiter = ':')
        return entries.mapNotNull { (place, entry) ->
            if ("approved by judge:" !in entry.why) {
                return@mapNotNull null
            }
            if (id !in TriggerRules.ids) {
                return@mapNotNull "$place: $id is not a judgment trigger; a judge cannot approve it"
            }
            val match = JUDGE.find(input = entry.why)
            val current =
                try {
                    judgmentCase(root = locateRepoRoot(), rule = id, place = place)
                } catch (failure: IllegalArgumentException) {
                    return@mapNotNull "$place: ${failure.message}; the case must be judged again"
                }
            if (match == null || match.groupValues[1] != current) {
                "$place: case changed or invalid; the case must be judged again"
            } else {
                null
            }
        }
    }

    /**
     * One signature, one finding (`GV-01`): for a rule with a judgment trigger, every name an offence quotes — the
     * function, slot, module or type it names — must appear in the reason of the entry that covers it, or the verdict
     * is refused, naming the uncovered finding.
     */
    private fun unnamed(
        rule: String,
        byPath: Map<String, List<Offence>>,
    ): List<String> {
        if (rule.substringBefore(delimiter = ':') !in TriggerRules.ids) {
            return emptyList()
        }
        return byPath.filterKeys { it in entries }.values.flatten().flatMap { offence ->
            QUOTED
                .findAll(input = offence.what)
                .map { match -> match.groupValues[1] }
                .filter { name -> name !in entries.getValue(key = offence.path).why }
                .map { name -> "${offence.path}: the verdict doesn't name '$name' (${offence.what})" }
                .toList()
        }
    }

    public companion object {
        public val NONE: Known = Known(entries = emptyMap())
        private val RULE_ID: Regex = Regex(pattern = """^[A-Z]{1,4}-\d{2}: """)
        private val QUOTED: Regex = Regex(pattern = """'([^']+)'""")
        private val JUDGE: Regex =
            Regex(
                pattern =
                    """^approved by judge:knotary-arch-decision-judge """ +
                        """\d{4}-\d{2}-\d{2} case:([0-9a-f]{12}): .+""",
            )
    }
}

/**
 * Every check of a rule on the real code goes through here, once per rule ID, so that a project can count its old
 * findings in [KnownEntries].
 */
internal fun assertNone(
    rule: String,
    offences: List<Offence>,
    where: String,
) {
    val selected = System.getProperty("knotary.verdict.RULE")?.takeIf { it.isNotBlank() }
    if (selected != null) {
        if (rule.substringBefore(delimiter = ':') == selected) {
            val place = requireNotNull(value = System.getProperty("knotary.verdict.PLACE"))
            val output = File(requireNotNull(value = System.getProperty("knotary.verdict.FINDINGS")))
            val text =
                offences.filter { it.path == place }.joinToString(separator = "\n") {
                    Base64.getEncoder().encodeToString(it.what.toByteArray(charset = Charsets.UTF_8))
                }
            output.writeText(text = text)
        }
        return
    }
    ledgerFor(rule = rule).assertNone(rule = rule, offences = offences, where = where)
}

/** The entries counted for the ID that [rule] starts with. */
internal fun ledgerFor(
    rule: String,
    known: Map<String, Known> = KnownEntries.byRule,
): Known = known[rule.substringBefore(delimiter = ':')] ?: Known.NONE

private fun miscount(
    path: String,
    entry: Known.Entry,
    found: Int,
): String? =
    when {
        entry.isPlanned && found < entry.count -> null
        entry.isPlanned && found == entry.count -> "$path: all $found are there — take 'planned: ' out of its reason"
        found == entry.count -> null
        found == 0 -> "$path: no offence left — remove its Known entry"
        else -> "$path: Known allows ${entry.count}, found $found (${entry.why})"
    }

/** Whether [source] holds [byRule] and [approvers] in the one form that `gate.sh` reads, and nothing else. */
internal fun isWrittenOut(
    source: String,
    byRule: Map<String, Known>,
    approvers: Set<String> = emptySet(),
): Boolean {
    val rules =
        byRule.map { (rule, known) ->
            val entries =
                known.entries.map { (path, entry) ->
                    """"$path" to Known.Entry(count = ${entry.count}, why = "${entry.why}")"""
                }
            """"$rule" to Known(entries = mapOf(${entries.joinToString()}))"""
        }
    val list = "mapOf(${rules.joinToString()})".replace(oldValue = "mapOf()", newValue = "emptyMap()")
    val names =
        approvers.sorted().joinToString(separator = ", element = ", prefix = "setOf(element = ", postfix = ")") {
            "\"$it\""
        }
    val approved =
        if (approvers.isEmpty()) {
            ""
        } else {
            "public val approvers: Set<String> = $names "
        }
    val expected = "public object KnownEntries { ${approved}public val byRule: Map<String, Known> = $list }"
    val head = Regex(pattern = """^package [\w.]+\s+(/\*\*[\s\S]*?\*/\s+)?""")
    return compact(code = source.replaceFirst(regex = head, replacement = "")) == compact(code = expected)
}

/** Without what the formatter may change, and without `pair =`, which `mapOf` has for a single entry. */
private fun compact(code: String): String =
    code
        .filterNot { it.isWhitespace() }
        .replace(oldValue = "pair=", newValue = "")
        .replace(oldValue = ",)", newValue = ")")
