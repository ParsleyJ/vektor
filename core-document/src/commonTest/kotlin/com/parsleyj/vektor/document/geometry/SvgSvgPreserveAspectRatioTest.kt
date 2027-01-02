package com.parsleyj.vektor.document.geometry

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.MeetOrSlice
import com.parsleyj.vektor.document.geometry.ParAlignment
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.set
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import com.parsleyj.vektor.build.document

/**
 * Contracts for [SvgSvg.preserveAspectRatio]:
 * - default value is [PreserveAspectRatio.DEFAULT] (`xMidYMid meet`)
 * - the [SvgSvg.PreserveAspectRatio] lens round-trips via get/set
 * - [Build.svg] passes the value through
 * - the [DocumentScope.svg] DSL overload accepts and stores it
 *
 * These tests should **pass today** (the field is scaffolded and the
 * DSL parameter was added as the authorized scaffold completion for
 * this issue).
 */
class SvgSvgPreserveAspectRatioTest {
    @Test
    fun `SvgSvg preserveAspectRatio defaults to xMidYMid meet`() {
        val svg =
            Build.svg(
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
                children = persistentListOf(),
            )
        assertEquals(
            expected = PreserveAspectRatio.DEFAULT,
            actual = svg.preserveAspectRatio,
            message = "default must be xMidYMid meet per SVG spec",
        )
    }

    @Test
    fun `SvgSvg PreserveAspectRatio lens get returns the stored value`() {
        val xmax = PreserveAspectRatio(align = ParAlignment.XMAX_YMAX, meetOrSlice = MeetOrSlice.SLICE)
        val svg =
            Build.svg(
                viewBox = null,
                children = persistentListOf(),
                preserveAspectRatio = xmax,
            )
        val doc = Build.document(root = svg)
        val read = doc.get(id = svg.nodeId, attr = SvgSvg.PreserveAspectRatio)
        assertEquals(expected = xmax, actual = read, message = "lens get must return the stored PAR")
    }

    @Test
    fun `SvgSvg PreserveAspectRatio lens set round-trips`() {
        val original =
            Build.svg(
                viewBox = null,
                children = persistentListOf(),
            )
        val doc = Build.document(root = original)
        val newPar = PreserveAspectRatio(align = ParAlignment.XMIN_YMIN, meetOrSlice = MeetOrSlice.MEET)

        val updated = doc.set(id = original.nodeId, attr = SvgSvg.PreserveAspectRatio, value = newPar)
        val retrieved = updated.get(id = original.nodeId, attr = SvgSvg.PreserveAspectRatio)
        assertEquals(
            expected = newPar,
            actual = retrieved,
            message = "lens set then get must round-trip to the same value",
        )
    }

    @Test
    fun `Build-svg with explicit preserveAspectRatio stores it on the root`() {
        val par = PreserveAspectRatio(align = ParAlignment.XMID_YMID, meetOrSlice = MeetOrSlice.SLICE)
        val svg =
            Build.svg(
                viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 200f),
                children = persistentListOf(),
                preserveAspectRatio = par,
            )
        assertEquals(expected = par, actual = svg.preserveAspectRatio)
    }

    @Test
    fun `DocumentScope-svg DSL with preserveAspectRatio stores it on the root`() {
        val par = PreserveAspectRatio(align = ParAlignment.XMAX_YMID, meetOrSlice = MeetOrSlice.SLICE)
        val doc =
            Build.document {
                svg(
                    viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
                    preserveAspectRatio = par,
                ) {}
            }
        assertNotNull(actual = doc.root)
        assertEquals(
            expected = par,
            actual = doc.root.preserveAspectRatio,
            message = "DSL svg block must forward preserveAspectRatio to the root SvgSvg",
        )
    }

    @Test
    fun `DocumentScope-svg DSL without preserveAspectRatio defaults to xMidYMid meet`() {
        val doc =
            Build.document {
                svg(viewBox = null) {}
            }
        assertEquals(
            expected = PreserveAspectRatio.DEFAULT,
            actual = doc.root.preserveAspectRatio,
            message = "omitting preserveAspectRatio in the DSL must use the spec default",
        )
    }
}
