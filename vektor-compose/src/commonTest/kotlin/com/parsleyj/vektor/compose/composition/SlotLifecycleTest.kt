package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.internal.inbound.LocalVektorInstrumentation
import com.parsleyj.vektor.compose.internal.inbound.VektorInstrumentation
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Slot identity, add and remove, reorder and warnings for runtime slots. */
@OptIn(ExperimentalTestApi::class)
class SlotLifecycleTest {
    /** R3: under Compose's `key`, a slot keeps its content state when the declarations are reordered. */
    @Test
    fun state_survives_reorder() =
        runComposeUiTest {
            val identities = mutableMapOf<String, Any>()
            var reversed by mutableStateOf(value = false)
            setContent {
                Canvas100(BASE) {
                    val keys = listOf("a", "b").let { choose(reversed, it.reversed(), it) }
                    for (key in keys) {
                        key(key) {
                            Slot(key, SlotPlacement.Above("base"), geometry = { GRID_BOX }) {
                                RememberedIdentity(key, identities)
                            }
                        }
                    }
                }
            }
            waitForIdle()
            reversed = true
            waitForIdle()
            assertEquals(2, identities.size)
        }

    /** R3: a slot keeps its content state when its placement and order change, a new key gets fresh state. */
    @Test
    fun state_survives_placement_change() =
        runComposeUiTest {
            val identities = mutableMapOf<String, Any>()
            var moved by mutableStateOf(value = false)
            setContent {
                Canvas100(BASE) {
                    val placement = choose(moved, SlotPlacement.Top, SlotPlacement.Above("base"))
                    Slot("a", placement, geometry = { GRID_BOX }, order = choose(moved, 3, 0)) {
                        RememberedIdentity("a", identities)
                    }
                    Slot(choose(moved, "fresh", "b"), SlotPlacement.Top, geometry = { GRID_BOX }) {
                        RememberedIdentity(choose(moved, "fresh", "b"), identities)
                    }
                }
            }
            waitForIdle()
            moved = true
            waitForIdle()
            assertEquals(setOf("a", "b", "fresh"), identities.keys)
        }

    /** R4: emitting a slot adds it and stopping removes it. */
    @Test
    fun add_and_remove() =
        runComposeUiTest {
            var shown by mutableStateOf(value = false)
            setContent {
                Canvas100(BASE) {
                    if (shown) {
                        Slot("s", SlotPlacement.Above("base"), geometry = { GRID_BOX }) { Fill(SlotBlue) }
                    }
                }
            }
            waitForIdle()
            pixels("c").assertColorAt(50f, 50f, Color.Green, TOLERANCE, "before the slot is declared")
            shown = true
            waitForIdle()
            pixels("c").assertColorAt(50f, 50f, SlotBlue, TOLERANCE, "slot declared")
            shown = false
            waitForIdle()
            pixels("c").assertColorAt(50f, 50f, Color.Green, TOLERANCE, "slot removed")
        }

    /**
     * R5: sixty-four runtime slots in an 8×8 grid all paint their own colour, and changing one
     * slot's content draws the template at most once.
     */
    @Test
    fun sixty_four_slots_all_paint() =
        runComposeUiTest {
            val instrumentation = VektorInstrumentation()
            var recoloured by mutableStateOf(value = false)
            setContent {
                CompositionLocalProvider(LocalVektorInstrumentation provides instrumentation) {
                    Canvas100(BASE) {
                        for (row in 0 until GRID) {
                            for (column in 0 until GRID) {
                                Slot(row * GRID + column, SlotPlacement.Top, geometry = { cell(column, row) }) {
                                    Fill(choose(recoloured && row == 0 && column == 0, SlotBlue, cellColor(column, row)))
                                }
                            }
                        }
                    }
                }
            }
            waitForIdle()
            val px = pixels("c")
            for (row in 0 until GRID) {
                for (column in 0 until GRID) {
                    px.assertColorAt((column + 0.5f) * CELL, (row + 0.5f) * CELL, cellColor(column, row), TOLERANCE, "cell $column,$row")
                }
            }
            val draws = instrumentation.templateDraws
            recoloured = true
            waitForIdle()
            pixels("c").assertColorAt(CELL / 2f, CELL / 2f, SlotBlue, TOLERANCE, "recoloured cell")
            assertTrue(
                instrumentation.templateDraws - draws <= 1,
                "template draws after one content change: ${instrumentation.templateDraws - draws}",
            )
        }

    /**
     * R9, AC5: swapping the `order` of two slots at one placement swaps which paints on top,
     * without re-projecting the template.
     */
    @Test
    fun reorder_swaps_overlap() =
        runComposeUiTest {
            val instrumentation = VektorInstrumentation()
            var blueFirst by mutableStateOf(value = true)
            setContent {
                CompositionLocalProvider(LocalVektorInstrumentation provides instrumentation) {
                    Canvas100(BASE) {
                        Slot(
                            "blue",
                            SlotPlacement.Above("base"),
                            geometry = { GRID_BOX },
                            order = choose(blueFirst, 0, 1),
                        ) { Fill(SlotBlue) }
                        Slot(
                            "red",
                            SlotPlacement.Above("base"),
                            geometry = { GRID_BOX },
                            order = choose(blueFirst, 1, 0),
                        ) { Fill(Color.Red) }
                    }
                }
            }
            waitForIdle()
            pixels("c").assertColorAt(50f, 50f, Color.Red, TOLERANCE, "red has the higher order")
            val projections = instrumentation.projections
            blueFirst = false
            waitForIdle()
            pixels("c").assertColorAt(50f, 50f, SlotBlue, TOLERANCE, "blue has the higher order")
            assertEquals(projections, instrumentation.projections, "projections across the order swap")
        }

    /** A placement naming an element that does not exist places nothing and warns once. */
    @Test
    fun unknown_element_warns_once() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            var tick by mutableIntStateOf(0)
            setContent {
                Box(Modifier.size(100.dp)) {
                    Vektor(svg = BASE, modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        check(tick >= 0)
                        Slot("ghost", SlotPlacement.Above("nowhere"), geometry = { GRID_BOX }) { Fill(Color.Red) }
                    }
                }
            }
            waitForIdle()
            repeat(3) {
                tick++
                waitForIdle()
            }
            val warnings = issues.filter { it.severity == Severity.Warning && "nowhere" in it.message }
            assertEquals(1, warnings.size, "one warning for the missing anchor; got $issues")
        }

    /** A placement naming a piece of a text says what the id names instead of denying that it exists. */
    @Test
    fun tspan_anchor_says_what_it_names() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            var tick by mutableIntStateOf(0)
            setContent {
                Box(Modifier.size(100.dp)) {
                    Vektor(svg = TEXT_PIECES, modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        check(tick >= 0)
                        Slot("a", SlotPlacement.Element("name")) { Fill(Color.Red) }
                        Slot("b", SlotPlacement.TopOfGroup("link"), geometry = { GRID_BOX }) { Fill(Color.Red) }
                        Slot("c", SlotPlacement.Above("line")) { Fill(Color.Red) }
                        Slot("d", SlotPlacement.Below("nowhere")) { Fill(Color.Red) }
                    }
                }
            }
            waitForIdle()
            repeat(3) {
                tick++
                waitForIdle()
            }
            val reason = "inside a <text>; slots stand only on elements, such as that <text>; it places nothing"
            assertEquals(
                listOf(
                    "slot 'a' names element id 'name', which is a <tspan> $reason",
                    "slot 'b' names element id 'link', which is an <a> $reason",
                    "slot 'c' has no geometry and no default box for element id 'line'; it is hidden",
                    "slot 'd' names element id 'nowhere', which does not exist; it places nothing",
                ),
                issues.map { it.message },
            )
        }

    /** An anchor in the document but not in the painted tree places nothing and warns once. */
    @Test
    fun missing_anchor_warns_once() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            var tick by mutableIntStateOf(0)
            setContent {
                Box(Modifier.size(100.dp)) {
                    Vektor(svg = WITH_DEFS, modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        check(tick >= 0)
                        Slot("hidden", SlotPlacement.Above("unpainted"), geometry = { GRID_BOX }) { Fill(Color.Red) }
                    }
                }
            }
            waitForIdle()
            repeat(3) {
                tick++
                waitForIdle()
            }
            val warnings = issues.filter { it.severity == Severity.Warning && "unpainted" in it.message }
            assertEquals(
                listOf("slot 'hidden' names element id 'unpainted', which is not in the painted tree; it places nothing"),
                warnings.map { it.message },
            )
        }

    /** An anchor inside an element another slot replaces places nothing and warns once, naming that slot. */
    @Test
    fun anchor_inside_replaced_element_warns_once() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            var tick by mutableIntStateOf(0)
            setContent {
                Box(Modifier.size(100.dp)) {
                    Vektor(svg = NESTED, modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        check(tick >= 0)
                        Slot("outer", SlotPlacement.Element("group")) { Fill(SlotBlue) }
                        Slot("inner", SlotPlacement.Element("child")) { Fill(Color.Red) }
                    }
                }
            }
            waitForIdle()
            repeat(2) {
                tick++
                waitForIdle()
            }
            val warnings = issues.filter { it.severity == Severity.Warning && "'inner'" in it.message }
            assertEquals(
                listOf(
                    "slot 'inner' names element id 'child', which is inside element id 'group', " +
                        "replaced by slot 'outer'; it places nothing",
                ),
                warnings.map { it.message },
            )
        }

    /** A top-of-group slot on a group two other slots replace places nothing and names both. */
    @Test
    fun top_of_replaced_group_warns_once_naming_every_replacing_slot() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            var tick by mutableIntStateOf(0)
            setContent {
                Box(Modifier.size(100.dp)) {
                    Vektor(svg = NESTED, modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        check(tick >= 0)
                        Slot("a", SlotPlacement.Element("group")) { Fill(SlotBlue) }
                        Slot("b", SlotPlacement.Element("group")) { Fill(SlotBlue) }
                        Slot("top", SlotPlacement.TopOfGroup("group"), geometry = { GRID_BOX }) { Fill(Color.Red) }
                        Slot("deep", SlotPlacement.Above("child"), geometry = { GRID_BOX }) { Fill(Color.Red) }
                    }
                }
            }
            waitForIdle()
            repeat(2) {
                tick++
                waitForIdle()
            }
            val warnings = issues.filter { it.severity == Severity.Warning && "places nothing" in it.message }
            assertEquals(
                listOf(
                    "slot 'top' names element id 'group', which is replaced by slot 'a', slot 'b'; it places nothing",
                    "slot 'deep' names element id 'child', which is inside element id 'group', " +
                        "replaced by slot 'a', slot 'b'; it places nothing",
                ),
                warnings.map { it.message },
            )
        }

    /** A slot whose placement has no default box and no geometry is hidden and warns once. */
    @Test
    fun missing_geometry_warns_once() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            var tick by mutableIntStateOf(0)
            setContent {
                Box(Modifier.size(100.dp)) {
                    Vektor(svg = BASE, modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        check(tick >= 0)
                        Slot("bare", SlotPlacement.Top) { Fill(Color.Red) }
                    }
                }
            }
            waitForIdle()
            repeat(3) {
                tick++
                waitForIdle()
            }
            val warnings = issues.filter { it.severity == Severity.Warning && "no geometry" in it.message }
            assertEquals(1, warnings.size, "one warning for the missing geometry; got $issues")
        }

    /** The skew warning fires once per slot, not on every splice. */
    @Test
    fun skew_warns_once_per_slot() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            var extra by mutableStateOf(value = false)
            setContent {
                Box(Modifier.size(100.dp)) {
                    Vektor(
                        svg = SKEWED,
                        modifier = Modifier.fillMaxSize(),
                        onIssue = { issues += it },
                    ) {
                        Slot("s", SlotPlacement.Element("target")) { Fill(Color.Red) }
                        if (extra) {
                            Slot("x", SlotPlacement.Top, geometry = { GRID_BOX }) { Fill(SlotBlue) }
                        }
                    }
                }
            }
            waitForIdle()
            repeat(2) {
                extra = !extra
                waitForIdle()
                extra = !extra
                waitForIdle()
            }
            val warnings = issues.filter { it.severity == Severity.Warning && "skew" in it.message }
            assertEquals(1, warnings.size, "one skew warning for the one skewed slot; got $issues")
            assertTrue(warnings.single().message.contains("'s'"), "the warning names the slot key")
        }
}

private const val TOLERANCE: Float = 3f / 255f
private const val GRID = 8
private const val CELL = 12.5f
private const val CELL_INSET = 1.25f
private const val BASE =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">""" +
        """<rect id="base" x="0" y="0" width="100" height="100" fill="#00ff00"/></svg>"""
private const val SKEWED =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><g transform="skewX(20)">""" +
        """<rect id="target" x="20" y="30" width="40" height="40" fill="#ff0000"/></g></svg>"""
private const val WITH_DEFS =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><defs>""" +
        """<rect id="unpainted" width="10" height="10"/></defs>""" +
        """<rect id="base" x="0" y="0" width="100" height="100" fill="#00ff00"/></svg>"""
private const val NESTED =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><g id="group">""" +
        """<rect id="child" x="0" y="0" width="100" height="100" fill="#00ff00"/></g></svg>"""

/** An id on a `<tspan>` in a `<textPath>`, on an inline `<a>` and on the `<text>` around them. */
private const val TEXT_PIECES =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><path id="curve" d="M0 50H100"/>""" +
        """<text id="line" y="50"><a id="link" href="#x">To</a>""" +
        """<textPath href="#curve">Dear <tspan>you, <tspan id="name">Ada</tspan></tspan></textPath></text></svg>"""

private val GRID_BOX = SlotGeometry(Rect(10f, 10f, 80f, 80f))

private fun cell(
    column: Int,
    row: Int,
): SlotGeometry = SlotGeometry(Rect(column * CELL + CELL_INSET, row * CELL + CELL_INSET, CELL - 2 * CELL_INSET, CELL - 2 * CELL_INSET))

private fun cellColor(
    column: Int,
    row: Int,
): Color = Color(red = (column * 32 + 16) / 255f, green = (row * 32 + 16) / 255f, blue = 0.5f)

/** Remembers one identity per [name] in [identities] and fails if a recomposition sees a different one. */
@Composable
private fun RememberedIdentity(
    name: String,
    identities: MutableMap<String, Any>,
) {
    val identity = remember { Any() }
    assertSame(identities.getOrPut(name) { identity }, identity, "slot '$name' lost its remembered state")
    Fill(Color.Red)
}

/** [whenTrue] if [condition] holds, else [whenFalse]. */
private fun <T> choose(
    condition: Boolean,
    whenTrue: T,
    whenFalse: T,
): T {
    if (condition) {
        return whenTrue
    }
    return whenFalse
}
