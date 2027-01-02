package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.document
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.shared.render.assembly.loadAssets
import com.parsleyj.vektor.core.projection.SlotSplice
import com.parsleyj.vektor.core.projection.SpliceAnchor
import com.parsleyj.vektor.core.projection.spliceSlots
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.viewBoxFit
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.infra.draw.assembly.DefaultImageDecoder
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.Paint as ComposePaint
import com.parsleyj.vektor.document.geometry.Size as CoreSize
import com.parsleyj.vektor.document.paint.Color as VektorColor

/**
 * Pins for the `PreparedSvg` seam. The seam bundles the
 * document-stable prepare prefix (`loadAssets` + `renderTree`) and exposes a
 * caller-driven `draw`/`canvasTree` so the Compose `Vektor` adapter (and, in a
 * follow-up, the headless `rasterize`) name ONE type instead of the four
 * cross-module pipeline stages.
 *
 * These tests live in `:feature-rasterize`'s `jvmTest` so the `internal`-ctor
 * [PreparedSvg] and the suspend [VektorRasterizer.prepareSvg] / synchronous [VektorRasterizer.prepareSvgUnloaded]
 * factories are visible without any Compose runtime.
 */
class PreparedSvgTest {
    // ---- fixtures -----------------------------------------------------------

    private val green = VektorColor.Resolved(r = 0f, g = 1f, b = 0f, a = 1f)

    @Test
    fun `prepareSvg produces the non-empty viewBox-space projection of the document`() {
        val doc = greenCircleDoc()

        val prepared = runBlocking { VektorRasterizer.prepareSvg(document = doc, resolver = DataUriAssetResolver()) }

        // The seam's tree must be the SAME viewBox-space projection the
        // hand-assembled `loadAssets → renderTree` chain produces today — the
        // explicit "PreparedSvg ≡ old chain" equivalence pin.
        val expected =
            runBlocking {
                ProjectAssembly.pipeline().renderTree(
                    document = loadAssets(doc = doc, resolver = DataUriAssetResolver(), decoder = DefaultImageDecoder),
                )
            }

        assertTrue(
            actual = prepared.tree.isNotEmpty(),
            message = "prepared tree must project the document, not stay empty",
        )
        assertEquals(
            expected = expected,
            actual = prepared.tree,
            message = "prepared tree must equal the loadAssets→renderTree projection",
        )
        assertEquals(
            expected = doc.root.viewBox,
            actual = prepared.viewBox,
            message = "prepared viewBox must be the resolved root's viewBox",
        )
    }

    // ---- T1: prepareSvg projects the loaded document ------------------------

    @Test
    fun `prepareSvgUnloaded produces the synchronous projection of the unloaded document`() {
        val doc = greenCircleDoc()

        val prepared = VektorRasterizer.prepareSvgUnloaded(document = doc)

        // The synchronous seed must equal `renderTree` of the UNLOADED doc
        // (no loadAssets) — the immediate-render contract's frame-0 projection.
        val expected = ProjectAssembly.pipeline().renderTree(document = doc)

        assertTrue(
            actual = prepared.tree.isNotEmpty(),
            message = "unloaded projection must be non-empty for a one-shape doc",
        )
        assertEquals(
            expected = expected,
            actual = prepared.tree,
            message = "unloaded projection must equal renderTree of the unloaded document",
        )
        assertEquals(
            expected = doc.root.viewBox,
            actual = prepared.viewBox,
            message = "prepared viewBox must be the root's viewBox",
        )
    }

    // ---- T2: prepareSvgUnloaded projects synchronously, no asset load -------

    // ---- T2b: spliced slots draw through the painter, never headlessly -------

    /** A replaced element is not drawn; the painter paints its marker, and without a painter nothing draws there. */
    @Test
    fun `spliced replace slot paints through the painter and draws nothing without one`() {
        val doc = greenCircleDoc(circleId = "x")
        val prepared = runBlocking { VektorRasterizer.prepareSvg(document = doc, resolver = DataUriAssetResolver()) }
        val fit = identityFitFor(doc = doc, width = 100, height = 100)
        val target = assertIs<Container>(value = prepared.tree.single()).children.single().nodeId
        val markerId = NodeId.mint()
        val spliced =
            prepared
                .canvasTree(fit = fit)
                .spliceSlots(
                    slots =
                        listOf(
                            element =
                                SlotSplice(
                                    markerId = markerId,
                                    anchor = SpliceAnchor.Replace(target = target),
                                    order = 0,
                                    declarationIndex = 0,
                                    unclipped = false,
                                ),
                        ),
                ).tree
        val painted = mutableListOf<NodeId>()

        val withPainter =
            drawIntoBitmap(width = 100, height = 100, background = Color.White) { scope ->
                prepared.drawCanvasTree(scope = scope, canvasTree = spliced, textMeasurer = null, slotPainter = {
                    _,
                    marker,
                    ->
                    painted +=
                        marker.nodeId
                })
            }
        val withoutPainter =
            drawIntoBitmap(width = 100, height = 100, background = Color.White) { scope ->
                prepared.drawCanvasTree(scope = scope, canvasTree = spliced, textMeasurer = null)
            }

        assertEquals(
            expected = listOf(element = markerId),
            actual = painted,
            message = "the painter must be called once for the spliced marker",
        )
        assertEquals(
            expected = Color.White,
            actual = withPainter[50, 50],
            message = "the replaced circle must not draw",
        )
        assertEquals(
            expected = Color.White,
            actual = withoutPainter[50, 50],
            message = "without a painter the slot draws nothing",
        )
    }

    @Test
    fun `draw maps the tree by fit and renders the shape into the canvas`() {
        val doc = greenCircleDoc()
        val prepared = runBlocking { VektorRasterizer.prepareSvg(document = doc, resolver = DataUriAssetResolver()) }
        val fit = identityFitFor(doc = doc, width = 100, height = 100)

        val pixels =
            drawIntoBitmap(width = 100, height = 100, background = Color.White) { scope ->
                prepared.draw(scope = scope, fit = fit, textMeasurer = null)
            }

        val centre = pixels[50, 50]
        assertTrue(
            actual = centre.green > 0.5f && centre.red < 0.2f && centre.blue < 0.2f,
            message = "expected green at the circle centre after draw, got $centre",
        )
        val corner = pixels[5, 5]
        assertTrue(
            actual = corner.red > 0.95f && corner.green > 0.95f && corner.blue > 0.95f,
            message = "expected untouched white background at the corner, got $corner",
        )
    }

    // ---- T3: PreparedSvg.draw renders the tree (pixel pin) ------------------

    @Test
    fun `canvasTree applies fit and equals the tree's toCanvas projection`() {
        val doc = greenCircleDoc()
        val prepared = runBlocking { VektorRasterizer.prepareSvg(document = doc, resolver = DataUriAssetResolver()) }
        val fit = identityFitFor(doc = doc, width = 100, height = 100)

        val canvasTree = prepared.canvasTree(fit = fit)

        assertTrue(actual = canvasTree.isNotEmpty(), message = "canvasTree must be the fitted projection, not empty")
        assertEquals(
            expected = ProjectAssembly.pipeline().toCanvas(tree = prepared.tree, fit = fit),
            actual = canvasTree,
            message = "canvasTree(fit) must equal ProjectAssembly.pipeline().toCanvas(tree, fit)",
        )
    }

    // ---- T4: canvasTree(fit) is the toCanvas projection ---------------------

    /** A one-shape doc: a centred green circle in a 100×100 viewBox. */
    private fun greenCircleDoc(circleId: String? = null): SvgDocument =
        Build.document {
            svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                circle(
                    cx = 50f,
                    cy = 50f,
                    r = 30f,
                    style = Style(fill = Paint.Solid(color = green)),
                    id = circleId,
                )
            }
        }

    // ---- helpers ------------------------------------------------------------

    /** The viewBox→canvas affine the document's own preserveAspectRatio yields. */
    private fun identityFitFor(
        doc: SvgDocument,
        width: Int,
        height: Int,
    ): Affine {
        val viewBox = doc.root.viewBox ?: return Affine.identity()
        return viewBoxFit(
            viewBox = viewBox,
            canvas = CoreSize(width = width.toFloat(), height = height.toFloat()),
            par = PreserveAspectRatio.DEFAULT,
        )
    }
}

/**
 * Draw into a fresh ARGB bitmap via [CanvasDrawScope] (the headless draw harness
 * the existing render suites use — no Compose runtime), returning its pixels.
 */
private fun drawIntoBitmap(
    width: Int,
    height: Int,
    background: Color,
    block: (DrawScope) -> Unit,
): PixelMap {
    val bitmap = ImageBitmap(width = width, height = height, config = ImageBitmapConfig.Argb8888)
    val canvas = Canvas(image = bitmap)
    canvas.drawRect(
        left = 0f,
        top = 0f,
        right = width.toFloat(),
        bottom = height.toFloat(),
        paint = ComposePaint().apply { color = background },
    )
    CanvasDrawScope().draw(
        density = Density(density = 1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = canvas,
        size = ComposeSize(width = width.toFloat(), height = height.toFloat()),
    ) {
        block(this)
    }
    return bitmap.toPixelMap()
}
