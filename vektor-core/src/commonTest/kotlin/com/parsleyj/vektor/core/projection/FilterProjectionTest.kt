package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Projection contracts for `<filter>` / `filter="url(#id)"` (subset:
 * feGaussianBlur / feDropShadow).
 *
 * Container and leaf elements referencing a defined filter
 * project to a [Renderable.Container] whose [Container.effect] is the
 * expected [RenderEffectSpec.Blur] or [RenderEffectSpec.DropShadow].
 *
 * Fixtures use the [Build.document] DSL with [ContainerScope.filter] —
 * the same idiom as [ClipResolutionTest]. Projection runs via
 * [BasicShapesProjectGeometry] (headless, no Koin).
 */
class FilterProjectionTest {
    private val pg = BasicShapesProjectGeometry()

    /** @covers SVG11.15.3.03 */
    @Test
    fun `filter element emits no direct renderables`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    filter(
                        id = "f",
                        primitives =
                            persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 3f)),
                    )
                    circle(cx = 10f, cy = 10f, r = 5f)
                }
            }
        val kids = children(doc = doc)
        assertEquals(expected = 1, actual = kids.size, message = "the filter is definitional; only the circle renders")
        assertIs<PathLike>(value = kids.single())
    }

    @Test
    fun `turbulence octaves past the ones that change the picture are capped`() {
        val authored = listOf(-1, 3, 20, 64, 1_000_000)
        assertEquals(expected = listOf(0, 3, 20, 20, 20), actual = authored.map(transform = ::loweredOctaves))
    }

    // ---- definitional skip ---------------------------------------------------

    @Test
    fun `g with blur filter projects to a Container with a Blur effect`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    filter(
                        id = "f",
                        primitives =
                            persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 3f)),
                    )
                    g(style = Style(filter = FilterValue.Ref(id = "f"))) {
                        circle(cx = 10f, cy = 10f, r = 5f)
                    }
                }
            }
        val kids = children(doc = doc)
        assertEquals(expected = 1, actual = kids.size, message = "one filtered group renders")
        val group = assertIs<Container>(value = kids.single())
        val effect =
            assertNotNull(actual = group.effect, message = "effect must be non-null for a filtered <g>")
        val blur = assertIs<RenderEffectSpec.Blur>(value = effect.singleOp)
        // sigma is passed through unchanged (stdDeviation == radius per the plan §4)
        assertEquals(expected = 3f, actual = blur.radius, message = "blur radius must equal stdDeviation")
    }

    // ---- Container carries the blur effect ------------------------------

    @Test
    fun `g without filter has null effect`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g {
                        circle(cx = 10f, cy = 10f, r = 5f)
                    }
                }
            }
        val kids = children(doc = doc)
        val group = assertIs<Container>(value = kids.single())
        assertNull(actual = group.effect, message = "no filter on the <g> means effect must be null")
    }

    @Test
    fun `g with drop-shadow filter projects to a Container with a DropShadow effect`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    filter(
                        id = "shadow",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.DropShadow(
                                    dx = 4f,
                                    dy = 4f,
                                    stdDeviation = 2f,
                                    floodColor = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f),
                                    floodOpacity = 0.8f,
                                ),
                            ),
                    )
                    g(style = Style(filter = FilterValue.Ref(id = "shadow"))) {
                        rect(x = 0f, y = 0f, width = 20f, height = 20f)
                    }
                }
            }
        val group = assertIs<Container>(value = children(doc = doc).single())
        val effect =
            assertNotNull(actual = group.effect, message = "effect must be non-null for a filtered <g>")
        val shadow = assertIs<RenderEffectSpec.DropShadow>(value = effect.singleOp)
        assertEquals(expected = 4f, actual = shadow.dx)
        assertEquals(expected = 4f, actual = shadow.dy)
        assertEquals(expected = 2f, actual = shadow.radius, message = "radius == stdDeviation")
        // floodColor pre-multiplied by floodOpacity: alpha = 1f * 0.8f = 0.8f
        assertEquals(expected = 0.8f, actual = shadow.color.a, absoluteTolerance = 0.01f)
    }

    // ---- Container carries the drop-shadow effect ----------------------

    /** @covers SVG11.15.4.01 */
    @Test
    fun `filtered leaf rect wraps in a Container carrying the Blur effect`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    filter(
                        id = "f",
                        primitives =
                            persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 5f)),
                    )
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 10f,
                        height = 10f,
                        style = Style(filter = FilterValue.Ref(id = "f")),
                    )
                }
            }
        // The root svg projects to a Container; its child must be
        // a wrapping Container (not a PathLike) carrying the effect.
        val rootContainer = assertIs<Container>(value = pg.projectUnculled(doc = doc, onIssue = NoopIssueSink).single())
        val wrapperOrLeaf = rootContainer.children.single()
        val wrapper =
            assertIs<Container>(
                value = wrapperOrLeaf,
                message = "a filtered leaf must project to a wrapping Container",
            )
        val effect = assertNotNull(actual = wrapper.effect, message = "wrapper Container must carry the Blur effect")
        assertIs<RenderEffectSpec.Blur>(value = effect.singleOp)
        // The wrapper encloses exactly one PathLike.
        assertEquals(
            expected = 1,
            actual = wrapper.children.size,
            message = "the wrapper Container must hold exactly one child (the PathLike)",
        )
        assertIs<PathLike>(value = wrapper.children.single())
    }

    // ---- Filtered leaf wraps in a Container ---------------------------------

    @Test
    fun `unresolvable filter ref leaves effect null and reports an issue`() {
        val issues = mutableListOf<SvgIssue>()
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(style = Style(filter = FilterValue.Ref(id = "missing"))) {
                        circle(cx = 5f, cy = 5f, r = 3f)
                    }
                }
            }
        val root =
            assertIs<Container>(
                value = pg.projectUnculled(doc = doc) { issues += it }.single(),
            )
        val group = assertIs<Container>(value = root.children.single())
        assertNull(
            actual = group.effect,
            message = "unresolvable filter ref must leave effect null (lenient runtime)",
        )
        assertTrue(
            actual = issues.isNotEmpty(),
            message = "an unresolvable filter ref must record at least one issue",
        )
    }

    // ---- Lenient runtime: unresolvable filter ref ---------------------------

    @Test
    fun `child element does not inherit parent filter`() {
        val cascade = InheritingCascadeStyle()
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(style = Style(filter = FilterValue.Ref(id = "f"))) {
                        circle(cx = 5f, cy = 5f, r = 3f)
                    }
                }
            }
        val cascaded = cascade(doc = doc, onIssue = NoopIssueSink)
        val gNode = assertIs<SvgG>(value = cascaded.root.children.single())
        assertEquals(
            expected = FilterValue.Ref(id = "f"),
            actual = gNode.style.filter,
            message = "the g's own filter is preserved",
        )
        val child = assertIs<SvgCircle>(value = gNode.children.single())
        assertNull(
            actual = child.style.filter,
            message = "filter is non-inherited; the child circle must have null filter after cascade",
        )
    }

    // ---- filter does not inherit --------------------------------------------

    /** The octave count that reaches the renderer for a `<feTurbulence>` of [octaves]. */
    private fun loweredOctaves(octaves: Int): Int {
        val turbulence =
            FilterPrimitive.Turbulence(
                baseFrequencyX = 0.05f,
                baseFrequencyY = 0.05f,
                numOctaves = octaves,
                seed = 0f,
                stitchTiles = false,
                fractalNoise = false,
            )
        val doc =
            Build.document {
                svg(viewBox = null) {
                    filter(id = "f", primitives = persistentListOf(turbulence))
                    circle(cx = 5f, cy = 5f, r = 3f, style = Style(filter = FilterValue.Ref(id = "f")))
                }
            }
        val graph = assertIs<Container>(value = children(doc = doc).single()).effect.let(block = ::assertNotNull)
        return assertIs<RenderEffectSpec.Turbulence>(value = graph.nodes.single().op).numOctaves
    }

    /** Project [doc] and return the single root [Container]'s direct children. */
    private fun children(doc: SvgDocument): List<Renderable> {
        val root = assertIs<Container>(value = pg.projectUnculled(doc = doc, onIssue = NoopIssueSink).single())
        return root.children
    }
}

/**
 * Convenience: run [pg] with no viewport (no cull) while collecting issues.
 * The trailing-lambda call sites convert to [IssueSink] (a fun interface).
 */
private fun BasicShapesProjectGeometry.projectUnculled(
    doc: SvgDocument,
    onIssue: IssueSink,
): List<Renderable> = this(doc = doc, viewport = null, onIssue = onIssue)

private fun assertEquals(
    expected: Float,
    actual: Float,
    absoluteTolerance: Float,
    message: String? = null,
) {
    val diff = kotlin.math.abs(x = expected - actual)
    assertTrue(
        actual = diff <= absoluteTolerance,
        message = message ?: "expected $actual to be within $absoluteTolerance of $expected (diff=$diff)",
    )
}
