package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import knotary.buildlogic.ModuleDeclarations
import knotary.buildlogic.TRIGGER
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a package is to its module. All packages below a top-level one share its role. */
internal enum class PackageRole {
    ROOT,
    FOUNDATION,
    ENTRY_POINT,
    FRONT_DOOR,
    DI,
}

/** [file] of [from] names something of the package [to]. */
internal data class PackageUse(
    val from: String,
    val to: String,
    val file: String,
)

/** The packages of one module and who uses whom. */
internal class PackageGraph(
    files: List<KoFileDeclaration>,
    private val base: String,
    private val foundation: Set<String>,
    private val frontDoor: String?,
    private val di: String? = null,
) {
    private val packages = files.map { packageOf(file = it) }.toSet()
    private val reference = Regex(pattern = """\b${Regex.escape(literal = base)}((\.\w+|\.\*)+)""")
    private val uses = files.flatMap { usesIn(file = it) }

    public fun problems(): List<String> = forbiddenUses() + circles() + unknownNames()

    private fun forbiddenUses(): List<String> =
        uses.filter { !mayUse(from = it.from, to = it.to) }.map { use ->
            val role =
                when (roleOf(name = use.to)) {
                    PackageRole.FRONT_DOOR -> "front door"
                    PackageRole.DI -> "DI package"
                    PackageRole.ROOT, PackageRole.FOUNDATION, PackageRole.ENTRY_POINT -> "entry point"
                }
            "${use.file}: '${shortName(name = use.from)}' uses the $role '${shortName(name = use.to)}'"
        }

    private fun mayUse(
        from: String,
        to: String,
    ): Boolean =
        topOf(name = from) == topOf(name = to) ||
            roleOf(name = from) == PackageRole.DI ||
            when (roleOf(name = to)) {
                PackageRole.ROOT, PackageRole.FOUNDATION -> true
                PackageRole.ENTRY_POINT -> roleOf(name = from) in setOf(PackageRole.ROOT, PackageRole.FRONT_DOOR)
                PackageRole.FRONT_DOOR, PackageRole.DI -> false
            }

    private fun circles(): List<String> {
        val next = uses.groupBy(keySelector = { it.from }, valueTransform = { it.to })
        val reach = packages.associateWith { reachedFrom(start = it, next = next) }
        return packages
            .map { a -> reach.getValue(key = a).filter { b -> a in reach.getValue(key = b) }.toSet() }
            .filter { it.isNotEmpty() }
            .toSet()
            .map { circle -> "circle of ${circle.size} packages: ${circle.map { shortName(name = it) }.sorted()}" }
    }

    private fun reachedFrom(
        start: String,
        next: Map<String, List<String>>,
    ): Set<String> {
        val reached = mutableSetOf<String>()
        val open = ArrayDeque(elements = next[start].orEmpty())
        while (open.isNotEmpty()) {
            val name = open.removeFirst()
            if (reached.add(element = name)) {
                open += next[name].orEmpty()
            }
        }
        return reached
    }

    private fun unknownNames(): List<String> {
        val here = packages.map { topOf(name = it) }.toSet()
        return (foundation - here).map { "foundation '$it' isn't a package here" } +
            (setOfNotNull(element = frontDoor) - here).map { "front door '$it' isn't a package here" }
    }

    private fun roleOf(name: String): PackageRole =
        when (topOf(name = name)) {
            "" -> PackageRole.ROOT
            di -> PackageRole.DI
            frontDoor -> PackageRole.FRONT_DOOR
            in foundation -> PackageRole.FOUNDATION
            else -> PackageRole.ENTRY_POINT
        }

    private fun topOf(name: String): String =
        name.removePrefix(prefix = base).removePrefix(prefix = ".").substringBefore(delimiter = '.')

    private fun shortName(name: String): String =
        name.removePrefix(prefix = base).removePrefix(prefix = ".").ifEmpty {
            "root"
        }

    /** Imports and full names in the code; comments and strings don't count. */
    private fun usesIn(file: KoFileDeclaration): List<PackageUse> {
        val from = packageOf(file = file)
        val code =
            Blank.strip(source = file.text).replace(oldValue = "`", newValue = "").replaceFirst(
                oldValue = "package $from",
                newValue = "",
            )
        return reference
            .findAll(input = code)
            .mapNotNull { match -> packageIn(path = match.groupValues[1].removePrefix(prefix = ".").split(".")) }
            .filter { it != from }
            .toSet()
            .map { to -> PackageUse(from = from, to = to, file = file.nameWithExtension) }
    }

    private fun packageOf(file: KoFileDeclaration): String =
        file.packagee
            ?.name
            .orEmpty()
            .replace(oldValue = "`", newValue = "")

    /** The package of a full name, whose last word is never one; none if it belongs to another module. */
    private fun packageIn(path: List<String>): String? {
        val found =
            (path.size - 1 downTo 0)
                .map { path.take(n = it) }
                .map { (listOf(element = base) + it).joinToString(separator = ".") }
        val name = found.firstOrNull { it in packages }
        val isForeign = name == base && path.size > 1 && path.first().first().isLowerCase()
        return if (isForeign) {
            null
        } else {
            name
        }
    }
}

/** Core (FP-04). */
internal object PackageGraphChecks {
    public fun check(files: List<KoFileDeclaration>): List<Offence> =
        files
            .groupBy { ScopeHelpers.classifyFile(file = it) }
            .flatMap { (module, moduleFiles) -> problemsOf(module = module, files = moduleFiles) }

    private fun problemsOf(
        module: SourceModuleInfo?,
        files: List<KoFileDeclaration>,
    ): List<Offence> {
        if (module == null || module.tier == Tier.UNKNOWN || module.tier == Tier.SAMPLE) {
            return emptyList()
        }
        val graph =
            PackageGraph(
                files = files,
                base = module.canonicalPackage,
                foundation = module.foundation,
                frontDoor = module.frontDoor,
                di =
                    if (module.zone in ScopeHelpers.adapterZones) {
                        ScopeHelpers.DI_PACKAGE
                    } else {
                        null
                    },
            )
        return graph.problems().map { Offence(path = module.path, what = "FP-04 $it") }
    }
}

private const val STORAGE = "feature-notes/out-storage"
private const val STORAGE_PACKAGE = "feature.notes.outbound.storage"

class PackageGraphTest {
    @Test
    fun `FP-04 entry points never use each other and packages form no circle`() {
        val files = ScopeHelpers.productionFiles()
        assertTrue(actual = files.isNotEmpty(), message = "FP-04 scanned no files")
        Known.NONE.assertNone(
            rule = "FP-04: entry points never import each other and packages form no circle",
            offences = PackageGraphChecks.check(files = files),
            where = ".claude/rules/05-file-package-shapes.md",
        )
    }

    @Test
    @Tag(TRIGGER)
    fun `FP-04 sibling entry points never declare the same simple type name`() {
        val files = ScopeHelpers.productionFiles()
        assertTrue(actual = files.isNotEmpty(), message = "FP-04 scanned no files")
        assertNone(
            rule = "FP-04: sibling entry points never declare the same simple type name",
            offences = EntryPointJudgment.duplicateNames(files = files),
            where = ".claude/rules/05-file-package-shapes.md",
        )
    }

    @Test
    fun `TS-03 FP-04 catches siblings, foundations that look up, circles and unknown foundations`(
        @TempDir dir: File,
    ) {
        dir.resolve(relative = ModuleDeclarations.PATH).apply { parentFile.mkdirs() }.writeText(
            text = ":core-draw foundation=model,style,gone",
        )
        plant(dir = dir, name = "model", uses = "kotlin.Int")
        plant(dir = dir, name = "style", uses = "core.draw.model.Model")
        plant(dir = dir, name = "pie", uses = "core.draw.style.Style")
        plant(dir = dir, name = "pie.slice", uses = "core.draw.model.Model")
        plant(dir = dir, name = "", uses = "core.draw.pie.Pie", type = "Lists")
        assertProblems(dir = dir, expected = listOf(element = "foundation 'gone' isn't a package here"))

        plant(dir = dir, name = "gantt", uses = "core.draw.pie.slice.Slice")
        plant(dir = dir, name = "style", uses = "core.draw.gantt.Gantt", type = "Looks")
        plant(dir = dir, name = "model", uses = "core.draw.Lists", type = "Shared")
        plant(dir = dir, name = "pie", uses = "core.draw.pie.slice.Slice", type = "Whole")
        plant(dir = dir, name = "pie.slice", uses = "core.draw.pie.Pie", type = "Part")
        assertProblems(
            dir = dir,
            expected =
                listOf(
                    "Gantt.kt: 'gantt' uses the entry point 'pie.slice'",
                    "Looks.kt: 'style' uses the entry point 'gantt'",
                    "circle of 6 packages: [gantt, model, pie, pie.slice, root, style]",
                    "foundation 'gone' isn't a package here",
                ),
        )
    }

    @Test
    fun `TS-03 FP-04 lets the front door use every package, and no package the front door`(
        @TempDir dir: File,
    ) {
        dir.resolve(relative = ModuleDeclarations.PATH).apply { parentFile.mkdirs() }.writeText(
            text = ":core-draw foundation=model front-door=diagram",
        )
        plant(dir = dir, name = "model", uses = "kotlin.Int")
        plant(dir = dir, name = "pie", uses = "core.draw.model.Model")
        plant(dir = dir, name = "gantt", uses = "core.draw.Base")
        plant(dir = dir, name = "", uses = "kotlin.Int", type = "Base")
        plant(dir = dir, name = "diagram", uses = "core.draw.pie.Pie")
        plant(dir = dir, name = "diagram.choice", uses = "core.draw.gantt.Gantt")
        plant(dir = dir, name = "diagram", uses = "core.draw.diagram.choice.Choice", type = "Chosen")
        assertProblems(dir = dir, expected = emptyList())

        plant(dir = dir, name = "gantt", uses = "core.draw.diagram.Diagram", type = "Bars")
        plant(dir = dir, name = "model", uses = "core.draw.diagram.choice.Choice", type = "Shared")
        plant(dir = dir, name = "", uses = "core.draw.diagram.Diagram", type = "Lists")
        assertProblems(
            dir = dir,
            expected =
                listOf(
                    "Bars.kt: 'gantt' uses the front door 'diagram'",
                    "Lists.kt: 'root' uses the front door 'diagram'",
                    "Shared.kt: 'model' uses the front door 'diagram.choice'",
                    "circle of 6 packages: [diagram, diagram.choice, gantt, model, pie, root]",
                ),
        )
    }

    @Test
    fun `TS-03 FP-04 catches a front door that is not there`(
        @TempDir dir: File,
    ) {
        dir.resolve(relative = ModuleDeclarations.PATH).apply { parentFile.mkdirs() }.writeText(
            text = ":core-draw front-door=gone",
        )
        plant(dir = dir, name = "pie", uses = "kotlin.Int")
        assertProblems(dir = dir, expected = listOf(element = "front door 'gone' isn't a package here"))
    }

    @Test
    fun `TS-03 FP-04 sees full names in code, not those in comments, and knows a foreign package`(
        @TempDir dir: File,
    ) {
        val code =
            """
            // knotary.core.draw.pie.Pie
            internal val inString = "knotary.core.draw.pie.Pie"
            internal val foreign: knotary.core.draw.inbound.x.Other? = null
            """.trimIndent()
        plant(dir = dir, name = "pie", uses = "core.draw.Base")
        plant(dir = dir, name = "", uses = "kotlin.Int", type = "Base")
        plant(dir = dir, name = "gantt", uses = "kotlin.Int", code = code)
        assertProblems(dir = dir, expected = emptyList())

        plant(
            dir = dir,
            name = "gantt",
            uses = "kotlin.Int",
            type = "Bars",
            code = "internal val c = knotary.core.draw.pie.Pie()",
        )
        assertProblems(dir = dir, expected = listOf(element = "Bars.kt: 'gantt' uses the entry point 'pie'"))
    }

    @Test
    fun `TS-03 FP-04 sees imports of a whole package and names in backticks`(
        @TempDir dir: File,
    ) {
        plant(dir = dir, name = "pie", uses = "core.draw.*")
        plant(dir = dir, name = "", uses = "kotlin.collections.*", type = "Base")
        plant(dir = dir, name = "`in`", uses = "core.draw.`in`.*", type = "In")
        assertProblems(dir = dir, expected = emptyList())

        plant(dir = dir, name = "gantt", uses = "core.draw.pie.*")
        plant(dir = dir, name = "gantt", uses = "core.draw.`in`.In", type = "Bars")
        plant(dir = dir, name = "`in`", uses = "core.draw.`pie`.Pie", type = "Inner")
        assertProblems(
            dir = dir,
            expected =
                listOf(
                    "Bars.kt: 'gantt' uses the entry point 'in'",
                    "Gantt.kt: 'gantt' uses the entry point 'pie'",
                    "Inner.kt: 'in' uses the entry point 'pie'",
                ),
        )
    }

    @Test
    fun `TS-03 FP-04 lets an adapter's DI package use every package, and no package the DI package`(
        @TempDir dir: File,
    ) {
        plant(dir = dir, name = "sql", uses = "kotlin.Int", module = STORAGE, base = STORAGE_PACKAGE)
        plant(dir = dir, name = "", uses = "kotlin.Int", type = "Base", module = STORAGE, base = STORAGE_PACKAGE)
        plant(dir = dir, name = "di", uses = "$STORAGE_PACKAGE.sql.Sql", module = STORAGE, base = STORAGE_PACKAGE)
        plant(
            dir = dir,
            name = "di",
            uses = "$STORAGE_PACKAGE.Base",
            type = "Names",
            module = STORAGE,
            base = STORAGE_PACKAGE,
        )
        assertProblems(dir = dir, expected = emptyList())

        plant(dir = dir, name = "room", uses = "$STORAGE_PACKAGE.di.Di", module = STORAGE, base = STORAGE_PACKAGE)
        plant(
            dir = dir,
            name = "",
            uses = "$STORAGE_PACKAGE.di.Di",
            type = "Lists",
            module = STORAGE,
            base = STORAGE_PACKAGE,
        )
        assertProblems(
            dir = dir,
            expected =
                listOf(
                    "Lists.kt: 'root' uses the DI package 'di'",
                    "Room.kt: 'room' uses the DI package 'di'",
                    "circle of 2 packages: [di, root]",
                ),
        )
    }

    private fun assertProblems(
        dir: File,
        expected: List<String>,
    ) {
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = PackageGraphChecks.check(files = files).map { it.what.removePrefix(prefix = "FP-04 ") }
        assertEquals(expected = expected, actual = found.sorted())
    }

    /** A class in the package [name] of [module] (`:core-draw` unless named) that imports [uses]. */
    private fun plant(
        dir: File,
        name: String,
        uses: String,
        type: String = name.substringAfterLast(delimiter = '.').replaceFirstChar { it.uppercase() },
        code: String = "",
        module: String = "core-draw",
        base: String = "core.draw",
    ) {
        val packageName = "knotary.$base.$name".trimEnd('.')
        val import = uses.replace(oldValue = base, newValue = "knotary.$base")
        writeFixture(
            root = dir,
            module = module,
            path = "${packageName.replace(oldChar = '.', newChar = '/')}/$type.kt",
            content =
                """
                |package $packageName
                |
                |import $import
                |
                |internal class $type
                |$code
                """.trimMargin(),
        )
    }
}
