package com.parsleyj.vektor.raster

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.infra.draw.assembly.collectAndroidDroppedFilterPrimitives
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import com.parsleyj.vektor.build.document

/**
 * The Skiko half of the effect-degradation seam: the JVM backend
 * lowers the WHOLE filter graph to Skia `ImageFilter`s, so the prepare-time
 * reporting seam must stay silent there — the Android gap warnings must never
 * leak onto a platform that has no gap.
 *
 * The fixture is deliberately a document Android WOULD complain about (a
 * two-node graph whose non-final node the Android collapse drops, ending in a
 * stubbed `feOffset`), so a no-op assertion here can only pass because the
 * skiko `actual` reports nothing — not because the document is trivial.
 */
class EffectDegradationSkikoTest {
    @Test
    fun `prepareSvg reports no effect degradation on the skiko path`() {
        val issues = mutableListOf<SvgIssue>()
        runBlocking {
            VektorRasterizer.prepareSvg(
                document = degradingOnAndroidDoc(),
                resolver = DataUriAssetResolver(),
                onIssue = issues::add,
            )
        }
        assertEquals(
            expected = emptyList(),
            actual = issues,
            message = "skiko applies every primitive — the degradation seam must emit nothing",
        )
    }

    @Test
    fun `prepareSvgUnloaded reports no effect degradation on the skiko path`() {
        val issues = mutableListOf<SvgIssue>()
        VektorRasterizer.prepareSvgUnloaded(document = degradingOnAndroidDoc(), onIssue = issues::add)
        assertEquals(
            expected = emptyList(),
            actual = issues,
            message = "the frame-0 projection seam must be as silent as the loaded one on skiko",
        )
    }

    @Test
    fun `the android gap table would have reported this same document`() {
        val tree = VektorRasterizer.prepareSvgUnloaded(document = degradingOnAndroidDoc()).tree
        assertEquals(
            expected = listOf("feGaussianBlur", "feOffset"),
            actual = collectAndroidDroppedFilterPrimitives(tree = tree),
            message = "sanity check on the fixture: Android drops the collapsed blur and stubs the offset",
        )
    }

    /** A red rect filtered by `feGaussianBlur → feOffset`: two Android gaps, zero Skiko gaps. */
    private fun degradingOnAndroidDoc(): SvgDocument =
        Build.document {
            svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                filter(
                    id = "blur-then-shift",
                    primitives =
                        persistentListOf(
                            FilterPrimitive.GaussianBlur(stdDeviation = 2f),
                            FilterPrimitive.Offset(dx = 4f, dy = 4f),
                        ),
                )
                rect(
                    x = 20f,
                    y = 20f,
                    width = 20f,
                    height = 20f,
                    style =
                        Style(
                            fill = Paint.Solid(color = TestColors.RED),
                            filter = FilterValue.Ref(id = "blur-then-shift"),
                        ),
                )
            }
        }
}
