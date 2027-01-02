package knotary.architecture

import knotary.buildlogic.rules.Cookbook
import java.io.File
import kotlin.test.assertTrue

/**
 * Every skill file: `skills/<name>/SKILL.md` and `.claude/skills/<name>/SKILL.md`, except installed skills under
 * `.claude/skills/<name>` that `skills-lock.json` names, which are not the project's own. `skills-lock.json` never
 * excludes `skills/<name>`.
 */
internal fun skillFiles(root: File): List<File> {
    val installed = installedSkills(root = root)
    val own = File(root, "skills").listFiles().orEmpty().map { File(it, "SKILL.md") }
    val claude =
        File(root, ".claude/skills")
            .listFiles()
            .orEmpty()
            .filterNot { it.name in installed }
            .map { File(it, "SKILL.md") }
    return (own + claude).filter { it.isFile }
}

/** `FV-04`: Knotary's repository must still find its own skill files; an adopter may have only installed ones. */
internal fun assertSkillScope(
    root: File,
    skills: List<File>,
) {
    if (isKnotaryRepository(root = root)) {
        assertTrue(
            actual = skills.isNotEmpty(),
            message = "FV-04: Expected non-empty skill files in Knotary's repository",
        )
    }
}

/**
 * The installed skill names in `skills-lock.json`: the direct keys of its `skills` object. An adopter installs
 * Knotary's skills with `npx skills add`, and `skills-lock.json` names them.
 */
internal fun installedSkills(root: File): Set<String> {
    val file = File(root, "skills-lock.json")
    if (!file.isFile) {
        return emptySet()
    }
    val text = file.readText()
    val skills = SKILLS_OBJECT.find(input = text) ?: return emptySet()
    return keysOfObject(text = text, start = skills.range.last + 1)
}

private val SKILLS_OBJECT: Regex = Regex(pattern = "\"skills\"\\s*:\\s*\\{")

private fun keysOfObject(
    text: String,
    start: Int,
): Set<String> {
    val keys = mutableSetOf<String>()
    var depth = 1
    var index = start
    while (index < text.length && depth > 0) {
        when (text[index]) {
            '"' -> {
                val end = stringEnd(text = text, start = index)
                val next = nextNonWhitespace(text = text, from = end + 1)
                if (depth == 1 && next != null && text[next] == ':') {
                    keys += text.substring(startIndex = index + 1, endIndex = end)
                }
                index = end + 1
            }

            '{' -> {
                depth += 1
                index += 1
            }

            '}' -> {
                depth -= 1
                index += 1
            }

            else -> index += 1
        }
    }
    return keys
}

private fun stringEnd(
    text: String,
    start: Int,
): Int {
    var index = start + 1
    while (index < text.length) {
        when (text[index]) {
            '\\' -> index += 2
            '"' -> return index
            else -> index += 1
        }
    }
    return text.lastIndex
}

private fun nextNonWhitespace(
    text: String,
    from: Int,
): Int? {
    var index = from
    while (index < text.length) {
        if (!text[index].isWhitespace()) {
            return index
        }
        index += 1
    }
    return null
}

/** Unknown backticked rule IDs in a skill, compared with the rule registry. */
internal fun unknownSkillRules(
    text: String,
    known: Set<String>,
): List<String> =
    Regex(pattern = "`([A-Z]{1,4}-\\d{2})`")
        .findAll(input = text)
        .map { it.groupValues[1] }
        .filterNot { it in known }
        .distinct()
        .toList()

/**
 * Unknown scoped names, checked against task registrations in plugin sources and the projects of the build: a
 * backticked scoped name `:a:b` is valid when the whole path is a project, or when its last segment is a registered
 * task of a known project (with `:x` and `<m>` as placeholders); every task name after `./gradlew`, in backticks
 * or in a code block, is checked too.
 */
internal fun unknownSkillTasks(
    text: String,
    sources: List<String>,
    projects: Set<String> = emptySet(),
): List<String> {
    val registration = Regex(pattern = """tasks\.register(?:<[^>]+>)?\(\s*(?:name\s*=\s*)?"([\w-]+)"""")
    val constant = Regex(pattern = """const val\s+(\w+)(?:\s*:\s*[\w<>?.]+)?\s*=\s*"([\w-]+)"""")
    val registeredConstant = Regex(pattern = """tasks\.register(?:<[^>]+>)?\(\s*name\s*=\s*(\w+)""")
    val known =
        sources
            .flatMap { source ->
                val constants = constant.findAll(input = source).associate { it.groupValues[1] to it.groupValues[2] }
                val literals = registration.findAll(input = source).map { it.groupValues[1] }.toList()
                literals +
                    registeredConstant.findAll(input = source).mapNotNull { constants[it.groupValues[1]] }.toList()
            }.toSet()
    return (backtickedScopedNames(text = text) + gradlewTaskNames(text = text))
        .filterNot { name -> isKnownTaskPath(name = name, known = known, projects = projects) }
        .distinct()
}

private val SCOPED_NAME: Regex =
    Regex(pattern = """`(:(?:[\w-]+|<m>)(?::(?:[\w-]+|<m>))+)`""")

private val GRADLEW_COMMAND: Regex = Regex(pattern = """\./gradlew\b([^\n`]*)""")

private val VALUE_OPTIONS: Set<String> =
    setOf("-p", "--project-dir", "-x", "--exclude-task", "-P", "--tests", "-b", "--build-file")

private fun backtickedScopedNames(text: String): List<String> =
    SCOPED_NAME.findAll(input = text).map { it.groupValues[1] }.toList()

private fun gradlewTaskNames(text: String): List<String> =
    GRADLEW_COMMAND
        .findAll(input = text)
        .flatMap { match ->
            val line =
                match.groupValues[1]
                    .substringBefore(delimiter = "#")
                    .substringBefore(delimiter = ";")
                    .substringBefore(delimiter = "|")
                    .substringBefore(delimiter = "&&")
            taskTokens(taskLine = line)
        }.toList()

private fun taskTokens(taskLine: String): List<String> {
    val parts = taskLine.trim().split(regex = Regex(pattern = """\s+""")).filter { part -> part.isNotEmpty() }
    val tokens = mutableListOf<String>()
    var i = 0
    while (i < parts.size) {
        val token = parts[i]
        when {
            token in VALUE_OPTIONS -> i += 2

            token.startsWith(prefix = "-") || token == "$" -> i += 1

            else -> {
                tokens += token
                i += 1
            }
        }
    }
    return tokens
}

private fun isKnownTaskPath(
    name: String,
    known: Set<String>,
    projects: Set<String>,
): Boolean {
    if (name.contains(other = "<m>") || isNamedProject(project = name, projects = projects)) {
        return true
    }
    if (!name.startsWith(prefix = ":")) {
        return name in known
    }
    val segments = name.split(':').filter { segment -> segment.isNotEmpty() }
    if (segments.isEmpty()) {
        return false
    }
    if (segments.size == 1) {
        return segments[0] in known
    }
    if (segments.last() !in known) {
        return false
    }
    val project = ":" + segments.dropLast(n = 1).joinToString(separator = ":")
    return isNamedProject(project = project, projects = projects) || isPlaceholderProject(project = project)
}

/** A project of the build, or the cookbook spelling of the other mode that the shared skill also names. */
private fun isNamedProject(
    project: String,
    projects: Set<String>,
): Boolean = project in projects || cookbookAliases(project = project).any { alias -> alias in projects }

private fun isPlaceholderProject(project: String): Boolean =
    project == ":x" || project.startsWith(prefix = ":x:") || project.contains(other = "<m>")

private fun cookbookAliases(project: String): List<String> =
    when {
        project == ":cookbook" -> listOf(element = ":samples:cookbook")

        project.startsWith(prefix = ":cookbook:") ->
            listOf(element = ":samples:cookbook${project.removePrefix(prefix = ":cookbook")}")

        project == ":samples:cookbook" -> listOf(element = ":cookbook")

        project.startsWith(prefix = ":samples:cookbook:") ->
            listOf(element = ":cookbook${project.removePrefix(prefix = ":samples:cookbook")}")

        else -> emptyList()
    }

/**
 * The projects of the build, read from `settings.gradle.kts`: its literal `include(":a:b")` calls, and the samples of
 * its cookbook loop (`include(":cookbook:$sample")` or `include(":samples:cookbook:${it.name}")` over the folders
 * under `cookbook/` that have a build file).
 */
internal fun skillProjects(root: File): Set<String> {
    val settings = File(root, "settings.gradle.kts")
    if (!settings.isFile) {
        return emptySet()
    }
    val text = settings.readText()
    val projects = INCLUDE.findAll(input = text).map { match -> ":${match.groupValues[1]}" }.toMutableSet()
    val loop = Cookbook.SAMPLE_INCLUDE.findAll(input = text).firstOrNull { match -> '$' in match.groupValues[2] }
    if (loop != null) {
        val cookbook = File(root, "cookbook")
        val prefix = "${loop.groupValues[1]}:cookbook"
        if (cookbook.isDirectory) {
            cookbook
                .walkTopDown()
                .onEnter { folder -> folder.name != "build" }
                .filter { file -> file.isFile && file.name == "build.gradle.kts" }
                .forEach { buildFile ->
                    val sample =
                        buildFile.parentFile
                            .relativeTo(base = cookbook)
                            .invariantSeparatorsPath
                            .replace(oldValue = "/", newValue = ":")
                    projects += "$prefix:$sample"
                }
        }
    }
    return projects
}

private val INCLUDE = Regex(pattern = """include\(\s*":([\w:-]+)"\s*\)""")

/**
 * Unknown backticked paths in a skill. A path must exist in the repository, or start with a known placeholder folder:
 * `<project>/...` for a file in the adopting project, or `<out>/...` for an output.
 */
internal fun unknownSkillPaths(
    text: String,
    root: File,
): List<String> =
    SKILL_PATH
        .findAll(input = text)
        .map { it.groupValues[1] }
        .filterNot { name -> PLACEHOLDER_PATH.containsMatchIn(input = name) || pathExists(root = root, name = name) }
        .distinct()
        .toList()

private val SKILL_PATH: Regex =
    Regex(
        pattern =
            "`((?:<[^>\\s/]+>|[\\w.-]+)(?:/[\\w.-]*)+|[\\w-]+\\.(?:kt|kts|md|sh|toml|yml|txt|json|html|cjs|png|py))`",
    )

private val PLACEHOLDER_PATH: Regex = Regex(pattern = """^<(?:project|out)>/""")

private fun pathExists(
    root: File,
    name: String,
): Boolean =
    File(root, name).exists() ||
        root
            .walkTopDown()
            .onEnter { it.name !in setOf("build", ".git", ".gradle") }
            .any { it.relativeTo(base = root).invariantSeparatorsPath.endsWith(suffix = "/${name.trimEnd('/')}") }

/** Pack names in a skill that have no matching pack directory. */
internal fun unknownSkillPacks(
    text: String,
    root: File,
): List<String> =
    Regex(pattern = "(?i)\\bpack\\s+`([\\w-]+)`")
        .findAll(input = text)
        .map { it.groupValues[1] }
        .filterNot { File(root, "packs/$it").isDirectory }
        .distinct()
        .toList()
