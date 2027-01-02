package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.EnableBackground
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.scene.projection.BackdropRoot
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import com.parsleyj.vektor.build.document

/**
 * Projection contracts for backdrop roots (ADR-0037, Decision 4): a
 * container whose resolved `enable-background` is [EnableBackground.New]
 * projects with a non-null [Container.backdropRoot] ONLY when a possible
 * reader — a [RenderEffectSpec.Shader] step — sits below it and belongs to
 * it as its nearest root. Fixtures use the [Build.document] DSL (the same
 * `enableBackground` attribute the parser reads) and the full
 * [VektorPipeline.renderTree], so use expansion and the cascade run.
 */
class BackdropRootProjectionTest {
    @Test
    fun `a container with new and a reader below is a backdrop root`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(enableBackground = EnableBackground.New(region = null)) {
                        rect(x = 0f, y = 0f, width = 10f, height = 10f, effect = "tint")
                    }
                }
            }
        val group = assertIs<Container>(value = renderRoot(doc = doc).children.single())
        assertEquals(expected = BackdropRoot(region = null), actual = group.backdropRoot)
    }

    @Test
    fun `a container with new and no reader below is not a root`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(enableBackground = EnableBackground.New(region = null)) {
                        rect(x = 0f, y = 0f, width = 10f, height = 10f)
                    }
                }
            }
        val group = assertIs<Container>(value = renderRoot(doc = doc).children.single())
        assertNull(actual = group.backdropRoot)
    }

    @Test
    fun `a reader under the inner root only leaves the outer candidate not a root`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(enableBackground = EnableBackground.New(region = null)) {
                        g(enableBackground = EnableBackground.New(region = null)) {
                            rect(x = 0f, y = 0f, width = 10f, height = 10f, effect = "tint")
                        }
                    }
                }
            }
        val outer = assertIs<Container>(value = renderRoot(doc = doc).children.single())
        val inner = assertIs<Container>(value = outer.children.single())
        assertEquals(
            expected = BackdropRoot(region = null),
            actual = inner.backdropRoot,
            message = "the inner candidate has the reader below it",
        )
        assertNull(actual = outer.backdropRoot, message = "the reader belongs to the nearer inner root, not the outer")
    }

    @Test
    fun `readers under both nested candidates make both roots`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(enableBackground = EnableBackground.New(region = null)) {
                        rect(x = 0f, y = 0f, width = 10f, height = 10f, effect = "outer-reader")
                        g(enableBackground = EnableBackground.New(region = null)) {
                            rect(x = 0f, y = 0f, width = 10f, height = 10f, effect = "inner-reader")
                        }
                    }
                }
            }
        val outer = assertIs<Container>(value = renderRoot(doc = doc).children.single())
        val inner = assertIs<Container>(value = outer.children[1])
        assertEquals(expected = BackdropRoot(region = null), actual = outer.backdropRoot)
        assertEquals(expected = BackdropRoot(region = null), actual = inner.backdropRoot)
    }

    @Test
    fun `a root's own shader step does not make it a root`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(enableBackground = EnableBackground.New(region = null), effect = "ripple") {
                        rect(x = 0f, y = 0f, width = 10f, height = 10f)
                    }
                }
            }
        val group = assertIs<Container>(value = renderRoot(doc = doc).children.single())
        assertIs<RenderEffectSpec.Shader>(value = assertNotNull(actual = group.effect).nodes.single().op)
        assertNull(
            actual = group.backdropRoot,
            message = "the container's own step reads the nearest root above it, never itself",
        )
    }

    @Test
    fun `a root's own shader step does not block a reader below from making it a root`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(enableBackground = EnableBackground.New(region = null), effect = "ripple") {
                        rect(x = 0f, y = 0f, width = 10f, height = 10f, effect = "tint")
                    }
                }
            }
        val group = assertIs<Container>(value = renderRoot(doc = doc).children.single())
        assertEquals(expected = BackdropRoot(region = null), actual = group.backdropRoot)
    }

    @Test
    fun `the new region is carried in the container's user space`() {
        val region = Rect(x = 1f, y = 2f, width = 30f, height = 40f)
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(enableBackground = EnableBackground.New(region = region)) {
                        rect(x = 0f, y = 0f, width = 10f, height = 10f, effect = "tint")
                    }
                }
            }
        val group = assertIs<Container>(value = renderRoot(doc = doc).children.single())
        assertEquals(expected = region, actual = assertNotNull(actual = group.backdropRoot).region)
    }

    @Test
    fun `a reader inside a use'd group counts where it lands after expansion`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs {
                        g(id = "target") {
                            rect(x = 0f, y = 0f, width = 10f, height = 10f, effect = "tint")
                        }
                    }
                    g(enableBackground = EnableBackground.New(region = null)) {
                        use(href = "target")
                    }
                }
            }
        val group = assertIs<Container>(value = renderRoot(doc = doc).children.single())
        assertEquals(expected = BackdropRoot(region = null), actual = group.backdropRoot)
    }

    @Test
    fun `enable-background is not inherited by a child container`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(enableBackground = EnableBackground.New(region = null)) {
                        g {
                            rect(x = 0f, y = 0f, width = 10f, height = 10f, effect = "tint")
                        }
                    }
                }
            }
        val outer = assertIs<Container>(value = renderRoot(doc = doc).children.single())
        val inner = assertIs<Container>(value = outer.children.single())
        assertNull(actual = inner.backdropRoot, message = "the child did not inherit new, so it is no candidate")
        assertEquals(
            expected = BackdropRoot(region = null),
            actual = outer.backdropRoot,
            message = "the reader belongs to the outer candidate",
        )
    }

    @Test
    fun `a reader inside a clip path is not a reader`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs {
                        clipPath(id = "clip") {
                            rect(x = 0f, y = 0f, width = 5f, height = 5f, effect = "tint")
                        }
                    }
                    g(enableBackground = EnableBackground.New(region = null)) {
                        rect(
                            x = 0f,
                            y = 0f,
                            width = 10f,
                            height = 10f,
                            style = Style(clipPath = ClipPathValue.Ref(id = "clip")),
                        )
                    }
                }
            }
        val group = assertIs<Container>(value = renderRoot(doc = doc).children.single())
        assertNull(
            actual = group.backdropRoot,
            message = "shader effects inside clip paths are ignored, so nothing reads below",
        )
    }

    /** Project [doc] through the full pipeline and return the root [Container]. */
    private fun renderRoot(doc: SvgDocument): Container =
        assertIs<Container>(value = VektorPipeline.renderTree(document = doc).single())
}
