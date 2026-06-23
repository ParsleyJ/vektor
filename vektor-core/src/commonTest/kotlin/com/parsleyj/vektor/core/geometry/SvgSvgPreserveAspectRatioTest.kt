package com.parsleyj.vektor.core.geometry

import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.geometry.MeetOrSlice
import com.parsleyj.vektor.core.geometry.ParAlignment
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.get
import com.parsleyj.vektor.core.model.set
import com.parsleyj.vektor.core.svg
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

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
                viewBox = Rect(0f, 0f, 100f, 100f),
                children = persistentListOf(),
            )
        assertEquals(
            PreserveAspectRatio.DEFAULT,
            svg.preserveAspectRatio,
            "default must be xMidYMid meet per SVG spec",
        )
    }

    @Test
    fun `SvgSvg PreserveAspectRatio lens get returns the stored value`() {
        val xmax = PreserveAspectRatio(ParAlignment.XMAX_YMAX, MeetOrSlice.SLICE)
        val svg =
            Build.svg(
                viewBox = null,
                children = persistentListOf(),
                preserveAspectRatio = xmax,
            )
        val doc = Build.document(svg)
        val read = doc.get(svg.nodeId, SvgSvg.PreserveAspectRatio)
        assertEquals(xmax, read, "lens get must return the stored PAR")
    }

    @Test
    fun `SvgSvg PreserveAspectRatio lens set round-trips`() {
        val original =
            Build.svg(
                viewBox = null,
                children = persistentListOf(),
            )
        val doc = Build.document(original)
        val newPar = PreserveAspectRatio(ParAlignment.XMIN_YMIN, MeetOrSlice.MEET)

        val updated = doc.set(original.nodeId, SvgSvg.PreserveAspectRatio, newPar)
        val retrieved = updated.get(original.nodeId, SvgSvg.PreserveAspectRatio)
        assertEquals(newPar, retrieved, "lens set then get must round-trip to the same value")
    }

    @Test
    fun `Build-svg with explicit preserveAspectRatio stores it on the root`() {
        val par = PreserveAspectRatio(ParAlignment.XMID_YMID, MeetOrSlice.SLICE)
        val svg =
            Build.svg(
                viewBox = Rect(0f, 0f, 200f, 200f),
                children = persistentListOf(),
                preserveAspectRatio = par,
            )
        assertEquals(par, svg.preserveAspectRatio)
    }

    @Test
    fun `DocumentScope-svg DSL with preserveAspectRatio stores it on the root`() {
        val par = PreserveAspectRatio(ParAlignment.XMAX_YMID, MeetOrSlice.SLICE)
        val doc =
            Build.document {
                svg(
                    viewBox = Rect(0f, 0f, 100f, 100f),
                    preserveAspectRatio = par,
                ) {}
            }
        assertNotNull(doc.root)
        assertEquals(
            par,
            doc.root.preserveAspectRatio,
            "DSL svg block must forward preserveAspectRatio to the root SvgSvg",
        )
    }

    @Test
    fun `DocumentScope-svg DSL without preserveAspectRatio defaults to xMidYMid meet`() {
        val doc =
            Build.document {
                svg(viewBox = null) {}
            }
        assertEquals(
            PreserveAspectRatio.DEFAULT,
            doc.root.preserveAspectRatio,
            "omitting preserveAspectRatio in the DSL must use the spec default",
        )
    }
}
