package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.core.geometry.Rect
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals

/** How a slot's content is sized and placed from its box. */
@OptIn(ExperimentalTestApi::class)
class SlotGeometryTest {
    /**
     * R12: the content is measured at the box's on-screen pixel size — box × fit × ancestor
     * scale, rounded — and the slot's own [SlotGeometry] scale does not change it.
     */
    @Test
    fun content_constraints_are_on_screen_px() =
        runComposeUiTest {
            var canvas = IntSize.Zero
            var plain = IntSize.Zero
            var scaledAncestor = IntSize.Zero
            var ownScale = IntSize.Zero
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
                  <rect id="plain" x="5" y="5" width="30" height="17"/>
                  <g transform="scale(2)"><rect id="scaled" x="25" y="5" width="10" height="7"/></g>
                  <rect id="own" x="5" y="60" width="30" height="17"/>
                </svg>
                """
            setContent {
                Box(Modifier.size(150.dp).onSizeChanged { canvas = it }) {
                    Vektor(svg = svg, modifier = Modifier.fillMaxSize()) {
                        Slot(key = "plain", placement = SlotPlacement.Element("plain")) {
                            Box(Modifier.fillMaxSize().onSizeChanged { plain = it })
                        }
                        Slot(key = "scaled", placement = SlotPlacement.Element("scaled")) {
                            Box(Modifier.fillMaxSize().onSizeChanged { scaledAncestor = it })
                        }
                        Slot(
                            key = "own",
                            placement = SlotPlacement.Element("own"),
                            geometry = { SlotGeometry(Rect(5f, 60f, 30f, 17f), scaleX = 3f, scaleY = 0.5f) },
                        ) {
                            Box(Modifier.fillMaxSize().onSizeChanged { ownScale = it })
                        }
                    }
                }
            }
            waitForIdle()
            val pxPerUnit = canvas.width / 100f
            val expected = IntSize((30 * pxPerUnit).roundToInt(), (17 * pxPerUnit).roundToInt())
            assertEquals(expected, plain, "plain element box in on-screen px")
            assertEquals(
                IntSize((20 * pxPerUnit).roundToInt(), (14 * pxPerUnit).roundToInt()),
                scaledAncestor,
                "an ancestor scale(2) doubles the on-screen size",
            )
            assertEquals(expected, ownScale, "the slot's own scale is visual and leaves the constraints alone")
        }
}
