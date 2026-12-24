@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER") // Konsist PSI adapter in loadSources.

package com.parsleyj.vektor.konsist

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.core.declaration.KoFileDeclarationCore
import org.jetbrains.kotlin.com.intellij.psi.PsiComment
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.com.intellij.psi.PsiErrorElement
import org.jetbrains.kotlin.com.intellij.psi.PsiWhiteSpace
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtPsiFactory
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.parentsWithSelf
import java.io.File
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val PROBE_SOURCE = "fun probe() { if (true) return }"
private const val MISSING_IF_BLOCK = "if-block"
private const val SCOPE_PROBE_PARENT = "vektor-konsist/build"
private const val SCOPE_PROBE_PREFIX = "scope-"
private const val RENDER_MODULE = "vektor-render"
private const val SAMPLES_MODULE = "vektor-samples"
private const val TEST_PROBE = "$RENDER_MODULE/src/jvmTest/kotlin/Probe.kt"
private const val SAMPLE_PROBE = "$SAMPLES_MODULE/src/commonMain/kotlin/Probe.kt"
private const val GENERATED_PROBE = "$RENDER_MODULE/build/generated/ksp/jvmTest/kotlin/Probe.kt"
private const val VENDORED_PROBE = "$RENDER_MODULE/test-resources/resvg-suite/src/main/kotlin/Probe.kt"
private const val GLOBAL_REFERENCE = "global-reference"
private const val UNSHUFFLED_SOURCE = "shuffle"
private const val UNSEEDED_SOURCE = "Random"
private const val SECURE_SOURCE = "SecureRandom"
private const val THREAD_LOCAL_SOURCE = "ThreadLocalRandom"

public class TalkativeCodeTest {
    @Test
    public fun `K-01 explicit visibility and types`(): Unit =
        verify("K-01") { source ->
            if (source.isTestSource) {
                emptyList()
            } else {
                explicitSignatures(source)
            }
        }

    @Test
    public fun `K-02 explicit null and interop handling`(): Unit = verify("K-02", ::nullBoundaries)

    @Test
    public fun `K-03 named Boolean literals`(): Unit = verify("K-03", ::booleanArguments)

    @Test
    public fun `K-04 specific read-only collection returns`(): Unit = verify("K-04", ::collectionReturns)

    @Test
    public fun `K-05 no tuples in API signatures`(): Unit = verify("K-05", ::tupleSignatures)

    @Test
    public fun `K-07 named literals`(): Unit = verify("K-07", ::magicLiterals)

    @Test
    public fun `K-08 no domain destructuring`(): Unit = verify("K-08", ::destructuring)

    @Test
    public fun `K-09 positive Booleans and no inverted guards`(): Unit = verify("K-09", ::positiveBooleans)

    @Test
    public fun `K-10 multiline control flow blocks`(): Unit = verify("K-10", ::controlFlowBlocks)

    @Test
    public fun `K-11 named operations`(): Unit = verify("K-11", ::customOperators)

    @Test
    public fun `K-12 ordered class members`(): Unit = verify("K-12", ::memberOrder)

    @Test
    public fun `K-13 lean companions`(): Unit = verify("K-13", ::companionContents)

    @Test
    public fun `K-14 no reflection imports`(): Unit = verify("K-14", ::reflectionImports)

    @Test
    public fun `K-15 narrow nonempty catches`(): Unit = verify("K-15", ::exceptionHandlers)

    @Test
    public fun `K-16 structured concurrency`(): Unit = verify("K-16", ::coroutineGlobals)

    @Test
    public fun `K-17 injected time randomness and IDs`(): Unit = verify("K-17", ::nondeterministicGlobals)

    @Test
    public fun `K-18 no tracker references in comments`(): Unit = verify("K-18", ::trackerReferences)
}

public class ReviewRuleTest {
    @Test
    public fun `scan finds violations in tests and samples but ignores generated and vendored sources`() {
        val buildDirectory = File(repository, SCOPE_PROBE_PARENT)
        val root = createTempDirectory(buildDirectory.toPath(), SCOPE_PROBE_PREFIX).toFile()
        val authored = listOf(TEST_PROBE, SAMPLE_PROBE)
        try {
            for (path in authored + listOf(GENERATED_PROBE, VENDORED_PROBE)) {
                val file = root.resolve(path)
                file.parentFile.mkdirs()
                file.writeText(PROBE_SOURCE)
            }
            val scanned = loadSources(root, listOf(RENDER_MODULE, SAMPLES_MODULE))
            assertEquals(authored, scanned.map { it.path })
            assertEquals(List(authored.size) { MISSING_IF_BLOCK }, scanned.flatMap(::controlFlowBlocks).map { it.reason })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    public fun `K-01 reports missing signature parts independently`() {
        val source =
            fixture(
                """
            public class Example(val count: Int) {
                internal val copied = count
                fun getCount(): Int = count
                override fun toString() = "count"
                private fun helper() = count
                public fun run(): Unit { val local = count }
            }
            """,
            )
        assertEquals(
            listOf("implicit-visibility" to "count", "implicit-type" to "copied", "implicit-visibility" to "getCount"),
            explicitSignatures(source).map { it.reason to (it.element as KtNamedDeclaration).name },
        )
    }

    @Test
    public fun `K-01 requires types only on expression functions and properties`() {
        val source =
            fixture(
                """
                public operator fun String.unaryPlus() {}
                fun svg() {}
                internal fun expressionUnit() = Unit
                public val fromGetter get() = 1
                public interface Callbacks {
                    fun onReady()
                    public fun onDone()
                }
                """,
            )
        assertEquals(
            listOf(
                "implicit-visibility" to "svg",
                "implicit-type" to "expressionUnit",
                "implicit-type" to "fromGetter",
                "implicit-visibility" to "onReady",
            ),
            explicitSignatures(source).map { it.reason to (it.element as KtNamedDeclaration).name },
        )
    }

    @Test
    public fun `K-01 applies explicit API visibility exemptions without losing internal checks`() {
        val source =
            fixture(
                """
                internal data class Record(val id: Int) {
                    val typed: Int = id
                    val inferred = id
                    fun format(): String = id.toString()
                }
                @JvmInline public value class Id(val value: Int)
                public annotation class Tag(val label: String)
                public class Regular constructor(seed: Int, val retained: Int) {
                    init { val copy = seed }
                    constructor() : this(0, 0)
                }
                public enum class Choice(rank: Int) {
                    FIRST(1) { val display = "first" };
                    constructor() : this(0)
                }
                """,
            )
        assertEquals(
            listOf(
                "implicit-type" to "inferred",
                "implicit-visibility" to "format",
                "implicit-visibility" to "retained",
                "implicit-visibility" to "Regular",
            ),
            explicitSignatures(source).map { it.reason to (it.element as KtNamedDeclaration).name },
        )
    }

    @Test
    public fun `K-01 ignores members of private and local scopes`() {
        val source =
            fixture(
                """
                private class Hidden(val id: Int) {
                    class Nested { val cached = 1 }
                    fun example() = id
                }
                public fun run() {
                    class Local { val cached = 1 }
                    val anonymous = object { fun example() = 1 }
                }
                internal val anonymous: Any = object { val cached = 1 }
                public fun describe(input: Int): String = when (val subject = input) {
                    0 -> "zero"
                    else -> subject.toString()
                }
                """,
            )
        assertTrue(explicitSignatures(source).isEmpty())
    }

    @Test
    public fun `K-07 exempts inline diagnostics but still flags operational literals`() {
        val source =
            fixture(
                """
            import kotlin.checkNotNull as present

            fun parse(input: String?) {
                kotlin.error("unexpected value")
                require(input != null) { "missing input" }
                check(input != null, { "missing input" })
                requireNotNull(input) { "missing input" }
                present(input) { "missing input" }
                throw IllegalArgumentException(("bad input"))
                check(input == "svg") { "not SVG" }
            }
            """,
            )
        assertEquals(listOf("\"svg\""), magicLiterals(source).map { it.element.text })
    }

    @Test
    public fun `K-07 exempts test source sets but checks production and demos`() {
        val source =
            fixture(
                """
                import kotlin.test.assertEquals

                fun renderTest() {
                    assertEquals(42, render("<svg/>", timeout = 60))
                }
                """,
            )
        val testPaths =
            listOf(
                "vektor-konsist/src/test/kotlin/Probe.kt",
                "vektor-render/src/jvmTest/kotlin/Probe.kt",
                "vektor-render/src/testFixtures/kotlin/Probe.kt",
            )
        for (path in testPaths) {
            assertTrue(magicLiterals(source.copy(path = path)).isEmpty(), path)
        }
        val mainPaths =
            listOf(
                "vektor-render/src/commonMain/kotlin/Probe.kt",
                "vektor-test-support/src/jvmMain/kotlin/Probe.kt",
                "vektor-samples/src/commonMain/kotlin/Probe.kt",
                "androidApp/src/main/kotlin/Probe.kt",
                "desktopApp/src/main/kotlin/Probe.kt",
                "webApp/src/webMain/kotlin/Probe.kt",
            )
        for (path in mainPaths) {
            assertEquals(listOf("42", "\"<svg/>\"", "60"), magicLiterals(source.copy(path = path)).map { it.element.text }, path)
        }
    }

    @Test
    public fun `K-07 leaves catalog and launcher copy inline only at display arguments`() {
        val catalog =
            fixture(
                """
                object Catalog {
                    val groups = ExampleGroup(name = "Basics", entries = listOf(
                        SvgExample(title = "Circle", description = "One " + "shape", svg = "<svg/>"),
                    ))
                    val other = ExampleGroup(name = "Flagged", entries = emptyList())
                }
                """,
            )
        assertEquals(
            listOf("\"<svg/>\"", "\"Flagged\""),
            magicLiterals(catalog.copy(path = "$SAMPLE_PATH/Catalog.kt")).map { it.element.text },
        )
        val launcher = fixture("fun main() = Window(title = \"VeKTor\", state = state(\"custom-id\"))")
        assertEquals(listOf("\"custom-id\""), magicLiterals(launcher.copy(path = DESKTOP_LAUNCHER_PATH)).map { it.element.text })
        assertEquals(2, magicLiterals(launcher.copy(path = "androidApp/src/main/kotlin/Probe.kt")).size)
    }

    @Test
    public fun `K-07 leaves complete catalog markup inline only in SVG payload declarations`() {
        val quotes = "\"\"\""
        val markup = "$quotes<svg><circle/></svg>$quotes"
        val source = fixture("val CIRCLE_SVG = $markup.trimIndent()\nval unrelated = $markup.trimIndent()")
        assertEquals(listOf(markup), magicLiterals(source.copy(path = "$SAMPLE_PATH/ShapesSvgs.kt")).map { it.element.text })
        assertEquals(2, magicLiterals(source.copy(path = "$SAMPLE_PATH/App.kt")).size)
    }

    @Test
    public fun `K-07 leaves the pictured SVG geometry inline but flags operational values in the same scene`() {
        val source =
            fixture(
                """
                fun buildInitialDocument() {
                    circle(r = 24f)
                    Build.document {
                        circle(r = 18f, style = solid(0.2f, 0.3f, 0.7f).copy())
                        clipPath(id = "external-id") { rect(y = -8f, width = 90f) }
                        text(x = 75f) { +"Example label" }
                        circle(r = clamp(13f))
                        schedule(delayMillis = 200)
                    }
                }
                """,
            )
        assertEquals(
            listOf("24f", "\"external-id\"", "13f", "200"),
            magicLiterals(source.copy(path = "$SAMPLE_PATH/DemoDocument.kt")).map { it.element.text },
        )
        assertEquals(12, magicLiterals(source).size)
    }

    @Test
    public fun `K-07 leaves formatting and project diagnostic messages inline`() {
        val source =
            fixture(
                """
                package com.parsleyj.vektor.conformance
                import com.parsleyj.vektor.core.SvgIssue as Issue

                fun inspect(name: String, line: Int, names: List<String>) {
                    val location = "${'$'}name:${'$'}line"
                    val list = names.joinToString(separator = ", ")
                    val quoted = name.removeSurrounding("\"")
                    schemaError("Invalid location: ${'$'}location")
                    Issue(message = "Missing name: " + "${'$'}name", severity = severity, source = "svg")
                    other.schemaError("not a catalog error")
                    val token = "url(${'$'}name)"
                    if (name == "%") return
                    val slug = "${'$'}{name.removePrefix("svg")}"
                }
                """,
            )
        assertEquals(
            listOf("\"%\"", "\"not a catalog error\"", "\"svg\"", "\"svg\"", "\"url(\$name)\""),
            magicLiterals(source).map { it.element.text }.sorted(),
        )
    }

    @Test
    public fun `K-07 exempts generated Kotlin only in its processor`() {
        val source =
            fixture(
                """
                fun process(pkg: String) {
                    val scopeImports = listOf("import ${'$'}pkg.Scope")
                    write(header = "@file:kotlin.jvm.JvmName(\"BuildDetachedKt\")\n\n")
                    val threshold = 42
                    val suffix = "configured"
                }
                """,
            )
        assertEquals(
            listOf("\"configured\"", "42"),
            magicLiterals(source.copy(path = BUILD_TWINS_PROCESSOR_PATH)).map { it.element.text }.sorted(),
        )
        assertEquals(4, magicLiterals(source).size)
    }

    @Test
    public fun `K-07 exempts spelling at writer name sites but not values or lookups`() {
        val source =
            fixture(
                """
                fun write(key: String) {
                    attr(name = "stroke-width", value = "custom")
                    attr("data-${'$'}key", "other")
                    XmlNode.Element("svg", children = emptyList())
                    other.attr("server", 42)
                    if (key == "svg") return
                }
                """,
            )
        assertEquals(
            listOf("\"custom\"", "\"data-\$key\"", "\"other\"", "\"server\"", "42", "\"svg\""),
            magicLiterals(source.copy(path = "$CORE_WRITER_PATH/NodeWriting.kt")).map { it.element.text },
        )
        assertEquals(8, magicLiterals(source).size)
    }

    @Test
    public fun `K-07 exempts only the CSS name field of core style descriptors`() {
        val source =
            fixture(
                """
                val fillProp = StyleProp(cssName = "fill", resolvedDefault = "none")
                val label = "fill"
                fun local() { val strokeProp = StyleProp(cssName = "stroke", resolvedDefault = 42) }
                """,
            )
        assertEquals(
            listOf("\"none\"", "\"fill\"", "\"stroke\"", "42"),
            magicLiterals(source.copy(path = CORE_STYLE_PROPS_PATH)).map { it.element.text },
        )
        assertEquals(5, magicLiterals(source).size)
    }

    @Test
    public fun `K-07 exempts complete XML delimiters only in the writer append chain`() {
        val source =
            fixture(
                """
                fun appendNode(sb: StringBuilder, other: StringBuilder) {
                    sb
                        .append('x')
                        .append("=\"")
                    sb.append("/>")
                    sb.append("</")
                    sb.append("<>")
                    other.append("/>")
                }
                fun elsewhere(sb: StringBuilder) = sb.append("</")
                """,
            )
        assertEquals(
            listOf("\"<>\"", "\"/>\"", "\"</\""),
            magicLiterals(source.copy(path = "$CORE_WRITER_PATH/Xml.kt")).map { it.element.text },
        )
        assertEquals(6, magicLiterals(source).size)
    }

    @Test
    public fun `K-07 exempts parser dispatch names only in their declared rows`() {
        val source =
            fixture(
                """
                val elementHandlersList = listOf(
                    ElementHandler(name = "svg", label = "root"),
                    decorate(ElementHandler(name = "nested")),
                )
                val otherHandler = ElementHandler(name = "rect")
                """,
            )
        assertEquals(
            listOf("\"root\"", "\"nested\"", "\"rect\""),
            magicLiterals(source.copy(path = "$PARSER_INTERNAL_PATH/ElementHandlers.kt")).map { it.element.text },
        )
        assertEquals(4, magicLiterals(source).size)
    }

    @Test
    public fun `K-07 exempts parser attribute names and diagnostic messages but not values or lookups`() {
        val source =
            fixture(
                """
                fun parse(ctx: ParseContext, key: String) {
                    ctx.readAttr(name = "href", default = "fallback")
                    ctx.readAttr("data-${'$'}key")
                    other.readAttr("id")
                    ctx.recordIssue(element = "use", message = "missing href")
                    if (key == "href") return
                }
                """,
            )
        assertEquals(
            listOf("\"fallback\"", "\"data-\$key\"", "\"id\"", "\"use\"", "\"href\""),
            magicLiterals(source.copy(path = "$PARSER_INTERNAL_PATH/ReferenceHandlers.kt")).map { it.element.text },
        )
        assertEquals(7, magicLiterals(source).size)
    }

    @Test
    public fun `K-07 exempts decoder spelling mappings but not comparisons or unrelated branches`() {
        val source =
            fixture(
                """
                fun parseSvgLineCap(token: String) = when (token) {
                    "butt" -> LineCap.BUTT
                    "alias" -> LineCap.ROUND
                    else -> if (token == "square") LineCap.SQUARE else null
                }
                """,
            )
        assertEquals(
            listOf("\"alias\"", "\"square\""),
            magicLiterals(source.copy(path = "$PARSER_INTERNAL_PATH/StrokeCoercion.kt")).map { it.element.text },
        )
        assertEquals(3, magicLiterals(source).size)
    }

    @Test
    public fun `K-11 allows same-type data and value arithmetic`() {
        val source =
            fixture(
                """
            data class Affine(val x: Int) {
                operator fun times(other: Affine): Affine = this
                operator fun plus(other: Int): Affine = this
                operator fun minus(other: Affine): Int = 0
            }
            @JvmInline value class Money(val cents: Int) {
                operator fun unaryMinus(): Money = Money(-cents)
                operator fun unaryPlus(): Money = this
            }
            """,
            )
        assertEquals(listOf("plus", "minus", "unaryPlus"), customOperators(source).map { it.element.text })
    }

    @Test
    public fun `K-13 allows descriptors and exact factories but rejects mutable members and other helpers`() {
        val source =
            fixture(
                """
                package com.parsleyj.vektor.core.model

                public class NodeId {
                    public companion object {
                        public val Text: Attribute<SvgTitle, String> = attribute(SvgTitle::text) { node, _ -> node }
                        public var Mutable: Attribute<SvgTitle, String> = Text
                        public val Computed: Attribute<SvgTitle, String> get() = Text
                        public val Lazy: Attribute<SvgTitle, String> by lazy { Text }
                        public fun mint(): NodeId = NodeId()
                        public fun mint(seed: Long): NodeId = NodeId()
                    }
                }
                """,
            )
        assertEquals(listOf("Mutable", "Computed", "Lazy", "mint"), companionContents(source).map { it.element.text })
    }

    @Test
    public fun `K-15 accepts the asset failure catch only when it checks the caller is active first`() {
        val accepted =
            """
            package com.parsleyj.vektor.core

            private suspend fun loadImage(resolver: AssetResolver, decoder: ImageDecoder, warn: (String) -> Unit): DecodedImage? {
                var problem = NOT_RESOLVED
                val decoded =
                    try {
                        val bytes = resolver.resolve(href)
                        currentCoroutineContext().ensureActive()
                        if (bytes == null) {
                            null
                        } else {
                            problem = NOT_DECODED
                            decoder.decode(bytes)
                        }
                    } catch (error: Error) {
                        throw error
                    } catch (error: Throwable) {
                        currentCoroutineContext().ensureActive()
                        warn("the image failed")
                        return null
                    }
                return decoded
            }
            """
        assertEquals(emptyList(), broadCatches(accepted))
        assertEquals(listOf("Throwable"), broadCatches(accepted, path = "vektor-core/src/commonMain/kotlin/Probe.kt"))

        val warning = "warn(\"the image failed\")"
        val check = "currentCoroutineContext().ensureActive()\n                        $warning"
        val rejected =
            mapOf(
                "no check" to accepted.replace(check, warning),
                "check after the warning" to accepted.replace(check, "$warning; currentCoroutineContext().ensureActive()"),
                "swallowed Error" to accepted.replace("throw error", "return null"),
                "no catch for Error" to
                    accepted.replace("catch (error: Error) {\n                        throw error\n                    } ", ""),
                "another function" to accepted.replace("fun loadImage", "fun other"),
                "a warning in the try" to accepted.replace("decoder.decode(bytes)", "warn(problem)"),
                "an issue in the try" to accepted.replace("decoder.decode(bytes)", "onIssue(issue)"),
            )
        for (case in rejected) {
            assertTrue(case.value != accepted, "${case.key}: the fixture did not change")
            assertEquals(listOf("Throwable"), broadCatches(case.value), case.key)
        }
    }

    @Test
    public fun `K-17 distinguishes ambient randomness from injected randomness`() {
        val source =
            fixture(
                """
            import kotlin.random.Random as R
            import java.lang.System.nanoTime as ticks

            fun sample(rng: R, values: List<Int>) {
                R.nextInt()
                R.Companion.nextLong()
                ticks()
                System.nanoTime()
                TimeSource.Monotonic.markNow()
                Instant.now()
                Math.random()
                values.shuffled()
                values.random()
                rng.nextInt()
                values.shuffled(rng)
                values.random(random = rng)
            }
            """,
            )
        assertEquals(
            listOf("nextInt", "Companion", "ticks", "nanoTime", "Monotonic", "now", "random", "shuffled", "random"),
            nondeterministicGlobals(source).filter { it.reason == GLOBAL_REFERENCE }.map { it.element.text },
        )
    }

    @Test
    public fun `K-17 flags unseeded random sources but keeps seeded randomness injected`() {
        val source =
            fixture(
                """
            import java.security.SecureRandom
            import java.util.concurrent.ThreadLocalRandom

            fun draw(values: MutableList<Int>, seed: Long) {
                values.shuffle()
                java.util.Random()
                java.util.Random(seed)
                SecureRandom()
                ThreadLocalRandom.current()
                values.shuffle(java.util.Random(seed))
            }
            """,
            )
        assertEquals(
            listOf(UNSHUFFLED_SOURCE, UNSEEDED_SOURCE, SECURE_SOURCE, THREAD_LOCAL_SOURCE),
            nondeterministicGlobals(source).filter { it.reason == GLOBAL_REFERENCE }.map { it.element.text },
        )
    }

    @Test
    public fun `K-18 flags tracker references in comments`() {
        val source =
            fixture(
                """
            // see issue #12
            /** fixed in #345 */
            // arch-review-2
            // since #184a
            // MSK-7 and gotcha #3 and TXT-4
            fun probe() {}
            """,
            )
        assertEquals(
            listOf("issue #12", "#345", "arch-review", "#184a", "MSK-7", "gotcha #3", "TXT-4"),
            trackerReferences(source).map { it.identity },
        )
    }

    @Test
    public fun `K-18 ignores colours entities and fragment ids and skips string literals`() {
        val source =
            fixture(
                """
            // colour #fff and fill #222 and #3366cc and #00ff00
            /** escape as &#13; or paint with url(#grad) */
            fun probe(): String = "see issue #12 &#13; url(#a) #fff"
            """,
            )
        assertEquals(emptyList(), trackerReferences(source).map { it.identity })
    }
}

internal data class Source(
    internal val path: String,
    internal val psi: KtFile,
) {
    internal val isTestSource: Boolean
        get() = isTestSourceSet(path.substringAfter("/src/", "").substringBefore('/'))
}

internal data class Finding(
    internal val element: PsiElement,
    internal val reason: String,
    internal val identity: String = tokens(element),
)

private val repository: File = File(requiredProperty("user.dir"))
private val productionModules: Set<String> = requiredProperty("konsist.productionModules").split(',').toSet()

private fun requiredProperty(name: String): String = requireNotNull(System.getProperty(name)) { "Missing system property: $name" }

private fun isTestSourceSet(name: String): Boolean = name == "test" || name.endsWith("Test") || name == "testFixtures"

// Konsist owns scope discovery and parsing. This adapter exposes the parsed tree for
// expression-level checks that its declaration API does not expose.
private fun loadSources(
    root: File,
    modules: List<String>,
): List<Source> {
    val paths =
        modules
            .flatMap { module ->
                val sourceSets =
                    root.resolve("$module/src").listFiles().orEmpty().filter {
                        it.isDirectory && (it.name == "main" || it.name.endsWith("Main") || isTestSourceSet(it.name))
                    }
                val files = sourceSets.flatMap { dir -> dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList() }
                assertTrue(files.isNotEmpty(), "No Kotlin sources found for $module")
                files.map { it.relativeTo(root).invariantSeparatorsPath }
            }.toSet()
    val konsistPaths = paths.mapTo(mutableSetOf()) { root.resolve(it).relativeTo(repository).invariantSeparatorsPath }
    val sources =
        Konsist.scopeFromFiles(konsistPaths).files.map { file ->
            val absolutePath = repository.resolve(file.path)
            Source(absolutePath.relativeTo(root).invariantSeparatorsPath, (file as KoFileDeclarationCore).ktFile)
        }
    assertEquals(paths, sources.map { it.path }.toSet(), "Konsist scope differs from discovered Kotlin sources")
    sources.forEach { source ->
        val errors = source.psi.collectDescendantsOfType<PsiErrorElement>()
        assertTrue(errors.isEmpty(), "Could not parse ${source.path}: ${errors.map { it.errorDescription }}")
    }
    return sources.sortedBy { it.path }
}

private val sources: List<Source> by lazy { loadSources(repository, requiredProperty("konsist.modules").split(',')) }

private fun fixture(text: String): Source =
    Source("fixture.kt", KtPsiFactory(sources.first().psi.project, markGenerated = false).createFile(text.trimIndent()))

private fun broadCatches(
    text: String,
    path: String = ASSET_LOADING_PATH,
): List<String> = exceptionHandlers(fixture(text).copy(path = path)).filter { it.reason == "broad-catch" }.map { it.identity }

private fun verify(
    rule: String,
    inspect: (Source) -> List<Finding>,
) {
    val baseline = File(repository, "config/konsist/$rule.txt")
    val findings =
        sources
            .flatMap { source ->
                val counts = mutableMapOf<String, Int>()
                inspect(source).sortedBy { it.element.textOffset }.map { finding ->
                    val base = "${source.path}:${declarationKey(finding.element)}:${finding.reason}@${digest(finding.identity)}"
                    val occurrence = counts.getOrDefault(base, 0) + 1
                    counts[base] = occurrence
                    val line =
                        source.psi.text
                            .take(finding.element.textOffset)
                            .count { it == '\n' } + 1
                    "$base#$occurrence" to line
                }
            }.toMap()
    val productionFindings = findings.filterKeys { isProductionMainPath(it.substringBefore(':')) }
    if (productionFindings.isNotEmpty()) {
        kotlin.test.fail("$rule findings in production main sources cannot be baselined:\n${productionFindings.entries.joinToString("\n")}")
    }
    if (requiredProperty("konsist.update").toBoolean()) {
        if (findings.isNotEmpty() || baseline.exists()) {
            baseline.parentFile.mkdirs()
            baseline.writeText(findings.keys.sorted().joinToString("") { "$it\n" })
        }
        return
    }

    val lines =
        if (baseline.exists()) {
            baseline.readLines()
        } else {
            emptyList()
        }
    val expected = lines.toSet()
    assertEquals(expected.sorted(), lines, "$rule baseline must be sorted with no duplicate keys")
    val added = findings.keys - expected
    val stale = expected - findings.keys
    assertTrue(
        added.isEmpty() && stale.isEmpty(),
        buildString {
            appendLine("$rule baseline mismatch (${added.size} new; ${stale.size} stale)")
            added.sorted().forEach { appendLine("New at line ${findings[it]}: $it") }
            stale.sorted().forEach { appendLine("Remove stale entry: $it") }
        },
    )
}

private fun isProductionMainPath(path: String): Boolean =
    path.substringBefore('/') in productionModules && !isTestSourceSet(path.substringAfter("/src/").substringBefore('/'))

internal fun tokens(element: PsiElement): String =
    when {
        element is PsiWhiteSpace || element is PsiComment -> ""
        element.firstChild == null -> element.text
        else -> generateSequence(element.firstChild) { it.nextSibling }.joinToString("\u0000", transform = ::tokens)
    }

private fun declarationKey(element: PsiElement): String =
    element.parentsWithSelf
        .filterIsInstance<KtNamedDeclaration>()
        .mapNotNull { declaration ->
            val name = declaration.name ?: return@mapNotNull null
            if (declaration is KtNamedFunction) {
                val receiver =
                    declaration.receiverTypeReference
                        ?.text
                        ?.let { "$it." }
                        .orEmpty()
                val params = declaration.valueParameters.joinToString(",") { it.typeReference?.text.orEmpty() }
                "$receiver$name($params)"
            } else {
                name
            }
        }.toList()
        .asReversed()
        .joinToString("/")
        .replace(Regex("\\s+"), "")
        .ifEmpty { "<file>" }

private fun digest(text: String): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()), 0, 8)
