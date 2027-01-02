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
private const val CORE_MODULE = "vektor-core"
private const val BUILD_MODULE = "vektor-build"
private const val PARSER_MODULE = "vektor-parser"
private const val CORE_MAIN = "$CORE_MODULE/src/commonMain/kotlin/com/parsleyj/vektor/core"
private const val PARSER_MAIN = "$PARSER_MODULE/src/commonMain/kotlin/com/parsleyj/vektor/parser"
private const val RENDER_MAIN = "$RENDER_MODULE/src/commonMain/kotlin/com/parsleyj/vektor/render"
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
        verify(rule = "K-01") { source ->
            if (source.isTestSource) {
                emptyList()
            } else {
                explicitSignatures(source = source)
            }
        }

    @Test
    public fun `K-02 explicit null and interop handling`(): Unit = verify(rule = "K-02", inspect = ::nullBoundaries)

    @Test
    public fun `K-03 named Boolean literals`(): Unit = verify(rule = "K-03", inspect = ::booleanArguments)

    @Test
    public fun `K-04 specific read-only collection returns`(): Unit =
        verify(rule = "K-04", inspect = ::collectionReturns)

    @Test
    public fun `K-05 no tuples in API signatures`(): Unit = verify(rule = "K-05", inspect = ::tupleSignatures)

    @Test
    public fun `K-07 named literals`(): Unit = verify(rule = "K-07", inspect = ::magicLiterals)

    @Test
    public fun `K-08 no domain destructuring`(): Unit = verify(rule = "K-08", inspect = ::destructuring)

    @Test
    public fun `K-09 positive Booleans and no inverted guards`(): Unit =
        verify(rule = "K-09", inspect = ::positiveBooleans)

    @Test
    public fun `K-10 multiline control flow blocks`(): Unit = verify(rule = "K-10", inspect = ::controlFlowBlocks)

    @Test
    public fun `K-11 named operations`(): Unit = verify(rule = "K-11", inspect = ::customOperators)

    @Test
    public fun `K-12 ordered class members`(): Unit = verify(rule = "K-12", inspect = ::memberOrder)

    @Test
    public fun `K-13 lean companions`(): Unit = verify(rule = "K-13", inspect = ::companionContents)

    @Test
    public fun `K-14 no reflection imports`(): Unit = verify(rule = "K-14", inspect = ::reflectionImports)

    @Test
    public fun `K-15 narrow nonempty catches`(): Unit = verify(rule = "K-15", inspect = ::exceptionHandlers)

    @Test
    public fun `K-16 structured concurrency`(): Unit = verify(rule = "K-16", inspect = ::coroutineGlobals)

    @Test
    public fun `K-17 injected time randomness and IDs`(): Unit =
        verify(rule = "K-17", inspect = ::nondeterministicGlobals)

    @Test
    public fun `K-18 no tracker references in comments`(): Unit = verify(rule = "K-18", inspect = ::trackerReferences)

    @Test
    public fun `K-19 role packages depend inward`(): Unit =
        verify(rule = "K-19") { source ->
            rolePackageImports(source = source) +
                diImports(source = source)
        }

    @Test
    public fun `K-20 edge manifest is well-formed`() {
        assertTrue(actual = edgeManifest.isNotEmpty(), message = "$EDGE_MANIFEST_PATH declares no edges")
    }

    // Each detector is its own test so a faulty one can be withdrawn with @Ignore for repair.
    @Test
    public fun `K-20 module edges match the manifest`(): Unit =
        verifyEdges(access = EdgeAccess.MODULE, detected = buildScriptEdges)

    @Test
    public fun `K-20 friend grants match the manifest`(): Unit =
        verifyEdges(access = EdgeAccess.FRIEND, detected = buildScriptEdges)

    @Test
    public fun `K-20 internal uses match the manifest`(): Unit =
        verifyEdges(
            access = EdgeAccess.INTERNAL,
            detected =
                internalUses(
                    consumers = sources,
                    providers = sources,
                    friends = friendPairs(edges = buildScriptEdges),
                ),
        )

    @Test
    public fun `K-20 string edges match the manifest`(): Unit =
        verifyEdges(access = EdgeAccess.STRING, detected = stringEdges(sources = sources))

    @Test
    public fun `K-20 deleting a live row fails`() {
        // Any live row will do: the processor moved to build-logic, outside the scan, so the
        // manifest no longer declares a string row; the canary is that the gate compares the
        // real detectors against the real manifest, whatever access the first row carries.
        val row = edgeManifest.first()
        val detected =
            when (row.edge.access) {
                EdgeAccess.MODULE, EdgeAccess.FRIEND -> buildScriptEdges

                EdgeAccess.INTERNAL ->
                    internalUses(
                        consumers = sources,
                        providers = sources,
                        friends = friendPairs(edges = buildScriptEdges),
                    )

                EdgeAccess.STRING -> stringEdges(sources = sources)
            }
        assertEquals(
            expected = listOf(element = "New undeclared edge: ${row.edge.key}"),
            actual = manifestMismatches(access = row.edge.access, detected = detected, manifest = edgeManifest - row),
        )
    }
}

public class ReviewRuleTest {
    @Test
    public fun `scan finds violations in tests and samples but ignores generated and vendored sources`() {
        val buildDirectory = File(repository, SCOPE_PROBE_PARENT)
        val root = createTempDirectory(directory = buildDirectory.toPath(), prefix = SCOPE_PROBE_PREFIX).toFile()
        val authored = listOf(TEST_PROBE, SAMPLE_PROBE)
        try {
            for (path in authored + listOf(GENERATED_PROBE, VENDORED_PROBE)) {
                val file = root.resolve(relative = path)
                file.parentFile.mkdirs()
                file.writeText(text = PROBE_SOURCE)
            }
            val scanned = loadSources(root = root, modules = listOf(RENDER_MODULE, SAMPLES_MODULE))
            assertEquals(expected = authored, actual = scanned.map { it.path })
            assertEquals(
                expected =
                    List(size = authored.size) {
                        MISSING_IF_BLOCK
                    },
                actual = scanned.flatMap(transform = ::controlFlowBlocks).map { it.reason },
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    public fun `K-01 reports missing signature parts independently`() {
        val source =
            fixture(
                text = """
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
            expected =
                listOf(
                    "implicit-visibility" to "count",
                    "implicit-type" to "copied",
                    "implicit-visibility" to "getCount",
                ),
            actual =
                explicitSignatures(
                    source = source,
                ).map { it.reason to (it.element as KtNamedDeclaration).name },
        )
    }

    @Test
    public fun `K-01 requires types only on expression functions and properties`() {
        val source =
            fixture(
                text = """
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
            expected =
                listOf(
                    "implicit-visibility" to "svg",
                    "implicit-type" to "expressionUnit",
                    "implicit-type" to "fromGetter",
                    "implicit-visibility" to "onReady",
                ),
            actual =
                explicitSignatures(
                    source = source,
                ).map { it.reason to (it.element as KtNamedDeclaration).name },
        )
    }

    @Test
    public fun `K-01 applies explicit API visibility exemptions without losing internal checks`() {
        val source =
            fixture(
                text = """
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
            expected =
                listOf(
                    "implicit-type" to "inferred",
                    "implicit-visibility" to "format",
                    "implicit-visibility" to "retained",
                    "implicit-visibility" to "Regular",
                ),
            actual =
                explicitSignatures(
                    source = source,
                ).map { it.reason to (it.element as KtNamedDeclaration).name },
        )
    }

    @Test
    public fun `K-01 ignores members of private and local scopes`() {
        val source =
            fixture(
                text = """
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
        assertTrue(actual = explicitSignatures(source = source).isEmpty())
    }

    @Test
    public fun `K-07 exempts inline diagnostics but still flags operational literals`() {
        val source =
            fixture(
                text = """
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
        assertEquals(
            expected = listOf(element = "\"svg\""),
            actual = magicLiterals(source = source).map { it.element.text },
        )
    }

    @Test
    public fun `K-07 exempts test source sets but checks production and demos`() {
        val source =
            fixture(
                text = """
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
            assertTrue(actual = magicLiterals(source = source.copy(path = path)).isEmpty(), message = path)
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
            assertEquals(
                expected =
                    listOf(
                        "42",
                        "\"<svg/>\"",
                        "60",
                    ),
                actual =
                    magicLiterals(source = source.copy(path = path)).map {
                        it.element.text
                    },
                message = path,
            )
        }
    }

    @Test
    public fun `K-07 leaves catalog and launcher copy inline only at display arguments`() {
        val catalog =
            fixture(
                text = """
                object Catalog {
                    val groups = ExampleGroup(name = "Basics", entries = listOf(
                        SvgExample(title = "Circle", description = "One " + "shape", svg = "<svg/>"),
                    ))
                    val other = ExampleGroup(name = "Flagged", entries = emptyList())
                }
                """,
            )
        assertEquals(
            expected = listOf("\"<svg/>\"", "\"Flagged\""),
            actual = magicLiterals(source = catalog.copy(path = "$SAMPLE_PATH/Catalog.kt")).map { it.element.text },
        )
        val launcher = fixture(text = "fun main() = Window(title = \"VeKTor\", state = state(\"custom-id\"))")
        assertEquals(
            expected =
                listOf(
                    element = "\"custom-id\"",
                ),
            actual =
                magicLiterals(source = launcher.copy(path = DESKTOP_LAUNCHER_PATH)).map {
                    it.element.text
                },
        )
        assertEquals(
            expected = 2,
            actual = magicLiterals(source = launcher.copy(path = "androidApp/src/main/kotlin/Probe.kt")).size,
        )
    }

    @Test
    public fun `K-07 leaves complete catalog markup inline only in SVG payload declarations`() {
        val quotes = "\"\"\""
        val markup = "$quotes<svg><circle/></svg>$quotes"
        val source = fixture(text = "val CIRCLE_SVG = $markup.trimIndent()\nval unrelated = $markup.trimIndent()")
        assertEquals(
            expected =
                listOf(
                    element = markup,
                ),
            actual =
                magicLiterals(source = source.copy(path = "$SAMPLE_PATH/ShapesSvgs.kt")).map {
                    it.element.text
                },
        )
        assertEquals(expected = 2, actual = magicLiterals(source = source.copy(path = "$SAMPLE_PATH/App.kt")).size)
    }

    @Test
    public fun `K-07 leaves the pictured SVG geometry inline but flags operational values in the same scene`() {
        val source =
            fixture(
                text = """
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
            expected = listOf("24f", "\"external-id\"", "13f", "200"),
            actual = magicLiterals(source = source.copy(path = "$SAMPLE_PATH/DemoDocument.kt")).map { it.element.text },
        )
        assertEquals(expected = 12, actual = magicLiterals(source = source).size)
    }

    @Test
    public fun `K-07 leaves formatting and project diagnostic messages inline`() {
        val source =
            fixture(
                text = """
                package com.parsleyj.vektor.conformance
                import com.parsleyj.vektor.document.SvgIssue as Issue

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
            expected = listOf("\"%\"", "\"not a catalog error\"", "\"svg\"", "\"svg\"", "\"url(\$name)\""),
            actual = magicLiterals(source = source).map { it.element.text }.sorted(),
        )
    }

    @Test
    public fun `K-07 exempts generated Kotlin only in its processor`() {
        val source =
            fixture(
                text = """
                fun process(pkg: String) {
                    val scopeImports = listOf("import ${'$'}pkg.Scope")
                    write(header = "@file:kotlin.jvm.JvmName(\"BuildDetachedKt\")\n\n")
                    val threshold = 42
                    val suffix = "configured"
                }
                """,
            )
        assertEquals(
            expected = listOf("\"configured\"", "42"),
            actual =
                magicLiterals(
                    source = source.copy(path = BUILD_TWINS_PROCESSOR_PATH),
                ).map { it.element.text }.sorted(),
        )
        assertEquals(expected = 4, actual = magicLiterals(source = source).size)
    }

    @Test
    public fun `K-07 parser rows name existing parser files`() {
        val rows = File(repository, "vektor-konsist/src/test/kotlin/com/parsleyj/vektor/konsist/ParserLiteralSites.kt")
        val keys =
            parserRowKeys(
                rows =
                    KtPsiFactory(
                        project = sources.first().psi.project,
                        markGenerated = false,
                    ).createFile(text = rows.readText()),
            )
        val stale =
            keys.filterNot { key ->
                val segments = key.split('/')
                segments.indices.any { last ->
                    File(
                        repository,
                        parserKeyPath(fileKey = segments.take(n = last + 1).joinToString(separator = "/")),
                    ).isFile
                }
            }
        assertTrue(actual = keys.isNotEmpty(), message = "no parser row keys found in ${rows.path}")
        assertEquals(
            expected = emptyList(),
            actual = stale,
            message = "parser rows whose key names no file under $PARSER_INTERNAL_PATH or $PARSER_DOMAIN_PATH",
        )
    }

    @Test
    public fun `K-07 exempts spelling at writer name sites but not values or lookups`() {
        val source =
            fixture(
                text = """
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
            expected = listOf("\"custom\"", "\"data-\$key\"", "\"other\"", "\"server\"", "42", "\"svg\""),
            actual =
                magicLiterals(
                    source = source.copy(path = "$CORE_WRITER_PATH/NodeWriting.kt"),
                ).map { it.element.text },
        )
        assertEquals(expected = 8, actual = magicLiterals(source = source).size)
    }

    @Test
    public fun `K-07 exempts only the CSS name field of core style descriptors`() {
        val source =
            fixture(
                text = """
                val fillProp = StyleProp(cssName = "fill", resolvedDefault = "none")
                val label = "fill"
                fun local() { val strokeProp = StyleProp(cssName = "stroke", resolvedDefault = 42) }
                """,
            )
        assertEquals(
            expected = listOf("\"none\"", "\"fill\"", "\"stroke\"", "42"),
            actual = magicLiterals(source = source.copy(path = CORE_STYLE_PROPS_PATH)).map { it.element.text },
        )
        assertEquals(expected = 5, actual = magicLiterals(source = source).size)
    }

    @Test
    public fun `K-07 exempts complete XML delimiters only in the writer append chain`() {
        val source =
            fixture(
                text = """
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
            expected = listOf("\"<>\"", "\"/>\"", "\"</\""),
            actual = magicLiterals(source = source.copy(path = "$CORE_WRITER_PATH/Xml.kt")).map { it.element.text },
        )
        assertEquals(expected = 6, actual = magicLiterals(source = source).size)
    }

    @Test
    public fun `K-07 exempts parser dispatch names only in their declared rows`() {
        val source =
            fixture(
                text = """
                val elementHandlersList = listOf(
                    ElementHandler(name = "svg", label = "root"),
                    decorate(ElementHandler(name = "nested")),
                )
                val otherHandler = ElementHandler(name = "rect")
                """,
            )
        assertEquals(
            expected = listOf("\"root\"", "\"nested\"", "\"rect\""),
            actual =
                magicLiterals(
                    source = source.copy(path = "$PARSER_INTERNAL_PATH/ElementHandlers.kt"),
                ).map {
                    it.element.text
                },
        )
        assertEquals(expected = 4, actual = magicLiterals(source = source).size)
    }

    @Test
    public fun `K-07 exempts parser attribute names and diagnostic messages but not values or lookups`() {
        val source =
            fixture(
                text = """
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
            expected = listOf("\"fallback\"", "\"data-\$key\"", "\"id\"", "\"use\"", "\"href\""),
            actual =
                magicLiterals(
                    source = source.copy(path = "$PARSER_INTERNAL_PATH/ReferenceHandlers.kt"),
                ).map {
                    it.element.text
                },
        )
        assertEquals(expected = 7, actual = magicLiterals(source = source).size)
    }

    @Test
    public fun `K-07 exempts decoder spelling mappings but not comparisons or unrelated branches`() {
        val source =
            fixture(
                text = """
                fun parseSvgLineCap(token: String) = when (token) {
                    "butt" -> LineCap.BUTT
                    "alias" -> LineCap.ROUND
                    else -> if (token == "square") LineCap.SQUARE else null
                }
                """,
            )
        assertEquals(
            expected = listOf("\"alias\"", "\"square\""),
            actual =
                magicLiterals(
                    source = source.copy(path = "$PARSER_INTERNAL_PATH/StrokeCoercion.kt"),
                ).map {
                    it.element.text
                },
        )
        assertEquals(expected = 3, actual = magicLiterals(source = source).size)
    }

    @Test
    public fun `K-07 recognizes rewritten parser names and multiline mappings`() {
        val container = fixture(text = """fun parse(ctx: Context) { ctx.parseContainer(name = "g") {} }""")
        assertEquals(
            expected = emptyList(),
            actual = magicLiterals(source = container.copy(path = "$PARSER_INTERNAL_PATH/ContainerHandlers.kt")),
        )
        val mapping =
            fixture(
                text = """
            fun parseFeColorMatrix(token: String) = when (token) {
                "saturate" -> ColorMatrixType.Saturate(
                    s = read(),
                )
                "alias" -> ColorMatrixType.Saturate(
                    s = read(),
                )
                else -> null
            }
        """,
            )
        assertEquals(
            expected = listOf(element = "\"alias\""),
            actual =
                magicLiterals(source = mapping.copy(path = "$PARSER_INTERNAL_PATH/FilterColorHandlers.kt"))
                    .map { it.element.text },
        )
    }

    @Test
    public fun `K-15 recognizes named boundary calls without allowing changed behavior`() {
        val resolver = """
            package com.parsleyj.vektor.shared.render.outbound.assets
            class ResolverAssetSource {
                fun readOnce(href: String) = try {
                    resolver.resolve(href = href)?.let(block = AssetRead::Found) ?: AssetRead.Missing
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (failure: Exception) {
                    AssetRead.Failed(reason = failure)
                }
            }
        """
        val path = "shared-render/out-assets/src/commonMain/kotlin/com/parsleyj/vektor/shared/render/outbound/assets/AssetBindings.kt"
        assertEquals(expected = emptyList(), actual = broadCatches(text = resolver, path = path))
        assertEquals(
            expected = listOf(element = "Exception"),
            actual =
                broadCatches(
                    text = resolver.replace(oldValue = "throw cancellation", newValue = "throw other"),
                    path = path,
                ),
        )
        val nested = """
            package com.parsleyj.vektor.feature.rasterize.outbound.render
            class VektorNestedSvgParser {
                fun parse(text: String) = try {
                    NestedParse.Parsed(doc = parser(text))
                } catch (failure: Exception) {
                    NestedParse.Unparseable
                }
            }
        """
        val nestedPath =
            "feature-rasterize/out-render/src/commonMain/kotlin/com/parsleyj/vektor/feature/rasterize/outbound/render/" +
                "NestedSvgBindings.kt"
        assertEquals(expected = emptyList(), actual = broadCatches(text = nested, path = nestedPath))
        assertEquals(
            expected = listOf(element = "Exception"),
            actual =
                broadCatches(
                    text = nested.replace(oldValue = "parser(text)", newValue = "parser(other)"),
                    path = nestedPath,
                ),
        )
    }

    @Test
    public fun `K-11 allows same-type data and value arithmetic`() {
        val source =
            fixture(
                text = """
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
        assertEquals(
            expected = listOf("plus", "minus", "unaryPlus"),
            actual =
                customOperators(source = source).map {
                    it.element.text
                },
        )
    }

    @Test
    public fun `K-11 allows invoke on a stateless single-function use-case class`() {
        val source =
            fixture(
                text = """
            internal class LoadThing<T>(private val source: Source<T>) {
                internal suspend operator fun invoke(key: Key): Outcome = source.load(key)
                override fun equals(other: Any?): Boolean = other is LoadThing<*>
                override fun hashCode(): Int = source.hashCode()
                override fun toString(): String = "LoadThing"
                companion object {
                    private const val NAME: String = "LoadThing"
                    private val LABEL: String = NAME
                }
            }
            """,
            )
        assertEquals(expected = emptyList(), actual = customOperators(source = source).map { it.element.text })
    }

    @Test
    public fun `K-11 rejects invoke when the use-case class shape does not hold`() {
        val rejected =
            listOf(
                """
                internal class ExtraFunction(private val source: Source) {
                    internal operator fun invoke(key: Key): Outcome = source.load(key)
                    private fun helper(): Key = key
                }
                """,
                """
                internal class MutableProperty(private val source: Source) {
                    private var count: Int = 0
                    internal operator fun invoke(key: Key): Outcome = source.load(key)
                }
                """,
                """
                internal class LateProperty(private val source: Source) {
                    private lateinit var cached: String
                    internal operator fun invoke(key: Key): Outcome = source.load(key)
                }
                """,
                """
                internal class MutableConstructorProperty(private val source: Source, private var count: Int) {
                    internal operator fun invoke(key: Key): Outcome = source.load(key)
                }
                """,
                """
                internal object ObjectInvoke {
                    internal operator fun invoke(key: Key): Outcome = load(key)
                }
                """,
                """
                internal operator fun Loader.invoke(key: Key): Outcome = load(key)
                """,
                """
                internal class GenericInvoke(private val source: Source) {
                    internal operator fun <T> invoke(value: T): T = value
                }
                """,
                """
                internal open class OpenOwner(private val source: Source) {
                    internal operator fun invoke(key: Key): Outcome = source.load(key)
                }
                """,
                """
                internal abstract class AbstractOwner(private val source: Source) {
                    internal operator fun invoke(key: Key): Outcome = source.load(key)
                }
                """,
                """
                internal sealed class SealedOwner(private val source: Source) {
                    internal operator fun invoke(key: Key): Outcome = source.load(key)
                }
                """,
                """
                internal data class DataOwner(private val source: Source) {
                    internal operator fun invoke(key: Key): Outcome = source.load(key)
                }
                """,
                """
                internal class Outer {
                    internal inner class InnerOwner(private val source: Source) {
                        internal operator fun invoke(key: Key): Outcome = source.load(key)
                    }
                }
                """,
                """
                internal class ComputedProperty(private val source: Source) {
                    private val next: Key get() = source.next()
                    internal operator fun invoke(key: Key): Outcome = source.load(key)
                }
                """,
                """
                internal class ExtensionProperty(private val source: Source) {
                    private val Key.next: Key get() = source.next(this)
                    internal operator fun invoke(key: Key): Outcome = source.load(key)
                }
                """,
                """
                internal class DelegatedProperty(private val source: Source) {
                    private val cache: Cache by lazy { Cache() }
                    internal operator fun invoke(key: Key): Outcome = source.load(key)
                }
                """,
                """
                internal class CompanionFunction(private val source: Source) {
                    internal operator fun invoke(key: Key): Outcome = source.load(key)
                    companion object {
                        internal fun create(): CompanionFunction = CompanionFunction(Source())
                    }
                }
                """,
                """
                internal class CompanionState(private val source: Source) {
                    internal operator fun invoke(key: Key): Outcome = source.load(key)
                    companion object {
                        private var calls: Int = 0
                    }
                }
                """,
                """
                internal class NestedObject(private val source: Source) {
                    internal operator fun invoke(key: Key): Outcome = source.load(key)
                    private object Registry {
                        val entries: List<Key> = emptyList()
                    }
                }
                """,
                """
                internal enum class EnumOwner(private val source: Source) {
                    PRIMARY(Source());
                    internal operator fun invoke(key: Key): Outcome = source.load(key)
                }
                """,
                """
                internal class CompanionCache(private val source: Source) {
                    internal operator fun invoke(key: Key): Outcome = source.load(key)
                    companion object {
                        private val CACHE: MutableMap<Key, Outcome> = mutableMapOf()
                    }
                }
                """,
                """
                private val shared: MutableMap<Key, Outcome> = mutableMapOf()
                internal class CompanionSharedReference(private val source: Source) {
                    internal operator fun invoke(key: Key): Outcome = source.load(key)
                    companion object {
                        private val CACHE: MutableMap<Key, Outcome> = shared
                    }
                }
                """,
                """
                internal class CompanionQualifiedReference(private val source: Source) {
                    internal operator fun invoke(key: Key): Outcome = source.load(key)
                    companion object {
                        private val CACHE: MutableMap<Key, Outcome> = Registry.cache
                    }
                }
                """,
                """
                internal class CompanionSupertype(private val source: Source) {
                    internal operator fun invoke(key: Key): Outcome = source.load(key)
                    companion object : StatefulBase()
                }
                """,
            )
        val accepted =
            rejected.filter { text ->
                customOperators(source = fixture(text = text)).map { it.element.text } !=
                    listOf(element = "invoke")
            }
        assertEquals(expected = emptyList(), actual = accepted.map { it.trimIndent().lines().first() })
    }

    @Test
    public fun `K-13 allows descriptors and exact factories but rejects mutable members and other helpers`() {
        val source =
            fixture(
                text = """
                package com.parsleyj.vektor.document.model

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
        assertEquals(
            expected =
                listOf(
                    "Mutable",
                    "Computed",
                    "Lazy",
                    "mint",
                ),
            actual =
                companionContents(source = source).map {
                    it.element.text
                },
        )
    }

    @Test
    public fun `K-15 accepts the asset failure catch only when it checks the caller is active first`() {
        val accepted =
            """
            package com.parsleyj.vektor.shared.render.outbound.assets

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
        assertEquals(expected = emptyList(), actual = broadCatches(text = accepted))
        assertEquals(
            expected = listOf(element = "Throwable"),
            actual = broadCatches(text = accepted, path = "vektor-core/src/commonMain/kotlin/Probe.kt"),
        )

        val warning = "warn(\"the image failed\")"
        val check = "currentCoroutineContext().ensureActive()\n                        $warning"
        val rejected =
            mapOf(
                "no check" to accepted.replace(oldValue = check, newValue = warning),
                "check after the warning" to
                    accepted.replace(oldValue = check, newValue = "$warning; currentCoroutineContext().ensureActive()"),
                "swallowed Error" to accepted.replace(oldValue = "throw error", newValue = "return null"),
                "no catch for Error" to
                    accepted.replace(
                        oldValue = "catch (error: Error) {\n                        throw error\n                    } ",
                        newValue = "",
                    ),
                "another function" to accepted.replace(oldValue = "fun loadImage", newValue = "fun other"),
                "a warning in the try" to
                    accepted.replace(oldValue = "decoder.decode(bytes)", newValue = "warn(problem)"),
                "an issue in the try" to
                    accepted.replace(oldValue = "decoder.decode(bytes)", newValue = "onIssue(issue)"),
            )
        for (case in rejected) {
            assertTrue(actual = case.value != accepted, message = "${case.key}: the fixture did not change")
            assertEquals(
                expected = listOf(element = "Throwable"),
                actual = broadCatches(text = case.value),
                message = case.key,
            )
        }
    }

    @Test
    public fun `K-13 allows the former enum entries of CssPolicy by exact signature`() {
        val source =
            fixture(
                text = """
                package com.parsleyj.vektor.document

                public class CssPolicy {
                    public companion object {
                        public val None: CssPolicy = CssPolicy()
                        public val Inline: CssPolicy = CssPolicy()
                        public val Other: CssPolicy = CssPolicy()
                        public fun Inline(media: MediaSituation): CssPolicy = CssPolicy()
                        public fun Inline(isDark: Boolean): CssPolicy = CssPolicy()
                    }
                }

                public class Policy {
                    public companion object {
                        public val None: CssPolicy = CssPolicy()
                    }
                }
                """,
            )
        assertEquals(
            expected = listOf("Other", "Inline", "None"),
            actual =
                companionContents(source = source).map {
                    it.element.text
                },
        )
        val variable =
            fixture(
                text = "package com.parsleyj.vektor.document\nclass CssPolicy { companion object { var None: CssPolicy = CssPolicy() } }",
            )
        assertEquals(
            expected = listOf(element = "None"),
            actual = companionContents(source = variable).map { it.element.text },
        )
    }

    @Test
    public fun `K-17 distinguishes ambient randomness from injected randomness`() {
        val source =
            fixture(
                text = """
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
            expected =
                listOf(
                    "nextInt",
                    "Companion",
                    "ticks",
                    "nanoTime",
                    "Monotonic",
                    "now",
                    "random",
                    "shuffled",
                    "random",
                ),
            actual =
                nondeterministicGlobals(
                    source = source,
                ).filter { it.reason == GLOBAL_REFERENCE }.map { it.element.text },
        )
    }

    @Test
    public fun `K-17 flags unseeded random sources but keeps seeded randomness injected`() {
        val source =
            fixture(
                text = """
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
            expected = listOf(UNSHUFFLED_SOURCE, UNSEEDED_SOURCE, SECURE_SOURCE, THREAD_LOCAL_SOURCE),
            actual =
                nondeterministicGlobals(
                    source = source,
                ).filter { it.reason == GLOBAL_REFERENCE }.map { it.element.text },
        )
    }

    @Test
    public fun `K-18 flags tracker references in comments`() {
        val source =
            fixture(
                text = """
            // see issue #12
            /** fixed in #345 */
            // arch-review-2
            // since #184a
            // MSK-7 and gotcha #3 and TXT-4
            fun probe() {}
            """,
            )
        assertEquals(
            expected = listOf("issue #12", "#345", "arch-review", "#184a", "MSK-7", "gotcha #3", "TXT-4"),
            actual = trackerReferences(source = source).map { it.identity },
        )
    }

    @Test
    public fun `K-18 ignores colours entities and fragment ids and skips string literals`() {
        val source =
            fixture(
                text = """
            // colour #fff and fill #222 and #3366cc and #00ff00
            /** escape as &#13; or paint with url(#grad) */
            fun probe(): String = "see issue #12 &#13; url(#a) #fff"
            """,
            )
        assertEquals(expected = emptyList(), actual = trackerReferences(source = source).map { it.identity })
    }

    @Test
    public fun `K-18 flags requirement references in comments and main strings`() {
        val source =
            renderMain(
                text = """
            // AC2/AC3 and R17-R20 AC-4 R3b
            val label = "AC1 + R5 AC-5 R4b #123"
            val other = "R1234 AC1234 prefixR5 R5suffix"
            """,
            )
        assertEquals(
            expected = listOf("AC2", "AC3", "R17", "R20", "AC-4", "R3b", "AC1", "R5", "AC-5", "R4b", "R1234", "AC1234"),
            actual = trackerReferences(source = source).map { it.identity },
        )
        val testSource = source.copy(path = "vektor-render/src/jvmTest/kotlin/Fixture.kt")
        assertEquals(
            expected =
                listOf(
                    "AC2",
                    "AC3",
                    "R17",
                    "R20",
                    "AC-4",
                    "R3b",
                ),
            actual =
                trackerReferences(source = testSource).map {
                    it.identity
                },
        )
    }

    @Test
    public fun `K-19 flags sibling adapters and platform types in role packages`() {
        val inbound =
            fixture(
                text = """
            package com.parsleyj.vektor.render.internal.inbound.gesture
            import com.parsleyj.vektor.render.internal.outbound.skia.SkiaCanvas
            import com.parsleyj.vektor.render.internal.inbound.keyboard.KeyMap
            fun wire() = com.parsleyj.vektor.render.internal.outbound.cache.Cache()
            """,
            )
        val domain =
            fixture(
                text = """
            package com.parsleyj.vektor.render.internal.domain
            import org.koin.core.module.Module
            import androidx.compose.ui.graphics.Canvas
            import com.parsleyj.vektor.render.internal.inbound.gesture.Tap
            """,
            )
        assertEquals(
            expected = listOf("adapter-imports-adapter", "adapter-imports-adapter", "adapter-imports-adapter"),
            actual = rolePackageImports(source = inbound).map { it.reason },
        )
        assertEquals(
            expected = listOf("domain-imports-platform", "domain-imports-platform", "domain-imports-adapter"),
            actual = rolePackageImports(source = domain).map { it.reason },
        )
    }

    @Test
    public fun `K-19 checks role packages without internal`() {
        val sources =
            listOf(
                """
                package com.parsleyj.vektor.shared.render.domain
                import com.parsleyj.vektor.shared.render.outbound.cache.Cache
                import androidx.compose.ui.graphics.Canvas
                """,
                """
                package com.parsleyj.vektor.shared.render.inbound.facade
                import com.parsleyj.vektor.shared.render.outbound.cache.Cache
                import com.parsleyj.vektor.shared.render.domain.Scene
                """,
                """
                package com.parsleyj.vektor.feature.write.domain
                import com.parsleyj.vektor.feature.write.di.Wiring
                """,
            ).map(transform = ::fixture)
        assertEquals(
            expected = listOf("domain-imports-adapter", "domain-imports-platform", "adapter-imports-adapter", "role-imports-di"),
            actual = sources.flatMap(transform = ::rolePackageImports).map { it.reason },
        )
    }

    @Test
    public fun `K-19 allows only another supermodule inbound facade`() {
        val source =
            fixture(
                text = """
                package com.parsleyj.vektor.shared.render.outbound.project
                import com.parsleyj.vektor.shared.project.inbound.facade.VektorPipeline
                import com.parsleyj.vektor.shared.render.inbound.facade.RenderFacade
                import com.parsleyj.vektor.shared.project.inbound.parser.Parser
                import com.parsleyj.vektor.shared.project.outbound.cache.Cache
                """,
            )
        assertEquals(
            expected = listOf("adapter-imports-adapter", "adapter-imports-adapter", "adapter-imports-adapter"),
            actual = rolePackageImports(source = source).map { it.reason },
        )
    }

    @Test
    public fun `K-19 checks legacy test roles but not new layout test roles`() {
        val legacy =
            fixture(
                text = """
                package com.parsleyj.vektor.render.internal.domain
                import androidx.compose.ui.graphics.Canvas
                """,
            ).copy(path = TEST_PROBE)
        val newLayout =
            fixture(
                text = """
                package com.parsleyj.vektor.shared.project.domain
                import com.parsleyj.vektor.shared.project.inbound.facade.VektorPipeline
                import java.io.File
                """,
            ).copy(path = TEST_PROBE)
        assertEquals(expected = listOf("domain-imports-platform"), actual = rolePackageImports(source = legacy).map { it.reason })
        assertEquals(expected = emptyList(), actual = rolePackageImports(source = newLayout))
    }

    @Test
    public fun `K-19 flags role packages that name di`() {
        val sources =
            listOf(
                """
                package com.parsleyj.vektor.render.internal.domain
                import com.parsleyj.vektor.render.internal.di.RenderKoin
                """,
                """
                package com.parsleyj.vektor.render.internal.inbound
                import com.parsleyj.vektor.render.internal.di.svgAwareDecoder
                """,
                """
                package com.parsleyj.vektor.render.internal.outbound.skia
                fun wire() = com.parsleyj.vektor.render.internal.di.RenderKoin.koin
                """,
            ).map(transform = ::fixture)
        assertEquals(
            expected = listOf("role-imports-di", "role-imports-di", "role-imports-di"),
            actual = sources.flatMap(transform = ::rolePackageImports).map { it.reason },
        )
    }

    @Test
    public fun `K-19 lets di name every role, its own module and Koin`() {
        val di =
            renderMain(
                text = """
                package com.parsleyj.vektor.render.internal.di
                import com.parsleyj.vektor.render.TreeRenderer
                import com.parsleyj.vektor.render.internal.domain.ResolveNestedSvg
                import com.parsleyj.vektor.render.internal.inbound.SvgAwareImageDecoder
                import com.parsleyj.vektor.render.internal.outbound.HeadlessTextMeasurement
                import com.parsleyj.vektor.shared.project.inbound.facade.VektorPipeline
                import org.koin.core.Koin
                """,
            )
        assertEquals(
            expected = emptyList(),
            actual =
                rolePackageImports(source = di).map { it.reason } + diImports(source = di).map { it.reason },
        )
    }

    @Test
    public fun `K-19 keeps Koin in di and di behind the facades`() {
        val sources =
            listOf(
                renderMain(text = "package com.parsleyj.vektor.render\nimport org.koin.dsl.module"),
                renderMain(text = "package com.parsleyj.vektor.render\nimport org.koin.*"),
                renderMain(text = "package com.parsleyj.vektor.render\nimport org.koinx.Other"),
                renderMain(text = "package com.parsleyj.vektor.render.internal.domain\nimport org.koin.core.Koin"),
                renderMain(
                    text = "package com.parsleyj.vektor.render.internal\nimport com.parsleyj.vektor.render.internal.di.RenderKoin",
                ),
                renderMain(
                    text = """
                    package com.parsleyj.vektor.render.internal.cache
                    fun wire() = com.parsleyj.vektor.render.internal.di.RenderKoin.koin
                    """,
                ),
            )
        assertEquals(
            expected =
                listOf(
                    "koin-outside-di",
                    "koin-outside-di",
                    "koin-outside-di",
                    "internal-imports-di",
                    "internal-imports-di",
                ),
            actual = sources.flatMap(transform = ::diImports).map { it.reason },
        )
    }

    @Test
    public fun `K-19 accepts facades naming di and Koin in tests`() {
        val sources =
            listOf(
                renderMain(
                    text = "package com.parsleyj.vektor\nimport com.parsleyj.vektor.render.internal.di.RenderKoin",
                ),
                renderMain(
                    text = "package com.parsleyj.vektor.render\nfun wire() = com.parsleyj.vektor.render.internal.di.RenderKoin.koin",
                ),
                fixture(
                    text = "package com.parsleyj.vektor.render\nimport org.koin.dsl.koinApplication",
                ).copy(path = TEST_PROBE),
                fixture(
                    text = "package com.parsleyj.vektor.render.internal\nimport com.parsleyj.vektor.render.internal.di.RenderKoin",
                ).copy(path = TEST_PROBE),
            )
        assertEquals(expected = emptyList(), actual = sources.flatMap(transform = ::diImports).map { it.reason })
    }

    @Test
    public fun `K-19 accepts adapters wired through the domain`() {
        val sources =
            listOf(
                """
                package com.parsleyj.vektor.render.internal.inbound.gesture
                import com.parsleyj.vektor.render.internal.domain.Scene
                import com.parsleyj.vektor.render.internal.inbound.gesture.detail.Velocity
                import androidx.compose.ui.input.pointer.PointerEvent
                """,
                """
                package com.parsleyj.vektor.render.internal.outbound.skia
                import com.parsleyj.vektor.render.internal.domain.Scene
                import org.jetbrains.skia.Canvas
                """,
                """
                package com.parsleyj.vektor.render.internal.domain
                import com.parsleyj.vektor.core.model.SvgDocument
                import kotlinx.coroutines.flow.Flow
                """,
            ).map(transform = ::fixture)
        assertEquals(
            expected = emptyList(),
            actual = sources.flatMap(transform = ::rolePackageImports).map { it.reason },
        )
    }

    @Test
    public fun `K-19 final gate accepts role packages and their subpackages`() {
        val sources =
            listOf(
                "package com.parsleyj.vektor.render.internal.domain",
                "package com.parsleyj.vektor.render.internal.domain.scene",
                "package com.parsleyj.vektor.render.internal.inbound.gesture.detail",
                "package com.parsleyj.vektor.render.internal.outbound",
                "package com.parsleyj.vektor.render.internal.outbound.skia",
                "package com.parsleyj.vektor.render.internal.di",
                "package com.parsleyj.vektor.render.model",
            ).map(transform = ::renderMain)
        assertEquals(
            expected = emptyList(),
            actual = internalPackagesOutsideRoles(sources = sources, libraryModules = setOf(element = RENDER_MODULE)),
        )
    }

    @Test
    public fun `K-19 final gate rejects main code under internal outside the role packages`() {
        val sources =
            listOf(
                renderMain(text = "package com.parsleyj.vektor.render.internal"),
                renderMain(text = "package com.parsleyj.vektor.render.internal.cache"),
                renderMain(text = "package com.parsleyj.vektor.render.internal.domainx"),
                renderMain(text = "package com.parsleyj.vektor.render.internal.cache.lru"),
                renderMain(text = "package com.parsleyj.vektor.render.internal.domain.internal"),
                fixture(text = "package com.parsleyj.vektor.render.internal.tools").copy(path = TEST_PROBE),
                sampleMain(text = "package com.parsleyj.vektor.samples.internal.cache"),
            )
        assertEquals(
            expected =
                listOf(
                    "com.parsleyj.vektor.render.internal",
                    "com.parsleyj.vektor.render.internal.cache",
                    "com.parsleyj.vektor.render.internal.cache.lru",
                    "com.parsleyj.vektor.render.internal.domain.internal",
                    "com.parsleyj.vektor.render.internal.domainx",
                ),
            actual =
                internalPackagesOutsideRoles(
                    sources = sources,
                    libraryModules = setOf(element = RENDER_MODULE),
                ),
        )
    }

    @Test
    public fun `K-19 final gate accepts internal declarations in role packages, public members and test sources`() {
        val sources =
            listOf(
                fixture(text = "package com.parsleyj.vektor.render.internal.domain\ninternal class Scene")
                    .copy(path = "$RENDER_MAIN/internal/domain/Scene.kt"),
                renderMain(
                    text = "package com.parsleyj.vektor.render\npublic class Canvas\nprivate fun helper(): Int = 0\npublic fun draw(): Int = 0",
                ),
                renderMain(
                    text = "package com.parsleyj.vektor.render\npublic class Painter { internal fun stroke(): Int = 0 }",
                ),
                renderMain(
                    text = "package com.parsleyj.vektor.render\npublic class Brush internal constructor(private val width: Int)",
                ),
                fixture(text = "package com.parsleyj.vektor.render\ninternal fun probe()").copy(path = TEST_PROBE),
            )
        assertEquals(
            expected = emptyList(),
            actual =
                internalDeclarationsOutsideRoles(
                    sources = sources,
                    libraryModules = setOf(element = RENDER_MODULE),
                ),
        )
    }

    @Test
    public fun `K-19 final gate rejects internal declarations in public packages`() {
        val sources =
            listOf(
                fixture(
                    text = "package com.parsleyj.vektor.render\ninternal class Hidden\ninternal fun paint(): Int = 0\ninternal val brush: Int = 0\ninternal typealias Ink = Int",
                ).copy(path = "$RENDER_MAIN/Painting.kt"),
                fixture(
                    text =
                        "package com.parsleyj.vektor.render\ninternal object Palette\ninternal interface Layer\n" +
                            "internal fun String.trimmed(): String = this\ninternal const val WIDTH: Int = 1",
                ).copy(path = "$RENDER_MAIN/Shapes.kt"),
                fixture(text = "package com.parsleyj.vektor.core.geometry\ninternal expect fun origin(): Int")
                    .copy(path = "$CORE_MAIN/geometry/Origin.kt"),
                fixture(text = "package com.parsleyj.vektor.render\ninternal actual fun platform(): Int = 0")
                    .copy(path = "$RENDER_MODULE/src/iosMain/kotlin/com/parsleyj/vektor/render/Platform.kt"),
                fixture(text = "package com.parsleyj.vektor.render.internal.cache\ninternal class Cache")
                    .copy(path = "$RENDER_MAIN/internal/cache/Cache.kt"),
                sampleMain(text = "package com.parsleyj.vektor.samples\ninternal class Demo"),
            )
        assertEquals(
            expected =
                listOf(
                    "$CORE_MAIN/geometry/Origin.kt:2 origin",
                    "$RENDER_MAIN/Painting.kt:2 Hidden",
                    "$RENDER_MAIN/Painting.kt:3 paint",
                    "$RENDER_MAIN/Painting.kt:4 brush",
                    "$RENDER_MAIN/Painting.kt:5 Ink",
                    "$RENDER_MAIN/Shapes.kt:2 Palette",
                    "$RENDER_MAIN/Shapes.kt:3 Layer",
                    "$RENDER_MAIN/Shapes.kt:4 trimmed",
                    "$RENDER_MAIN/Shapes.kt:5 WIDTH",
                    "$RENDER_MODULE/src/iosMain/kotlin/com/parsleyj/vektor/render/Platform.kt:2 platform",
                ),
            actual =
                internalDeclarationsOutsideRoles(
                    sources = sources,
                    libraryModules = setOf(RENDER_MODULE, CORE_MODULE),
                ),
        )
    }

    @Test
    public fun `K-19 final gate rejects a library with an API dump outside the scanned modules`() {
        val root = createTempDirectory(prefix = "konsist-libraries").toFile()
        try {
            for (module in listOf("vektor-render", "vektor-zeta", "vektor-extra")) {
                root.resolve(relative = "$module/api").mkdirs()
                root.resolve(relative = "$module/api/$module.api").writeText(text = "")
                root.resolve(relative = "$module/build.gradle.kts").writeText(text = "")
            }
            root.resolve(relative = "tools/api").mkdirs()
            root.resolve(relative = "webApp").mkdirs()
            root.resolve(relative = "webApp/build.gradle.kts").writeText(text = "")
            assertEquals(
                expected = listOf("vektor-extra", "vektor-zeta"),
                actual = unscannedLibraryModules(root = root, scannedModules = listOf(element = "vektor-render")),
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    public fun `K-20 rejects an import or qualified call of another module's internals`() {
        val provider =
            listOf(
                fixture(
                    text = "package com.parsleyj.vektor.shared.parse.internal\npublic class Lexer",
                ).copy(path = "$PARSER_MAIN/internal/Lexer.kt"),
                fixture(
                    text = "package com.parsleyj.vektor.core.internal\npublic const val FRAGMENT_PREFIX: String = \"#\"",
                ).copy(path = "$CORE_MAIN/internal/Fragments.kt"),
            )
        val render =
            fixture(
                text = "package com.parsleyj.vektor.render\nimport com.parsleyj.vektor.shared.parse.internal.Lexer\nfun lex() = Lexer()",
            ).copy(path = "$RENDER_MODULE/src/commonMain/kotlin/Lex.kt")
        val build =
            fixture(
                text = "package com.parsleyj.vektor.build\nfun prefix() = com.parsleyj.vektor.core.internal.FRAGMENT_PREFIX",
            ).copy(path = "$BUILD_MODULE/src/commonMain/kotlin/Prefix.kt")
        val detected = internalUses(consumers = listOf(render, build), providers = provider, friends = emptySet())
        assertEquals(
            expected =
                listOf(
                    "New undeclared edge: $BUILD_MODULE\t$CORE_MODULE\tcommonMain\t-\tcom.parsleyj.vektor.core.internal.FRAGMENT_PREFIX\tinternal",
                    "New undeclared edge: $RENDER_MODULE\t$PARSER_MODULE\tcommonMain\t-\tcom.parsleyj.vektor.shared.parse.internal.Lexer\tinternal",
                ),
            actual = manifestMismatches(access = EdgeAccess.INTERNAL, detected = detected, manifest = emptyList()),
        )
    }

    @Test
    public fun `K-20 rejects a hidden friend grant and the internals it opens`() {
        val script =
            """
            kotlin { sourceSets { commonMain.dependencies { api(project(":vektor-core")) } } }
            tasks.named("compileKotlinJvm") { compilerOptions.freeCompilerArgs.add("-Xfriend-paths=/tmp/core.jar") }
            """
        val edges = scriptEdges(module = PARSER_MODULE, script = gradleScript(text = script))
        assertEquals(
            expected =
                listOf(
                    element = "New undeclared edge: $PARSER_MODULE\t$CORE_MODULE\t-\tcompileKotlinJvm\t-Xfriend-paths\tfriend-grant",
                ),
            actual = manifestMismatches(access = EdgeAccess.FRIEND, detected = edges, manifest = emptyList()),
        )
        val parser =
            fixture(
                text = "package com.parsleyj.vektor.parser\nimport com.parsleyj.vektor.core.model.SvgDocument\nfun find(doc: SvgDocument) = doc.nodeById(\"a\")",
            ).copy(path = "$PARSER_MAIN/Find.kt")
        val opened =
            internalUses(
                consumers = listOf(element = parser),
                providers = listOf(element = coreDocument()),
                friends = friendPairs(edges = edges),
            )
        assertEquals(
            expected =
                setOf(
                    element = "com.parsleyj.vektor.core.model.SvgDocument.nodeById",
                ),
            actual =
                opened
                    .map {
                        it.signature
                    }.toSet(),
        )
    }

    @Test
    public fun `K-20 accepts declared wiring and reports stale rows`() {
        val script = "kotlin { sourceSets { commonMain.dependencies { api(projects.vektorCore) } } }"
        val moduleEdge =
            Edge(
                consumer = BUILD_MODULE,
                provider = CORE_MODULE,
                sourceSet = "commonMain",
                variant = "api",
                signature = NOT_APPLICABLE,
                access = EdgeAccess.MODULE,
            )
        val friendUse =
            Edge(
                consumer = BUILD_MODULE,
                provider = CORE_MODULE,
                sourceSet = "commonMain",
                variant = NOT_APPLICABLE,
                signature = "com.parsleyj.vektor.core.model.SvgDocument.nodeById",
                access = EdgeAccess.INTERNAL,
            )
        val twin =
            Edge(
                consumer = "vektor-build-ksp",
                provider = BUILD_MODULE,
                sourceSet = "main",
                variant = NOT_APPLICABLE,
                signature = "com.parsleyj.vektor.build.DslTwin",
                access = EdgeAccess.STRING,
            )
        val manifest =
            listOf(
                moduleEdge,
                friendUse,
                twin,
            ).map { ManifestRow(edge = it, owner = "O2", reason = "fixture") }
        val build =
            fixture(
                text = "package com.parsleyj.vektor.build\nimport com.parsleyj.vektor.core.model.SvgDocument\nfun find(doc: SvgDocument) = doc.nodeById(\"a\")",
            ).copy(path = "$BUILD_MODULE/src/commonMain/kotlin/Find.kt")
        val friends = setOf(element = FriendPair(consumer = BUILD_MODULE, provider = CORE_MODULE))
        assertEquals(
            expected = emptyList(),
            actual =
                manifestMismatches(
                    access = EdgeAccess.MODULE,
                    detected = scriptEdges(module = BUILD_MODULE, script = gradleScript(text = script)),
                    manifest = manifest,
                ),
        )
        assertEquals(
            expected = emptyList(),
            actual =
                manifestMismatches(
                    access = EdgeAccess.INTERNAL,
                    detected =
                        internalUses(
                            consumers = listOf(element = build),
                            providers = listOf(element = coreDocument()),
                            friends = friends,
                        ),
                    manifest = manifest,
                ),
        )
        assertEquals(
            expected = listOf(element = "Remove stale edge: ${friendUse.key}"),
            actual =
                manifestMismatches(
                    access = EdgeAccess.INTERNAL,
                    detected =
                        internalUses(
                            consumers = listOf(element = build),
                            providers = listOf(element = coreDocument()),
                            friends = emptySet(),
                        ),
                    manifest = manifest,
                ),
        )
        assertEquals(
            expected = listOf(element = "Remove stale edge: ${twin.key}"),
            actual =
                manifestMismatches(
                    access = EdgeAccess.STRING,
                    detected = stringEdges(sources = listOf(element = build)),
                    manifest = manifest,
                ),
        )
    }

    @Test
    public fun `K-20 resolves a friend member through an import alias`() {
        val build =
            fixture(
                text =
                    "package com.parsleyj.vektor.build\nimport com.parsleyj.vektor.core.model.SvgDocument as Doc\n" +
                        "internal fun lookup(d: Doc) = d.nodeById(\"x\")",
            ).copy(path = "$BUILD_MODULE/src/commonMain/kotlin/Lookup.kt")
        val detected =
            internalUses(
                consumers = listOf(element = build),
                providers = listOf(element = coreDocument()),
                friends = setOf(element = FriendPair(consumer = BUILD_MODULE, provider = CORE_MODULE)),
            )
        assertEquals(
            expected =
                listOf(
                    element = "New undeclared edge: $BUILD_MODULE\t$CORE_MODULE\tcommonMain\t-\tcom.parsleyj.vektor.core.model.SvgDocument.nodeById\tinternal",
                ),
            actual = manifestMismatches(access = EdgeAccess.INTERNAL, detected = detected, manifest = emptyList()),
        )
        val unrelated =
            fixture(
                text =
                    "package com.parsleyj.vektor.build\nimport other.model.SvgDocument as Doc\n" +
                        "internal fun lookup(d: Doc) = d.nodeById(\"x\")",
            ).copy(path = "$BUILD_MODULE/src/commonMain/kotlin/Unrelated.kt")
        assertEquals(
            expected = emptySet(),
            actual =
                internalUses(
                    consumers = listOf(element = unrelated),
                    providers = listOf(element = coreDocument()),
                    friends = setOf(element = FriendPair(consumer = BUILD_MODULE, provider = CORE_MODULE)),
                ),
        )
    }

    @Test
    public fun `K-20 reads string edges from the literal content only`() {
        val provider =
            fixture(text = "package com.parsleyj.vektor.build\npublic annotation class DslTwin")
                .copy(path = "$BUILD_MODULE/src/commonMain/kotlin/com/parsleyj/vektor/build/DslTwin.kt")
        val quoted =
            fixture(
                text = "package com.parsleyj.vektor.buildksp\nprivate const val TWIN = \"\"\"\"com.parsleyj.vektor.build.DslTwin\"\"\"\"",
            ).copy(path = "vektor-build-ksp/src/main/kotlin/Quoted.kt")
        val exact =
            fixture(
                text = "package com.parsleyj.vektor.buildksp\nprivate const val TWIN = \"\"\"com.parsleyj.vektor.build.DslTwin\"\"\"",
            ).copy(path = "vektor-build-ksp/src/main/kotlin/Exact.kt")
        assertEquals(expected = emptySet(), actual = stringEdges(sources = listOf(provider, quoted)))
        assertEquals(
            expected =
                setOf(
                    element = "com.parsleyj.vektor.build.DslTwin",
                ),
            actual =
                stringEdges(sources = listOf(provider, exact))
                    .map {
                        it.signature
                    }.toSet(),
        )
    }

    @Test
    public fun `K-20 detects a string edge the manifest does not declare`() {
        val provider =
            fixture(text = "package com.parsleyj.vektor.build\npublic annotation class DslTwin")
                .copy(path = "$BUILD_MODULE/src/commonMain/kotlin/com/parsleyj/vektor/build/DslTwin.kt")
        val processor =
            fixture(
                text = "package com.parsleyj.vektor.buildksp\nprivate const val TWIN = \"com.parsleyj.vektor.build.DslTwin\"",
            ).copy(path = "vektor-build-ksp/src/main/kotlin/Processor.kt")
        assertEquals(
            expected =
                listOf(
                    element = "New undeclared edge: vektor-build-ksp\t$BUILD_MODULE\tmain\t-\tcom.parsleyj.vektor.build.DslTwin\tstring",
                ),
            actual =
                manifestMismatches(
                    access = EdgeAccess.STRING,
                    detected = stringEdges(sources = listOf(provider, processor)),
                    manifest = emptyList(),
                ),
        )
    }

    @Test
    public fun `K-20 reads project dependencies in every ordinary Gradle form`() {
        val script =
            """
            dependencies {
                add("implementation", project(":vektor-core"))
                add("testImplementation", projects.vektorBuild)
                "api"(project(path = ":vektor-parser"))
                compileOnly(testFixtures(project(":vektor-render")))
                runtimeOnly("com.parsleyj:vektor-compose:1.0")
            }
            afterEvaluate { dependencies.add("ksp", project(":vektor-build-ksp")) }
            afterEvaluate { project.dependencies.add("runtimeOnly", project(":vektor-conformance")) }
            val elsewhere = project(":vektor-samples")
            """
        assertEquals(
            expected =
                setOf(
                    "vektor-core main implementation",
                    "vektor-build main testImplementation",
                    "vektor-parser main api",
                    "vektor-render main compileOnly",
                    "vektor-compose main runtimeOnly",
                    "vektor-build-ksp main ksp",
                    "vektor-conformance main runtimeOnly",
                ),
            actual =
                scriptEdges(module = "desktopApp", script = gradleScript(text = script))
                    .map {
                        "${it.provider} ${it.sourceSet} ${it.variant}"
                    }.toSet(),
        )
    }

    @Test
    public fun `K-20 ignores project notations quoted inside unrelated calls`() {
        val script =
            """
            dependencies {
                println("Example: projects.vektorCore")
                logger.info("see (projects.vektorBuild) or (project(\":vektor-parser\"))")
            }
            """
        assertEquals(
            expected = emptySet(),
            actual = scriptEdges(module = "desktopApp", script = gradleScript(text = script)),
        )
    }

    @Test
    public fun `K-20 reads dependency notations from Kotlin syntax, not text`() {
        val script =
            listOf(
                "dependencies {",
                "    implementation(\"com.parsleyj:vektor-core:${'$'}{providers.gradleProperty(\"version\").get()}\")",
                "    println(\"\\\"\"); implementation(projects.vektorBuild)",
                "    println(\"\"\"",
                "        implementation(projects.vektorParser)",
                "    \"\"\")",
                "    implementation(project(\":vektor-\" + \"render\"))",
                "}",
            ).joinToString(separator = "\n")
        assertEquals(
            expected = setOf("vektor-core main implementation", "vektor-build main implementation"),
            actual =
                scriptEdges(module = "desktopApp", script = gradleScript(text = script))
                    .map {
                        "${it.provider} ${it.sourceSet} ${it.variant}"
                    }.toSet(),
        )
    }

    @Test
    fun `K-20 reads accessor and receiver names around comments`() {
        val script =
            """
            dependencies { implementation(projects./*core*/vektorCore) }
            kotlin { sourceSets { jvmTest/*set*/.dependencies { "implementation"(projects /* build */ . vektorBuild) } } }
            project./*receiver*/dependencies.add("api", projects.vektorRender)
            (project).dependencies.add("implementation", projects.vektorConformance)
            """
        assertEquals(
            expected =
                setOf(
                    "vektor-core main implementation",
                    "vektor-build jvmTest implementation",
                    "vektor-render main api",
                    "vektor-conformance main implementation",
                ),
            actual =
                scriptEdges(module = "desktopApp", script = gradleScript(text = script))
                    .map {
                        "${it.provider} ${it.sourceSet} ${it.variant}"
                    }.toSet(),
        )
    }

    private fun coreDocument(): Source =
        fixture(
            text = "package com.parsleyj.vektor.core.model\npublic class SvgDocument { internal fun nodeById(id: String): Int = 0 }",
        ).copy(path = "$CORE_MAIN/model/SvgDocument.kt")
}

internal data class Source(
    internal val path: String,
    internal val psi: KtFile,
) {
    internal val isTestSource: Boolean
        get() =
            isTestSourceSet(
                name =
                    path
                        .substringAfter(
                            delimiter = "/src/",
                            missingDelimiterValue = "",
                        ).substringBefore(delimiter = '/'),
            )
}

internal data class Finding(
    internal val element: PsiElement,
    internal val reason: String,
    internal val identity: String = tokens(element = element),
)

internal val repository: File = File(requiredProperty(name = "user.dir"))
private val productionModules: Set<String> = requiredProperty(name = "konsist.productionModules").split(',').toSet()

private fun requiredProperty(name: String): String =
    requireNotNull(value = System.getProperty(name)) {
        "Missing system property: $name"
    }

private fun isTestSourceSet(name: String): Boolean =
    name == "test" || name.endsWith(suffix = "Test") || name == "testFixtures"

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
                    root.resolve(relative = "$module/src").listFiles().orEmpty().filter {
                        it.isDirectory &&
                            (it.name == "main" || it.name.endsWith(suffix = "Main") || isTestSourceSet(name = it.name))
                    }
                val files =
                    sourceSets.flatMap { dir ->
                        dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
                    }
                assertTrue(actual = files.isNotEmpty(), message = "No Kotlin sources found for $module")
                files.map { it.relativeTo(base = root).invariantSeparatorsPath }
            }.toSet()
    val konsistPaths =
        paths.mapTo(destination = mutableSetOf()) {
            root.resolve(relative = it).relativeTo(base = repository).invariantSeparatorsPath
        }
    val sources =
        Konsist.scopeFromFiles(paths = konsistPaths).files.map { file ->
            val absolutePath = repository.resolve(relative = file.path)
            Source(
                path = absolutePath.relativeTo(base = root).invariantSeparatorsPath,
                psi = (file as KoFileDeclarationCore).ktFile,
            )
        }
    assertEquals(
        expected = paths,
        actual =
            sources
                .map {
                    it.path
                }.toSet(),
        message = "Konsist scope differs from discovered Kotlin sources",
    )
    sources.forEach { source ->
        val errors = source.psi.collectDescendantsOfType<PsiErrorElement>()
        assertTrue(
            actual = errors.isEmpty(),
            message = "Could not parse ${source.path}: ${errors.map { it.errorDescription }}",
        )
    }
    return sources.sortedBy { it.path }
}

internal val scannedModules: List<String> by lazy { requiredProperty(name = "konsist.modules").split(',') }

internal val sources: List<Source> by lazy { loadSources(root = repository, modules = scannedModules) }

// The modules that ship an API dump: ADR-0035 governs library areas, not application, harness or tooling modules.
internal val libraryModules: Set<String> by lazy { apiDumpModules(sources = sources, root = repository) }

private val edgeManifest: List<ManifestRow> by lazy {
    parseEdgeManifest(lines = repository.resolve(relative = EDGE_MANIFEST_PATH).readLines())
}

private val buildScriptEdges: Set<Edge> by lazy {
    scannedModules
        .flatMap { module ->
            val script: File = repository.resolve(relative = "$module/build.gradle.kts")
            if (script.isFile) {
                scriptEdges(module = module, script = gradleScript(text = script.readText()))
            } else {
                emptySet()
            }
        }.toSet()
}

private fun verifyEdges(
    access: EdgeAccess,
    detected: Set<Edge>,
) {
    val mismatches = manifestMismatches(access = access, detected = detected, manifest = edgeManifest)
    assertTrue(
        actual = mismatches.isEmpty(),
        message = "$EDGE_MANIFEST_PATH ${access.label} mismatch; add or remove rows by hand:\n${mismatches.joinToString(
            separator = "\n",
        )}",
    )
}

private fun gradleScript(text: String): KtFile {
    val script =
        KtPsiFactory(
            project = sources.first().psi.project,
            markGenerated = false,
        ).createFile(fileName = "build.gradle.kts", text = text.trimIndent())
    val errors = script.collectDescendantsOfType<PsiErrorElement>()
    assertTrue(
        actual = errors.isEmpty(),
        message = "Could not parse build script: ${errors.map { it.errorDescription }}\n$text",
    )
    return script
}

private fun fixture(text: String): Source =
    Source(
        path = "fixture.kt",
        psi =
            KtPsiFactory(
                project = sources.first().psi.project,
                markGenerated = false,
            ).createFile(text = text.trimIndent()),
    )

private fun renderMain(text: String): Source = fixture(text = text).copy(path = "$RENDER_MAIN/Fixture.kt")

private fun sampleMain(text: String): Source =
    fixture(text = text).copy(path = "$SAMPLES_MODULE/src/commonMain/kotlin/Fixture.kt")

private fun broadCatches(
    text: String,
    path: String = ASSET_LOADING_PATH,
): List<String> =
    exceptionHandlers(source = fixture(text = text).copy(path = path))
        .filter {
            it.reason == "broad-catch"
        }.map { it.identity }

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
                    val base = "${source.path}:${declarationKey(
                        element = finding.element,
                    )}:${finding.reason}@${digest(text = finding.identity)}"
                    val occurrence = counts.getOrDefault(key = base, defaultValue = 0) + 1
                    counts[base] = occurrence
                    val line =
                        source.psi.text
                            .take(n = finding.element.textOffset)
                            .count { it == '\n' } + 1
                    "$base#$occurrence" to line
                }
            }.toMap()
    val productionFindings = findings.filterKeys { isProductionMainPath(path = it.substringBefore(delimiter = ':')) }
    if (productionFindings.isNotEmpty()) {
        kotlin.test.fail(
            message = "$rule findings in production main sources cannot be baselined:\n${productionFindings.entries.joinToString(
                separator = "\n",
            )}",
        )
    }
    if (requiredProperty(name = "konsist.update").toBoolean()) {
        if (findings.isNotEmpty() || baseline.exists()) {
            baseline.parentFile.mkdirs()
            baseline.writeText(text = findings.keys.sorted().joinToString(separator = "") { "$it\n" })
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
    assertEquals(
        expected = expected.sorted(),
        actual = lines,
        message = "$rule baseline must be sorted with no duplicate keys",
    )
    val added = findings.keys - expected
    val stale = expected - findings.keys
    assertTrue(
        actual = added.isEmpty() && stale.isEmpty(),
        message =
            buildString {
                appendLine(value = "$rule baseline mismatch (${added.size} new; ${stale.size} stale)")
                added.sorted().forEach { appendLine(value = "New at line ${findings[it]}: $it") }
                stale.sorted().forEach { appendLine(value = "Remove stale entry: $it") }
            },
    )
}

private fun isProductionMainPath(path: String): Boolean =
    path.substringBefore(delimiter = '/') in productionModules &&
        !isTestSourceSet(name = path.substringAfter(delimiter = "/src/").substringBefore(delimiter = '/'))

internal fun tokens(element: PsiElement): String =
    when {
        element is PsiWhiteSpace || element is PsiComment -> ""

        element.firstChild == null -> element.text

        else ->
            generateSequence(seed = element.firstChild) {
                it.nextSibling
            }.joinToString(separator = "\u0000", transform = ::tokens)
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
                val params =
                    declaration.valueParameters.joinToString(
                        separator = ",",
                    ) { it.typeReference?.text.orEmpty() }
                "$receiver$name($params)"
            } else {
                name
            }
        }.toList()
        .asReversed()
        .joinToString(separator = "/")
        .replace(regex = Regex(pattern = "\\s+"), replacement = "")
        .ifEmpty { "<file>" }

private fun digest(text: String): String =
    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()), 0, 8)
