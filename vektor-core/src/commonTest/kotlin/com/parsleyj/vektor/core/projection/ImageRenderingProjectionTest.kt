package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.document.style.ImageRendering
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import com.parsleyj.vektor.build.document

/**
 * Projection tests for `image-rendering`.
 *
 * Pins the RESOLVED hint on the projected [ImageLike], not pixels.
 * [BasicShapesProjectGeometry] must thread [Style.imageRendering]
 * (from the node's cascaded style) onto [ImageLike.imageRendering].
 *
 * These tests use [ImageRef.Resolved] with a [StubKey] so no real
 * decoder or async loading is needed (identical to [ImageAssetsTest]).
 */
class ImageRenderingProjectionTest {
    private val pg = BasicShapesProjectGeometry()

    /**
     * Minimal [ImageRef.CustomKey] for tests — a named object so the
     * class declaration is not inside a function body.
     */
    private object StubImageKey : ImageRef.CustomKey

    @Test
    fun `an image with image-rendering pixelated projects to an ImageLike marked pixelated`() {
        // SvgImage carries imageRendering=Pixelated (via optimizeSpeed keyword semantics).
        // BasicShapesProjectGeometry must thread that value onto the produced ImageLike.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    image(
                        href = resolvedRef(),
                        x = 0f,
                        y = 0f,
                        width = 8f,
                        height = 8f,
                        style = Style(imageRendering = ImageRendering.Pixelated),
                    )
                }
            }
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        val img = assertIs<ImageLike>(value = root.children.single())
        assertEquals(
            expected = ImageRendering.Pixelated,
            actual = img.imageRendering,
            message =
                "an <image> with imageRendering=Pixelated must project to an ImageLike with " +
                    "imageRendering=Pixelated; got ${img.imageRendering}",
        )
    }

    @Test
    fun `an image with no image-rendering projects to the smooth default`() {
        // When no image-rendering is set the initial value is Smooth.
        // The projected ImageLike.imageRendering must be Smooth (not null;
        // ImageLike carries a non-null field).
        //
        // NOTE: ImageLike defaults its imageRendering parameter to
        // ImageRendering.Smooth and projectImage passes no value there.
        // This is a non-regression pin: any implementation that drops the
        // default would flip it RED again.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    image(
                        href = resolvedRef(),
                        x = 0f,
                        y = 0f,
                        width = 8f,
                        height = 8f,
                        style = Style(),
                    )
                }
            }
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        val img = assertIs<ImageLike>(value = root.children.single())
        assertEquals(
            expected = ImageRendering.Smooth,
            actual = img.imageRendering,
            message =
                "an <image> with no image-rendering must project to an ImageLike with " +
                    "imageRendering=Smooth (the initial value); got ${img.imageRendering}",
        )
    }

    private fun resolvedRef(
        width: Int = 8,
        height: Int = 8,
    ): ImageRef.Resolved = ImageRef.Resolved(key = StubImageKey, width = width, height = height)
}
