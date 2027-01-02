package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoBaseDeclaration
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoFunctionDeclaration
import com.lemonappdev.konsist.api.declaration.KoPropertyDeclaration
import com.lemonappdev.konsist.api.declaration.KoTypeAliasDeclaration
import com.lemonappdev.konsist.api.provider.KoAnnotationProvider
import com.lemonappdev.konsist.api.provider.KoTextProvider
import com.lemonappdev.konsist.api.provider.modifier.KoVisibilityModifierProvider
import knotary.buildlogic.ModuleDeclarations
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** `from` has `api(to)`; both are published. `packages` are the packages of an external dependency's classes. */
internal data class PassedOn(
    val from: String,
    val to: String,
    val packages: Set<String> = emptySet(),
    val compiled: Boolean = false,
)

/** Pack: library (LB-02). */
internal object PublishedApiChecks {
    private val word = Regex(pattern = """\w+""")

    private const val EDGE: String = "LB-02 api: "

    private const val PACKAGES: String = " ["

    /** `supermoduleGraphReport` lists these edges, because only Gradle knows them. */
    public fun edgesIn(report: String): List<PassedOn> {
        val compiled =
            report
                .lines()
                .filter { it.startsWith(prefix = "LB-02 compiled: ") }
                .map { it.removePrefix(prefix = "LB-02 compiled: ") }
                .toSet()
        return report.lines().filter { it.startsWith(prefix = EDGE) }.map { line ->
            val body = line.removePrefix(prefix = EDGE)
            val arrow = body.indexOf(string = " -> ")
            val from = body.substring(startIndex = 0, endIndex = arrow)
            val rest = body.substring(startIndex = arrow + " -> ".length)
            val packagesAt = rest.indexOf(string = PACKAGES)
            if (packagesAt < 0) {
                PassedOn(from = from, to = rest, compiled = from in compiled)
            } else {
                val packages =
                    rest
                        .substring(startIndex = packagesAt + PACKAGES.length)
                        .removeSuffix(suffix = "]")
                        .split(',')
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .toSet()
                PassedOn(
                    from = from,
                    to = rest.substring(startIndex = 0, endIndex = packagesAt),
                    packages = packages,
                    compiled = from in compiled,
                )
            }
        }
    }

    public fun checkPassedOnTypes(
        files: List<KoFileDeclaration>,
        edges: List<PassedOn>,
    ): List<Offence> {
        val byModule = files.groupBy { ScopeHelpers.classifyFile(file = it)?.path.orEmpty() }
        return edges
            .filterNot { edge ->
                val packages =
                    edge.packages.ifEmpty {
                        byModule[edge.to].orEmpty().mapNotNull { it.packagee?.name }.toSet()
                    }
                byModule[edge.from].orEmpty().any { shows(file = it, packages = packages, compiled = edge.compiled) }
            }.map { Offence(path = it.from, what = "api(${it.to}), but nothing public uses it") }
    }

    /** Whether users of [file] may meet a name of [packages]. In doubt yes: an `api` too few breaks their build. */
    private fun shows(
        file: KoFileDeclaration,
        packages: Set<String>,
        compiled: Boolean,
    ): Boolean {
        val names =
            file.imports
                .filter { packageOf(imported = it.name) in packages }
                .map { it.alias?.name ?: it.name.substringAfterLast(delimiter = '.') }
                .toSet()
        val text =
            if (compiled) {
                compiledFallbackText(file = file)
            } else {
                visibleTextOf(file = file)
            }
        return (
            !compiled &&
                (file.packagee?.name in packages || file.imports.any { it.isWildcard && it.name in packages })
        ) ||
            packages.any { "$it." in text } || word.findAll(input = text).any { it.value in names }
    }

    private fun compiledFallbackText(file: KoFileDeclaration): String {
        val visible = visibleTextOf(file = file)
        val declarations = file.declarations(includeNested = true, includeLocal = false)
        val allowed = declarations.filterNot { isHidden(declaration = it) }
        val body =
            allowed.mapNotNull { declaration ->
                val text = (declaration as? KoTextProvider)?.text ?: return@mapNotNull null
                if (Blank.strip(source = text) !in visible) {
                    return@mapNotNull null
                }
                if (declaration is KoTypeAliasDeclaration ||
                    (
                        declaration is KoFunctionDeclaration &&
                            Regex(
                                pattern = """\binline\b""",
                            ).containsMatchIn(input = text.substringBefore(delimiter = "fun "))
                    )
                ) {
                    text
                } else {
                    null
                }
            }
        val annotations =
            allowed
                .flatMap { (it as? KoAnnotationProvider)?.annotations.orEmpty() }
                .map { it.text }
                .filter { Blank.strip(source = it) in visible }
        return Blank.strip(source = (body + annotations).joinToString(separator = "\n"))
    }

    /** `color.kit` for `color.kit.Palette.Shade`. */
    private fun packageOf(imported: String): String =
        imported
            .split(".")
            .dropLast(n = 1)
            .dropLastWhile { it.first().isUpperCase() }
            .joinToString(separator = ".")

    /** Without imports, comments and strings, and without what is private or internal; outer declarations go first. */
    private fun visibleTextOf(file: KoFileDeclaration): String {
        val code =
            file.text
                .lines()
                .filterNot { it.startsWith(prefix = "import ") || it.startsWith(prefix = "package ") }
                .joinToString(separator = "\n")
        val hidden =
            file
                .declarations(includeNested = true, includeLocal = false)
                .filter { isHidden(declaration = it) }
                .mapNotNull { (it as? KoTextProvider)?.text }
        return Blank.strip(
            source =
                hidden.sortedByDescending { it.length }.fold(initial = code) { text, part ->
                    text.replace(oldValue = part, newValue = "")
                },
        )
    }

    /** A private `val` in a public constructor is hidden, its type isn't. */
    private fun isHidden(declaration: KoBaseDeclaration): Boolean {
        val visibility = declaration as? KoVisibilityModifierProvider ?: return false
        val isParameter = (declaration as? KoPropertyDeclaration)?.isConstructorDefined == true
        val isForInline = (declaration as? KoAnnotationProvider)?.annotations?.any { it.name == "PublishedApi" } == true
        return (visibility.hasPrivateModifier || visibility.hasInternalModifier) && !isParameter && !isForInline
    }
}

class PublishedApiTest {
    @Test
    fun `LB-02 source-only edges keep ordinary body fallback`(
        @TempDir dir: File,
    ) {
        val source = "import color.kit.Shade\npublic fun a(): Unit { Shade() }"
        assertEquals(expected = emptyList(), actual = notShown(dir = dir, source))
    }

    @Test
    fun `LB-02 compiled edges retain inline body uses`(
        @TempDir dir: File,
    ) {
        val source = "import color.kit.Shade\npublic inline fun a(): Unit { println(\"x\"); Shade() }"
        assertEquals(expected = emptyList(), actual = notShown(dir = dir, source, compiled = true))
    }

    @Test
    fun `TS-03 LB-02 compiled edges ignore ordinary bodies`(
        @TempDir dir: File,
    ) {
        val source = "import color.kit.Shade\npublic fun a(): Unit { Shade() }"
        assertEquals(expected = listOf(element = ":paint0"), actual = notShown(dir = dir, source, compiled = true))
    }

    @Test
    fun `LB-02 published modules pass on only what they show`() {
        val report = locateRepoRoot().resolve(relative = "build/reports/knotary/supermodule-graph.txt").readText()
        assertNone(
            rule = "LB-02: api(...) between published modules needs something public that uses it",
            offences =
                PublishedApiChecks.checkPassedOnTypes(
                    files = ScopeHelpers.productionFiles(),
                    edges = PublishedApiChecks.edgesIn(report = report),
                ),
            where = ".claude/rules/pack-library.md",
        )
    }

    @Test
    fun `TS-03 LB-02 catches a type that is only used inside`(
        @TempDir dir: File,
    ) {
        val inside =
            """
            import color.kit.Palette
            import color.kit.Shade

            /** Not a [Shade]. */
            public class Paint {
                private fun mix(shade: Shade): Shade = shade
                private companion object { val shade: Shade? = null }
            }
            internal class Hidden(public val shade: Shade) { public fun inner(): Palette.Inner? = null }
            """
        assertEquals(expected = listOf(element = ":paint0"), actual = notShown(dir = dir, inside))
    }

    @Test
    fun `LB-02 leaves alone whatever a user of the module needs`(
        @TempDir dir: File,
    ) {
        val needed =
            notShown(
                dir = dir,
                "import color.kit.Shade\npublic fun a(): List<Shade> = emptyList()",
                "import color.kit.Shade as Tone\npublic fun a(tone: Tone) = Unit",
                "import color.kit.Palette\npublic fun a(inner: Palette.Inner) = Unit",
                "import color.kit.Palette.Inner\npublic fun a(inner: Inner) = Unit",
                "import color.kit.*\npublic fun a(shade: Shade) = Unit",
                "public fun a(shade: color.kit.Shade) = Unit",
                "import color.kit.Shade\npublic fun <T : Shade> a(shade: T) = Unit",
                "import color.kit.Shade\npublic class A { public constructor(shade: Shade) }",
                "import color.kit.Shade\npublic class A(private val shade: Shade)",
                "import color.kit.Shade\ncontext(shade: Shade) public fun a() = Unit",
                "import color.kit.Mark\n@Mark public fun a() = Unit",
                "import color.kit.mix\npublic inline fun a() { mix() }",
                "import color.kit.Shade\npublic open class A { protected fun a(shade: Shade) = Unit }",
                "import color.kit.Shade\n@PublishedApi internal fun a(shade: Shade) = Unit",
            )
        assertEquals(expected = emptyList(), actual = needed)
    }

    @Test
    fun `LB-02 source check uses the packages the report passes for an external edge`(
        @TempDir dir: File,
    ) {
        val users =
            listOf(
                "import color.kit.Shade\npublic fun a(shade: Shade) = Unit",
                "public fun a() = Unit",
            )
        val modules =
            users.withIndex().map { (index, code) ->
                writeFixture(
                    root = dir,
                    module = "paint$index",
                    path = "paint/kit/Paint.kt",
                    content = "package paint.kit\n\n" + code.trimIndent(),
                )
                ":paint$index"
            }
        dir
            .resolve(relative = ModuleDeclarations.PATH)
            .apply { parentFile.mkdirs() }
            .writeText(text = modules.joinToString(separator = "\n") { "$it tier=core published" })
        val report =
            modules.joinToString(separator = "\n", prefix = "# title\n") {
                "LB-02 api: $it -> color.kit:external [color.kit, color.kit.other]"
            } + "\nSTATUS: OK"
        val offences =
            PublishedApiChecks.checkPassedOnTypes(
                files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files,
                edges = PublishedApiChecks.edgesIn(report = report),
            )
        assertEquals(expected = listOf(element = ":paint1"), actual = offences.map { it.path })
    }

    /** Each of [users] becomes a module with `api` on the module `:color`; those that don't show it. */
    private fun notShown(
        dir: File,
        vararg users: String,
        compiled: Boolean = false,
    ): List<String> {
        val color =
            """
            package color.kit

            public class Shade
            public class Palette { public class Inner }
            public annotation class Mark
            public fun mix() = Unit
            """
        writeFixture(root = dir, module = "color", path = "color/kit/Color.kt", content = color.trimIndent())
        val modules =
            users.withIndex().map { (index, code) ->
                val content = "package paint.kit\n\n" + code.trimIndent()
                writeFixture(root = dir, module = "paint$index", path = "paint/kit/Paint.kt", content = content)
                ":paint$index"
            }
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(
            text = (modules + ":color").joinToString(separator = "\n") { "$it tier=core published" },
        )
        val markers =
            if (compiled) {
                modules.joinToString(separator = "\n") { "LB-02 compiled: $it" }
            } else {
                ""
            }
        val report =
            modules.joinToString(
                separator = "\n",
                prefix = "# title\n$markers\n",
            ) { "LB-02 api: $it -> :color" }
        return PublishedApiChecks
            .checkPassedOnTypes(
                files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files,
                edges = PublishedApiChecks.edgesIn(report = "$report\nSTATUS: OK"),
            ).map { it.path }
    }
}
