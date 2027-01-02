package knotary.buildlogic

import knotary.buildlogic.detekt.DetektRuleIds
import knotary.buildlogic.rules.rulePath
import org.w3c.dom.Element
import java.io.File
import java.io.Serializable
import javax.xml.parsers.DocumentBuilderFactory

data class DetektFinding(
    val file: String,
    val line: Int,
    val column: Int,
    val rule: String,
    val message: String,
) : Serializable {
    override fun toString(): String = "$file:$line:$column $rule: $message"

    private companion object {
        private const val serialVersionUID: Long = 1L
    }
}

/**
 * The counted list for old code (`FV-04`): how many findings of a rule a module still has. A count that isn't exactly
 * right fails, up or down, so the list can only shrink. One line each: module, rule, count, reason. Only while a reason
 * starts with `planned: ` there may be fewer findings: their code, or their module, is still to come (`GV-01`).
 */
object DetektLedger {
    const val PATH: String = "config/detekt/known.txt"
    const val CONFIG: String = "config/detekt/detekt.yml"

    /** Findings of one rule in the message, so that every rule stays in view. The report has them all. */
    private const val SHOWN: Int = 5
    private val LINE: Regex = Regex(pattern = """(\S+)\s+(\S+)\s+([1-9]\d*)\s+(planned: )?\S.*""")

    private data class Entry(
        val module: String,
        val rule: String,
        val count: Int,
        val isPlanned: Boolean,
    )

    /** The modules on the list that are there, in whichever build of the repository. */
    fun modulesIn(repository: File): Set<String> {
        val list = File(repository, PATH)
        return listOf(element = list)
            .filter { it.exists() }
            .flatMap { it.readLines() }
            .mapNotNull { entry(line = it.trim())?.module }
            .filter { File(repository, it.replace(oldChar = ':', newChar = '/') + "/build.gradle.kts").exists() }
            .toSet()
    }

    fun problems(
        module: String,
        findings: List<DetektFinding>,
        known: List<String>,
        modules: Set<String>,
        rules: List<String> = emptyList(),
    ): List<String> {
        val lines = known.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith(prefix = "#") }
        val entries = lines.mapNotNull(transform = ::entry)
        val malformed =
            lines
                .filter { entry(line = it) == null }
                .map { "$PATH: not `module rule count reason`, count above 0: $it" }
        val twice =
            entries
                .groupingBy { "${it.module} ${it.rule}" }
                .eachCount()
                .filterValues { it > 1 }
                .map { "$PATH: ${it.key} is there twice" }
        val gone =
            entries
                .filter {
                    it.module !in modules && !it.isPlanned
                }.map { "$PATH: there is no module ${it.module}" }
        val allowed = entries.filter { it.module == module }.associateBy { it.rule }
        val found = findings.groupBy { it.rule }
        val ids =
            rules
                .filterNot { it.startsWith(prefix = "//") }
                .map { it.split(" ") }
                .filter { it.size > 2 }
                .associate { it[1] to it[2].substringBefore(delimiter = ',') }
        val wrong =
            (allowed.keys + found.keys).sorted().flatMap { rule ->
                difference(
                    module = module,
                    rule = rule,
                    entry = allowed[rule],
                    found = found[rule].orEmpty(),
                    id = ids[rule] ?: DetektRuleIds.rules[rule],
                )
            }
        return malformed + twice + gone + wrong
    }

    private fun entry(line: String): Entry? =
        LINE.matchEntire(input = line)?.destructured?.let { (module, rule, count, planned) ->
            Entry(module = module, rule = rule, count = count.toInt(), isPlanned = planned.isNotEmpty())
        }

    private fun difference(
        module: String,
        rule: String,
        entry: Entry?,
        found: List<DetektFinding>,
        id: String?,
    ): List<String> {
        val allowed = entry?.count ?: 0
        val isPlanned = entry?.isPlanned ?: false
        val messages =
            when {
                isPlanned && found.size < allowed -> emptyList()

                isPlanned && found.size == allowed -> {
                    listOf(
                        element = "$module $rule: all $allowed are there, take 'planned: ' out of its reason in $PATH",
                    )
                }

                found.size == allowed -> emptyList()

                found.isEmpty() -> listOf(element = "$module $rule: no finding left, take its line out of $PATH")

                found.size < allowed -> {
                    listOf(element = "$module $rule: only ${found.size} left, write that instead of $allowed in $PATH")
                }

                else -> {
                    listOf(element = "$module $rule: found ${found.size}, $PATH allows $allowed") +
                        found.take(n = SHOWN).map { it.toString() } +
                        listOf(element = found.size - SHOWN).filter { it > 0 }.map { "  $it more" }
                }
            }
        val path = id?.let { rulePath(id = it, loader = Thread.currentThread().contextClassLoader) } ?: return messages
        return messages.mapIndexed { index, message ->
            if (index == 0) {
                "$id: $message → $path"
            } else {
                message
            }
        }
    }

    /**
     * [findings] with the rule ID and limits of their rule from [rules], the lines that `detektRules` writes,
     * at the end of their message (K-18).
     */
    fun labelled(
        findings: List<DetektFinding>,
        rules: List<String>,
    ): List<DetektFinding> {
        val labels =
            rules
                .filterNot { it.startsWith(prefix = "//") }
                .map { it.split(" ") }
                .associate { it[1] to it.drop(n = 2) }
        return findings.map { finding ->
            val listed = labels[finding.rule] ?: listOf(element = "no rule ID")
            val id =
                DetektRuleIds.NAMED_ID
                    .find(input = finding.message)
                    ?.groupValues
                    ?.get(index = 1) ?: listed.first()
            val label = (listOf(element = id) + listed.drop(n = 1)).joinToString(separator = " ")
            val path =
                rulePath(id = id.substringBefore(delimiter = ','), loader = Thread.currentThread().contextClassLoader)
            finding.copy(message = "${finding.message} [$label]" + path?.let { " → $it" }.orEmpty())
        }
    }

    /** The findings in Detekt's checkstyle reports, each once, without those in generated code. */
    fun findingsIn(reports: Iterable<File>): List<DetektFinding> =
        reports
            .flatMap { report ->
                val root =
                    DocumentBuilderFactory
                        .newInstance()
                        .newDocumentBuilder()
                        .parse(report)
                        .documentElement
                root.elements(tag = "file").flatMap { file ->
                    file.elements(tag = "error").map { finding(file = file.getAttribute("name"), error = it) }
                }
            }.distinct()
            .filterNot { it.file.startsWith(prefix = "build/") }
            .sortedWith(comparator = compareBy({ it.file }, { it.line }, { it.column }, { it.rule }))

    private fun finding(
        file: String,
        error: Element,
    ): DetektFinding =
        DetektFinding(
            file = file,
            line = error.getAttribute("line").toInt(),
            column = error.getAttribute("column").toInt(),
            rule = error.getAttribute("source").substringAfterLast(delimiter = '.'),
            message = error.getAttribute("message"),
        )

    private fun Element.elements(tag: String): List<Element> =
        getElementsByTagName(tag)
            .let { nodes -> List(size = nodes.length) { nodes.item(it) } }
            .filterIsInstance<Element>()
}
