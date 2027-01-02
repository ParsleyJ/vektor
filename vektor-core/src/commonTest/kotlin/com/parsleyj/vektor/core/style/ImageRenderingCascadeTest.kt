package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.style.ImageRendering
import com.parsleyj.vektor.document.style.Style
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import com.parsleyj.vektor.build.document

/**
 * Cascade tests for `image-rendering`.
 *
 * `image-rendering` IS inherited — a parent's `image-rendering:pixelated`
 * propagates to children through the cascade. A descendant can override it
 * back to [ImageRendering.Smooth]. These tests verify the cascade contract
 * only; projection behaviour is in [ImageRenderingProjectionTest].
 */
class ImageRenderingCascadeTest {
    private val cascade = InheritingCascadeStyle()

    @Test
    fun `image-rendering is inherited so a child image under a pixelated parent resolves to pixelated`() {
        // A parent <svg> with imageRendering=Pixelated MUST push that value
        // onto children via cascade. After cascade the child SvgImage's
        // style.imageRendering must be Pixelated, not null.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(imageRendering = ImageRendering.Pixelated)) {
                    image(href = stubRef(), x = 0f, y = 0f, width = 8f, height = 8f, style = Style())
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgImage>(value = out.root.children.single())
        assertEquals(
            expected = ImageRendering.Pixelated,
            actual = child.style.imageRendering,
            message =
                "image-rendering must inherit: child.style.imageRendering must be Pixelated after cascade " +
                    "(parent was Pixelated, child had no own value); got ${child.style.imageRendering}",
        )
    }

    @Test
    fun `an image with its own image-rendering overrides an inherited pixelated ancestor`() {
        // A child <image> that explicitly sets imageRendering=Smooth wins over
        // a Pixelated parent SVG.  The intermediate <g> has no own value and
        // must therefore have inherited Pixelated from the parent.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(imageRendering = ImageRendering.Pixelated)) {
                    g {
                        image(
                            href = stubRef(),
                            x = 0f,
                            y = 0f,
                            width = 8f,
                            height = 8f,
                            style = Style(imageRendering = ImageRendering.Smooth),
                        )
                    }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        // The intermediate <g> has no own imageRendering → it must inherit Pixelated
        // from the parent <svg>.  If cascade doesn't propagate imageRendering this
        // assertion fails (null ≠ Pixelated), proving the cascade line is missing.
        val gNode = assertIs<SvgG>(value = out.root.children.single())
        assertEquals(
            expected = ImageRendering.Pixelated,
            actual = gNode.style.imageRendering,
            message =
                "<g> with no own image-rendering must inherit Pixelated from its parent <svg>; " +
                    "got ${gNode.style.imageRendering}",
        )
        // The <image> has its own Smooth — it must survive the cascade unchanged.
        val imgNode = assertIs<SvgImage>(value = gNode.children.single())
        assertEquals(
            expected = ImageRendering.Smooth,
            actual = imgNode.style.imageRendering,
            message =
                "<image> with explicit imageRendering=Smooth must keep Smooth after cascade; " +
                    "got ${imgNode.style.imageRendering}",
        )
    }

    /**
     * A trivially-resolvable resolved image ref — no real bytes needed,
     * cascade does not touch [ImageRef].
     */
    private fun stubRef(): ImageRef.Resolved =
        ImageRef.Resolved(key = object : ImageRef.CustomKey {}, width = 8, height = 8)
}
