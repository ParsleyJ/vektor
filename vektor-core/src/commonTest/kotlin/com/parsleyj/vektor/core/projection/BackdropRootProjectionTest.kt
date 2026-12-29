package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.EnableBackground
import com.parsleyj.vektor.core.style.Style
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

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
                    g(enableBackground = EnableBackground.New(null)) {
                        rect(x = 0f, y = 0f, width = 10f, height = 10f, effect = "tint")
                    }
                }
            }
        val group = assertIs<Container>(renderRoot(doc).children.single())
        assertEquals(BackdropRoot(null), group.backdropRoot)
    }

    @Test
    fun `a container with new and no reader below is not a root`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(enableBackground = EnableBackground.New(null)) {
                        rect(x = 0f, y = 0f, width = 10f, height = 10f)
                    }
                }
            }
        val group = assertIs<Container>(renderRoot(doc).children.single())
        assertNull(group.backdropRoot)
    }

    @Test
    fun `a reader under the inner root only leaves the outer candidate not a root`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(enableBackground = EnableBackground.New(null)) {
                        g(enableBackground = EnableBackground.New(null)) {
                            rect(x = 0f, y = 0f, width = 10f, height = 10f, effect = "tint")
                        }
                    }
                }
            }
        val outer = assertIs<Container>(renderRoot(doc).children.single())
        val inner = assertIs<Container>(outer.children.single())
        assertEquals(BackdropRoot(null), inner.backdropRoot, "the inner candidate has the reader below it")
        assertNull(outer.backdropRoot, "the reader belongs to the nearer inner root, not the outer")
    }

    @Test
    fun `readers under both nested candidates make both roots`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(enableBackground = EnableBackground.New(null)) {
                        rect(x = 0f, y = 0f, width = 10f, height = 10f, effect = "outer-reader")
                        g(enableBackground = EnableBackground.New(null)) {
                            rect(x = 0f, y = 0f, width = 10f, height = 10f, effect = "inner-reader")
                        }
                    }
                }
            }
        val outer = assertIs<Container>(renderRoot(doc).children.single())
        val inner = assertIs<Container>(outer.children[1])
        assertEquals(BackdropRoot(null), outer.backdropRoot)
        assertEquals(BackdropRoot(null), inner.backdropRoot)
    }

    @Test
    fun `a root's own shader step does not make it a root`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(enableBackground = EnableBackground.New(null), effect = "ripple") {
                        rect(x = 0f, y = 0f, width = 10f, height = 10f)
                    }
                }
            }
        val group = assertIs<Container>(renderRoot(doc).children.single())
        assertIs<RenderEffectSpec.Shader>(assertNotNull(group.effect).nodes.single().op)
        assertNull(group.backdropRoot, "the container's own step reads the nearest root above it, never itself")
    }

    @Test
    fun `a root's own shader step does not block a reader below from making it a root`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(enableBackground = EnableBackground.New(null), effect = "ripple") {
                        rect(x = 0f, y = 0f, width = 10f, height = 10f, effect = "tint")
                    }
                }
            }
        val group = assertIs<Container>(renderRoot(doc).children.single())
        assertEquals(BackdropRoot(null), group.backdropRoot)
    }

    @Test
    fun `the new region is carried in the container's user space`() {
        val region = Rect(1f, 2f, 30f, 40f)
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(enableBackground = EnableBackground.New(region)) {
                        rect(x = 0f, y = 0f, width = 10f, height = 10f, effect = "tint")
                    }
                }
            }
        val group = assertIs<Container>(renderRoot(doc).children.single())
        assertEquals(region, assertNotNull(group.backdropRoot).region)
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
                    g(enableBackground = EnableBackground.New(null)) {
                        use(href = "target")
                    }
                }
            }
        val group = assertIs<Container>(renderRoot(doc).children.single())
        assertEquals(BackdropRoot(null), group.backdropRoot)
    }

    @Test
    fun `enable-background is not inherited by a child container`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(enableBackground = EnableBackground.New(null)) {
                        g {
                            rect(x = 0f, y = 0f, width = 10f, height = 10f, effect = "tint")
                        }
                    }
                }
            }
        val outer = assertIs<Container>(renderRoot(doc).children.single())
        val inner = assertIs<Container>(outer.children.single())
        assertNull(inner.backdropRoot, "the child did not inherit new, so it is no candidate")
        assertEquals(BackdropRoot(null), outer.backdropRoot, "the reader belongs to the outer candidate")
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
                    g(enableBackground = EnableBackground.New(null)) {
                        rect(
                            x = 0f,
                            y = 0f,
                            width = 10f,
                            height = 10f,
                            style = Style(clipPath = ClipPathValue.Ref("clip")),
                        )
                    }
                }
            }
        val group = assertIs<Container>(renderRoot(doc).children.single())
        assertNull(group.backdropRoot, "shader effects inside clip paths are ignored, so nothing reads below")
    }

    /** Project [doc] through the full pipeline and return the root [Container]. */
    private fun renderRoot(doc: SvgDocument): Container = assertIs<Container>(VektorPipeline.renderTree(doc).single())
}
