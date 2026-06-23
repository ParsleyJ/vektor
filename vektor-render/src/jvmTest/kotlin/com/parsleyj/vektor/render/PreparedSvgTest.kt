package com.parsleyj.vektor.render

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
import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.circle
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.loadAssets
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.renderTree
import com.parsleyj.vektor.core.projection.toCanvas
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.svg
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.Paint as ComposePaint
import com.parsleyj.vektor.core.geometry.Size as CoreSize
import com.parsleyj.vektor.core.paint.Color as VektorColor

/**
 * RED-phase pins for the `#47` `PreparedSvg` seam. The seam bundles the
 * document-stable prepare prefix (`loadAssets` + `renderTree`) and exposes a
 * caller-driven `draw`/`canvasTree` so the Compose `Vektor` adapter (and, in a
 * follow-up, the headless `rasterize`) name ONE type instead of the four
 * cross-module pipeline stages.
 *
 * These tests live in `:vektor-render`'s `jvmTest` so the `internal`-ctor
 * [PreparedSvg] and the suspend [prepareSvg] / synchronous [prepareSvgUnloaded]
 * factories are visible without any Compose runtime. They specify the intended
 * GREEN behaviour while [prepareSvg] / [prepareSvgUnloaded] return an empty-tree
 * placeholder and [PreparedSvg.draw] / [PreparedSvg.canvasTree] are `TODO` /
 * empty stubs — so each assertion fails on missing behaviour, not on
 * compilation.
 */
class PreparedSvgTest {
    // ---- fixtures -----------------------------------------------------------

    private val green = VektorColor.Resolved(0f, 1f, 0f, 1f)

    /** A one-shape doc: a centred green circle in a 100×100 viewBox. */
    private fun greenCircleDoc(circleId: String? = null): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                circle(
                    cx = 50f,
                    cy = 50f,
                    r = 30f,
                    style = Style(fill = Paint.Solid(green)),
                    id = circleId,
                )
            }
        }

    // ---- T1: prepareSvg projects the loaded document ------------------------

    @Test
    fun `prepareSvg produces the non-empty viewBox-space projection of the document`() {
        val doc = greenCircleDoc()

        val prepared = runBlocking { prepareSvg(doc, DataUriAssetResolver()) }

        // The seam's tree must be the SAME viewBox-space projection the
        // hand-assembled `loadAssets → renderTree` chain produces today — the
        // explicit "PreparedSvg ≡ old chain" equivalence pin.
        val expected =
            runBlocking {
                loadAssets(doc, DataUriAssetResolver(), DefaultImageDecoder).renderTree()
            }

        assertTrue(prepared.tree.isNotEmpty(), "prepared tree must project the document, not stay empty")
        assertEquals(expected, prepared.tree, "prepared tree must equal the loadAssets→renderTree projection")
        assertEquals(doc.root.viewBox, prepared.viewBox, "prepared viewBox must be the resolved root's viewBox")
    }

    // ---- T2: prepareSvgUnloaded projects synchronously, no asset load -------

    @Test
    fun `prepareSvgUnloaded produces the synchronous projection of the unloaded document`() {
        val doc = greenCircleDoc()

        val prepared = prepareSvgUnloaded(doc)

        // The synchronous seed must equal `renderTree` of the UNLOADED doc
        // (no loadAssets) — the immediate-render contract's frame-0 projection.
        val expected = doc.renderTree()

        assertTrue(prepared.tree.isNotEmpty(), "unloaded projection must be non-empty for a one-shape doc")
        assertEquals(expected, prepared.tree, "unloaded projection must equal renderTree of the unloaded document")
        assertEquals(doc.root.viewBox, prepared.viewBox, "prepared viewBox must be the root's viewBox")
    }

    // ---- T2b: isSlot flows through the seam into projection -----------------

    @Test
    fun `prepareSvg threads isSlot into projection so matched nodes become slot markers`() {
        val doc = greenCircleDoc(circleId = "x")

        val withSlot = runBlocking { prepareSvg(doc, DataUriAssetResolver(), isSlot = { it.id == "x" }) }
        val withoutSlot = runBlocking { prepareSvg(doc, DataUriAssetResolver()) }

        assertTrue(
            withSlot.tree.hasSlotMarker(),
            "isSlot matching node 'x' must project a SlotMarker through the seam",
        )
        assertFalse(
            withoutSlot.tree.hasSlotMarker(),
            "default isSlot must produce no SlotMarker",
        )
    }

    // ---- T3: PreparedSvg.draw renders the tree (pixel pin) ------------------

    @Test
    fun `draw maps the tree by fit and renders the shape into the canvas`() {
        val doc = greenCircleDoc()
        val prepared = runBlocking { prepareSvg(doc, DataUriAssetResolver()) }
        val fit = identityFitFor(doc, width = 100, height = 100)

        val pixels =
            drawIntoBitmap(width = 100, height = 100, background = Color.White) { scope ->
                prepared.draw(scope, fit, textMeasurer = null)
            }

        val centre = pixels[50, 50]
        assertTrue(
            centre.green > 0.5f && centre.red < 0.2f && centre.blue < 0.2f,
            "expected green at the circle centre after draw, got $centre",
        )
        val corner = pixels[5, 5]
        assertTrue(
            corner.red > 0.95f && corner.green > 0.95f && corner.blue > 0.95f,
            "expected untouched white background at the corner, got $corner",
        )
    }

    // ---- T4: canvasTree(fit) is the toCanvas projection ---------------------

    @Test
    fun `canvasTree applies fit and equals the tree's toCanvas projection`() {
        val doc = greenCircleDoc()
        val prepared = runBlocking { prepareSvg(doc, DataUriAssetResolver()) }
        val fit = identityFitFor(doc, width = 100, height = 100)

        val canvasTree = prepared.canvasTree(fit)

        assertTrue(canvasTree.isNotEmpty(), "canvasTree must be the fitted projection, not empty")
        assertEquals(
            prepared.tree.toCanvas(fit),
            canvasTree,
            "canvasTree(fit) must equal tree.toCanvas(fit)",
        )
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
            viewBox,
            CoreSize(width.toFloat(), height.toFloat()),
            PreserveAspectRatio.DEFAULT,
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
    val bitmap = ImageBitmap(width, height, ImageBitmapConfig.Argb8888)
    val canvas = Canvas(bitmap)
    canvas.drawRect(
        left = 0f,
        top = 0f,
        right = width.toFloat(),
        bottom = height.toFloat(),
        paint = ComposePaint().apply { color = background },
    )
    CanvasDrawScope().draw(
        density = Density(1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = canvas,
        size = ComposeSize(width.toFloat(), height.toFloat()),
    ) {
        block(this)
    }
    return bitmap.toPixelMap()
}

/** True iff any node in this viewBox-space tree is (or contains) a [SlotMarker]. */
private fun List<Renderable>.hasSlotMarker(): Boolean =
    any { node ->
        when (node) {
            is SlotMarker -> true

            is Container -> node.children.hasSlotMarker()

            is PathLike,
            is ImageLike,
            is TextLike,
            -> false
        }
    }
