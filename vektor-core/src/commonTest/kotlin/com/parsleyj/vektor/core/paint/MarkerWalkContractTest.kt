package com.parsleyj.vektor.core.paint

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.ContainerScope
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.radialGradient
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.core.loadAssets
import com.parsleyj.vektor.document.model.GradientUnits
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgGraphic
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgRadialGradient
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.internal.domain.PaintProjection
import com.parsleyj.vektor.core.projection.internal.domain.ReferenceResolution
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Characterization tests pinning the **marker-branch contract** of the
 * three `when (node)` walks slated for the issue-25 collapse:
 * the paint-server target dispatch behind [PaintProjection.projectPaint]
 * (Site B), its internal `mergeChain` href walk (Site C), and
 * [loadAssets]'s document walk (Site A).
 *
 * These are deliberately category-representative: at least one gradient
 * leaf, the image leaf, a container, a non-image graphic leaf, and a
 * `<use>` appear across the suite, so a regression in any collapsed arm
 * (gradient marker, container marker, or the explicit graphic-leaf tail)
 * trips a test.
 *
 * **Characterization:** every assertion describes behaviour the *current*
 * (pre-refactor) code already produces, so the whole suite is GREEN on
 * HEAD. After the marker collapse it must stay GREEN byte-for-byte — that
 * is the refactor's safety net. A RED here on HEAD means an assertion is
 * wrong and must be fixed before the green phase.
 */
class MarkerWalkContractTest {
    private val red = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)
    private val blue = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f)
    private val black = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)

    /** An 8x8 PNG data URI (top half red, bottom half blue). */
    private val pngDataUri =
        "data:image/png;base64," +
            "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAF0lEQVR4nGP4z8" +
            "CAFWEXJU+CqoZhlwAA6TA/wcv07EsAAAAASUVORK5CYII="

    @Test
    fun `resolvePaintServer resolves a linearGradient target`() {
        // Pins the gradient-marker arm reaching the Linear branch: a plain
        // linearGradient target lowers to a Linear with its two stops, no
        // issues.
        val d =
            doc {
                linearGradient(id = "g") {
                    stop(offset = 0f, color = red)
                    stop(offset = 1f, color = blue)
                }
            }
        val (paint, issues) = resolve(doc = d)
        assertTrue(actual = issues.isEmpty(), message = "clean resolution reports nothing; got $issues")
        val g = assertIs<ResolvedPaint.Linear>(value = paint)
        assertEquals(expected = listOf(0f, 1f), actual = g.stops.map { it.offset })
        assertEquals(expected = red, actual = g.stops[0].color)
        assertEquals(expected = blue, actual = g.stops[1].color)
    }

    // ---- Site B: paint-server target dispatch -----------------------------------

    @Test
    fun `resolvePaintServer resolves a radialGradient target`() {
        // Confirms the same gradient-marker arm serves BOTH gradient leaves:
        // a radialGradient target lowers to a Radial, no issues.
        val d =
            doc {
                radialGradient(id = "g") {
                    stop(offset = 0f, color = red)
                    stop(offset = 1f, color = blue)
                }
            }
        val (paint, issues) = resolve(doc = d)
        assertTrue(actual = issues.isEmpty(), message = "clean resolution reports nothing; got $issues")
        val g = assertIs<ResolvedPaint.Radial>(value = paint)
        assertEquals(expected = listOf(0f, 1f), actual = g.stops.map { it.offset })
    }

    @Test
    fun `resolvePaintServer warns and paints None for a container target`() {
        // Pins the container-marker residual arm: a url(#id) pointing at a
        // <g> is not a paint server -> None + exactly one Warning naming the
        // unsupported-target reason.
        val d =
            doc {
                g(id = "g") {
                    rect(x = 0f, y = 0f, width = 1f, height = 1f)
                }
            }
        val (paint, issues) = resolve(doc = d)
        assertEquals(expected = ResolvedPaint.None, actual = paint)
        val issue = issues.single()
        assertEquals(expected = Severity.Warning, actual = issue.severity)
        assertTrue(
            actual = "does not reference a supported paint server" in issue.message,
            message = "names the unsupported-target reason; got ${issue.message}",
        )
    }

    @Test
    fun `resolvePaintServer warns and paints None for a shape target`() {
        // Pins the explicit graphic-leaf residual tail: a url(#id) pointing
        // at a <rect> (a non-image SvgGraphic leaf, NOT covered by any
        // marker) still warns and paints None.
        val d = doc { rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "g") }
        val (paint, issues) = resolve(doc = d)
        assertEquals(expected = ResolvedPaint.None, actual = paint)
        val issue = issues.single()
        assertEquals(expected = Severity.Warning, actual = issue.severity)
        assertTrue(
            actual = "does not reference a supported paint server" in issue.message,
            message = "names the unsupported-target reason; got ${issue.message}",
        )
    }

    @Test
    fun `resolvePaintServer warns and paints None for a missing id`() {
        // Pins the `null ->` arm (untouched by the marker collapse): an
        // unresolved reference -> None + one Warning naming the unresolved
        // reference.
        val d = doc { }
        val (paint, issues) = resolve(doc = d, refId = "nope")
        assertEquals(expected = ResolvedPaint.None, actual = paint)
        val issue = issues.single()
        assertEquals(expected = Severity.Warning, actual = issue.severity)
        assertTrue(
            actual = "unresolved paint reference" in issue.message,
            message = "names the unresolved reference; got ${issue.message}",
        )
    }

    @Test
    fun `mergeChain inherits stops across a linear-to-linear href chain`() {
        // Drives mergeChain's kept-split SvgLinearGradient arm plus the
        // chain follow: the stopless `g` borrows base's two stops.
        val d =
            doc {
                linearGradient(id = "base") {
                    stop(offset = 0f, color = red)
                    stop(offset = 1f, color = blue)
                }
                linearGradient(id = "g", href = "base")
            }
        val g = assertIs<ResolvedPaint.Linear>(value = resolve(doc = d).first)
        assertEquals(
            expected = listOf(0f, 1f),
            actual = g.stops.map { it.offset },
            message = "stops borrowed from base",
        )
        assertEquals(expected = red, actual = g.stops[0].color)
        assertEquals(expected = blue, actual = g.stops[1].color)
    }

    // ---- Site C: mergeChain href walk -------------------------------------------

    @Test
    fun `mergeChain reads radial geometry on a radial-to-radial href chain`() {
        // Drives mergeChain's kept-split SvgRadialGradient arm: the stopless
        // `g` inherits base's center/radius (read via the radial-only cx/cy/r
        // fields) in user space.
        val d =
            doc {
                radialGradient(
                    id = "base",
                    cx = Length(value = 120f, unit = LengthUnit.USER),
                    cy = Length(value = 40f, unit = LengthUnit.USER),
                    r = Length(value = 30f, unit = LengthUnit.USER),
                    gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                ) {
                    stop(offset = 0f, color = red)
                    stop(offset = 1f, color = blue)
                }
                radialGradient(id = "g", href = "base")
            }
        val g = assertIs<ResolvedPaint.Radial>(value = resolve(doc = d).first)
        assertEquals(
            expected = Point(x = 120f, y = 40f),
            actual = g.center,
            message = "center inherited from the radial base",
        )
        assertEquals(expected = 30f, actual = g.radius, message = "radius inherited from the radial base")
    }

    @Test
    fun `mergeChain terminates when an href points at a non-gradient node`() {
        // Pins the collapsed residual tail in mergeChain: an href landing on
        // a <rect> hits the container/graphic-leaf arm, sets nextHref = null,
        // and the walk stops without throwing. `g` carries no stops itself,
        // so the empty-stop template resolves to None (no recursion, no
        // crash).
        val d =
            doc {
                rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "box")
                linearGradient(id = "g", href = "box")
            }
        val (paint, _) = resolve(doc = d)
        assertEquals(
            expected = ResolvedPaint.None,
            actual = paint,
            message = "chain terminates at the rect; no stops -> None",
        )
    }

    @Test
    fun `loadAssets resolves the SvgImage leaf and leaves other nodes untouched`() =
        runTest {
            // Pins Site A: the SvgImage arm fires (image -> Resolved) while the
            // container / gradient / graphic-leaf residual arms are pure no-ops
            // (the circle, the wrapped rect, the <g>, and the gradient keep
            // their identity and type).
            lateinit var circle: SvgCircle
            lateinit var group: SvgG
            lateinit var image: SvgImage
            lateinit var gradient: SvgLinearGradient
            val d =
                doc {
                    circle = circle(cx = 5f, cy = 5f, r = 3f)
                    image = image(href = pngDataUri, x = 1f, y = 2f, width = 10f, height = 10f)
                    group = g { rect(x = 0f, y = 0f, width = 4f, height = 4f) }
                    gradient =
                        linearGradient(id = "lg") {
                            stop(offset = 0f, color = red)
                            stop(offset = 1f, color = blue)
                        }
                }

            val out = loadAssets(doc = d, resolver = DataUriAssetResolver(), decoder = stubDecoder())

            val children = out.root.children
            assertEquals(expected = 4, actual = children.size, message = "node count is preserved")

            val outImage = assertIs<SvgImage>(value = children[1])
            assertEquals(expected = image.nodeId, actual = outImage.nodeId, message = "the image keeps its identity")
            assertIs<ImageRef.Resolved>(value = outImage.href)

            val outCircle = assertIs<SvgCircle>(value = children[0])
            assertEquals(expected = circle.nodeId, actual = outCircle.nodeId, message = "the circle is untouched")

            val outGroup = assertIs<SvgG>(value = children[2])
            assertEquals(expected = group.nodeId, actual = outGroup.nodeId, message = "the container is untouched")
            assertIs<SvgRect>(value = outGroup.children.single())

            val outGradient = assertIs<SvgLinearGradient>(value = children[3])
            assertEquals(expected = gradient.nodeId, actual = outGradient.nodeId, message = "the gradient is untouched")
            assertEquals(
                expected = 2,
                actual = outGradient.stops.size,
                message = "the gradient still carries its stops",
            )
        }

    // ---- Site A: loadAssets document walk ---------------------------------------

    @Test
    fun `loadAssets is a no-op for a document with no images regardless of node mix`() =
        runTest {
            // Pins that every residual arm in Site A is a true Unit no-op: a
            // doc mixing a container, several shapes, a <use>, and a gradient
            // but NO <image> returns reference-equal (no stray mutation).
            val d =
                doc {
                    g {
                        rect(x = 0f, y = 0f, width = 4f, height = 4f, id = "box")
                        circle(cx = 1f, cy = 1f, r = 1f)
                    }
                    use(href = "box", x = 10f, y = 10f)
                    linearGradient(id = "lg") {
                        stop(offset = 0f, color = red)
                        stop(offset = 1f, color = blue)
                    }
                }
            assertSame(
                expected = d,
                actual = loadAssets(doc = d, resolver = DataUriAssetResolver(), decoder = stubDecoder()),
                message = "no <image> -> structural-sharing contract returns the same document",
            )
        }

    /** Decoder stub: reports a fixed size for any byte payload. */
    private class StubKey : ImageRef.CustomKey

    /** A 200x100 viewBox doc holding the declared [block]. */
    private fun doc(block: context(ContainerScope) () -> Unit): SvgDocument =
        Build.document {
            svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) { block() }
        }

    private fun resolve(
        doc: SvgDocument,
        refId: String = "g",
        bounds: Rect = Rect(x = 10f, y = 20f, width = 40f, height = 30f),
    ): Pair<ResolvedPaint, List<SvgIssue>> {
        val issues = mutableListOf<SvgIssue>()
        val paint =
            PaintProjection.projectPaint(
                paint = Paint.Ref(id = refId),
                currentColor = black,
                alpha = 1f,
                bounds = bounds,
                references = ReferenceResolution(doc = doc, visited = emptySet(), onIssue = { issues += it }),
            )
        return paint to issues
    }

    private fun stubDecoder(
        width: Int = 8,
        height: Int = 8,
    ) = object : ImageDecoder {
        override suspend fun decode(bytes: ByteArray): DecodedImage? =
            DecodedImage(width = width, height = height, key = StubKey())
    }
}
