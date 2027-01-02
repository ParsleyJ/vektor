package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.ContainerScope
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.radialGradient
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgRadialGradient
import com.parsleyj.vektor.document.paint.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import com.parsleyj.vektor.build.document

/**
 * [SvgDocument.clipPathById] / [SvgDocument.gradientById] — the two typed
 * id-resolution surfaces. Each maps an SVG `id` string through the
 * shared `elementsById` index and yields the typed node when the id maps to a
 * node of the right kind, `null` for a missing id OR an id that maps to a node
 * of the wrong kind.
 */
class TypedByIdAccessorsTest {
    private val red = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)
    private val blue = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f)

    @Test
    fun `clipPathById returns the clipPath for a matching id`() {
        val d =
            doc {
                clipPath(id = "c") {
                    circle(cx = 5f, cy = 5f, r = 5f)
                }
            }
        val clip = assertIs<SvgClipPath>(value = d.clipPathById(svgId = "c"))
        assertEquals(expected = "c", actual = clip.id)
    }

    // ---- clipPathById ----------------------------------------------------------

    @Test
    fun `clipPathById returns null for a missing id`() {
        val d =
            doc {
                clipPath(id = "c") {
                    circle(cx = 5f, cy = 5f, r = 5f)
                }
            }
        assertNull(actual = d.clipPathById(svgId = "nope"))
    }

    @Test
    fun `clipPathById returns null for a non-clipPath id`() {
        val d =
            doc {
                circle(cx = 5f, cy = 5f, r = 5f, id = "c")
                linearGradient(id = "g") {
                    stop(offset = 0f, color = red)
                    stop(offset = 1f, color = blue)
                }
            }
        assertNull(actual = d.clipPathById(svgId = "c"))
        assertNull(actual = d.clipPathById(svgId = "g"))
    }

    @Test
    fun `gradientById returns the linear gradient for a matching id`() {
        val d =
            doc {
                linearGradient(id = "g") {
                    stop(offset = 0f, color = red)
                    stop(offset = 1f, color = blue)
                }
            }
        val grad = assertIs<SvgLinearGradient>(value = d.gradientById(svgId = "g"))
        assertEquals(expected = "g", actual = grad.id)
    }

    // ---- gradientById ----------------------------------------------------------

    @Test
    fun `gradientById returns the radial gradient for a matching id`() {
        val d =
            doc {
                radialGradient(id = "r") {
                    stop(offset = 0f, color = red)
                    stop(offset = 1f, color = blue)
                }
            }
        val grad = assertIs<SvgRadialGradient>(value = d.gradientById(svgId = "r"))
        assertEquals(expected = "r", actual = grad.id)
    }

    @Test
    fun `gradientById returns null for a missing id`() {
        val d =
            doc {
                linearGradient(id = "g") {
                    stop(offset = 0f, color = red)
                    stop(offset = 1f, color = blue)
                }
            }
        assertNull(actual = d.gradientById(svgId = "nope"))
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
        assertNull(actual = d.gradientById(svgId = "c"))
        assertNull(actual = d.gradientById(svgId = "shape"))
    }

    /** A 200×100 viewBox doc whose children come from [block]. */
    private fun doc(block: context(ContainerScope) () -> Unit): SvgDocument =
        Build.document {
            svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) { block() }
        }
}
