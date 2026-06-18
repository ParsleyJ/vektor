package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.Paint
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.Style
import com.parsleyj.vektor.core.document
import com.parsleyj.vektor.core.rect
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Slot dispatch is a Compose-runtime feature, so the headless path
 * ignores it: [rasterize] has no `slotResolver` and projects with
 * `isSlot = { false }`, so a node a Compose `slotResolver` WOULD replace
 * still renders to the bitmap. (`SlotMarker` itself draws nothing — the
 * renderer's slot arm is a no-op — but rasterize never produces one.)
 * This pins the "rasterize ignores slots" acceptance.
 */
class SlotRasterizeTest {
    @Test
    fun `rasterize ignores slot eligibility and draws the underlying shape`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    add(
                        Build.rect(
                            x = 0f,
                            y = 0f,
                            width = 64f,
                            height = 64f,
                            style = Style(fill = Paint.Solid(TestColors.RED)),
                            id = "would-be-slot",
                        ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        val c = px[32, 32]
        assertTrue(c.red > 0.9f && c.green < 0.1f && c.blue < 0.1f, "the underlying rect renders headlessly; got $c")
    }
}
