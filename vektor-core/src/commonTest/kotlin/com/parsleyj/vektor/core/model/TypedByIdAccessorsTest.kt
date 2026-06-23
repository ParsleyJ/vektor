package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.ContainerScope
import com.parsleyj.vektor.core.circle
import com.parsleyj.vektor.core.clipPath
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.linearGradient
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.radialGradient
import com.parsleyj.vektor.core.stop
import com.parsleyj.vektor.core.svg
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * [SvgDocument.clipPathById] / [SvgDocument.gradientById] — the two typed
 * id-resolution surfaces. Each maps an SVG `id` string through the shared
 * `elementsById` index and yields the typed node when the id maps to a node
 * of the right kind, `null` for a missing id OR an id that maps to a node of
 * the wrong kind.
 *
 * RED phase (issue #32): both accessors are `TODO()` stubs, so every test
 * here fails at runtime with `NotImplementedError`.
 */
class TypedByIdAccessorsTest {
    private val red = Color.Resolved(1f, 0f, 0f, 1f)
    private val blue = Color.Resolved(0f, 0f, 1f, 1f)

    /** A 200×100 viewBox doc whose children come from [block]. */
    private fun doc(block: context(ContainerScope) () -> Unit): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 200f, 100f)) { block() }
        }

    // ---- clipPathById ----------------------------------------------------------

    @Test
    fun `clipPathById returns the clipPath for a matching id`() {
        val d =
            doc {
                clipPath(id = "c") {
                    circle(cx = 5f, cy = 5f, r = 5f)
                }
            }
        val clip = assertIs<SvgClipPath>(d.clipPathById("c"))
        assertEquals("c", clip.id)
    }

    @Test
    fun `clipPathById returns null for a missing id`() {
        val d =
            doc {
                clipPath(id = "c") {
                    circle(cx = 5f, cy = 5f, r = 5f)
                }
            }
        assertNull(d.clipPathById("nope"))
    }

    @Test
    fun `clipPathById returns null for a non-clipPath id`() {
        val d =
            doc {
                circle(cx = 5f, cy = 5f, r = 5f, id = "c")
                linearGradient(id = "g") {
                    stop(0f, red)
                    stop(1f, blue)
                }
            }
        assertNull(d.clipPathById("c"))
        assertNull(d.clipPathById("g"))
    }

    // ---- gradientById ----------------------------------------------------------

    @Test
    fun `gradientById returns the linear gradient for a matching id`() {
        val d =
            doc {
                linearGradient(id = "g") {
                    stop(0f, red)
                    stop(1f, blue)
                }
            }
        val grad = assertIs<SvgLinearGradient>(d.gradientById("g"))
        assertEquals("g", grad.id)
    }

    @Test
    fun `gradientById returns the radial gradient for a matching id`() {
        val d =
            doc {
                radialGradient(id = "r") {
                    stop(0f, red)
                    stop(1f, blue)
                }
            }
        val grad = assertIs<SvgRadialGradient>(d.gradientById("r"))
        assertEquals("r", grad.id)
    }

    @Test
    fun `gradientById returns null for a missing id`() {
        val d =
            doc {
                linearGradient(id = "g") {
                    stop(0f, red)
                    stop(1f, blue)
                }
            }
        assertNull(d.gradientById("nope"))
    }

    @Test
    fun `gradientById returns null for a non-gradient id`() {
        val d =
            doc {
                clipPath(id = "c") {
                    circle(cx = 5f, cy = 5f, r = 5f)
                }
                circle(cx = 5f, cy = 5f, r = 5f, id = "shape")
            }
        assertNull(d.gradientById("c"))
        assertNull(d.gradientById("shape"))
    }
}
