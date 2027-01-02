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
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Slot identity, add and remove, reorder and warnings for runtime slots. */
@OptIn(ExperimentalTestApi::class)
class SlotLifecycleTest {
    /** Under Compose's `key`, a slot keeps its content state when the declarations are reordered. */
    @Test
    fun state_survives_reorder() =
        runComposeUiTest {
            val identities = mutableMapOf<String, Any>()
            var reversed by mutableStateOf(value = false)
            setContent {
                Canvas100(svg = BASE) {
                    val keys =
                        listOf(
                            "a",
                            "b",
                        ).let { choose(condition = reversed, whenTrue = it.reversed(), whenFalse = it) }
                    for (key in keys) {
                        key(key) {
                            Slot(key = key, placement = SlotPlacement.Above(id = "base"), geometry = { GRID_BOX }) {
                                RememberedIdentity(name = key, identities = identities)
                            }
                        }
                    }
                }
            }
            waitForIdle()
            reversed = true
            waitForIdle()
            assertEquals(expected = 2, actual = identities.size)
        }

    /** A slot keeps its content state when its placement and order change, a new key gets fresh state. */
    @Test
    fun state_survives_placement_change() =
        runComposeUiTest {
            val identities = mutableMapOf<String, Any>()
            var moved by mutableStateOf(value = false)
            setContent {
                Canvas100(svg = BASE) {
                    val placement =
                        choose(
                            condition = moved,
                            whenTrue = SlotPlacement.Top,
                            whenFalse = SlotPlacement.Above(id = "base"),
                        )
                    Slot(key = "a", placement = placement, geometry = {
                        GRID_BOX
                    }, order = choose(condition = moved, whenTrue = 3, whenFalse = 0)) {
                        RememberedIdentity(name = "a", identities = identities)
                    }
                    Slot(
                        key =
                            choose(
                                condition = moved,
                                whenTrue = "fresh",
                                whenFalse = "b",
                            ),
                        placement = SlotPlacement.Top,
                        geometry = {
                            GRID_BOX
                        },
                    ) {
                        RememberedIdentity(
                            name = choose(condition = moved, whenTrue = "fresh", whenFalse = "b"),
                            identities = identities,
                        )
                    }
                }
            }
            waitForIdle()
            moved = true
            waitForIdle()
            assertEquals(expected = setOf("a", "b", "fresh"), actual = identities.keys)
        }

    /** Emitting a slot adds it and stopping removes it. */
    @Test
    fun add_and_remove() =
        runComposeUiTest {
            var shown by mutableStateOf(value = false)
            setContent {
                Canvas100(svg = BASE) {
                    if (shown) {
                        Slot(
                            key = "s",
                            placement = SlotPlacement.Above(id = "base"),
                            geometry = { GRID_BOX },
                        ) { Fill(color = SlotBlue) }
                    }
                }
            }
            waitForIdle()
            pixels(
                tag = "c",
            ).assertColorAt(
                x = 50f,
                y = 50f,
                expected = Color.Green,
                tolerance = TOLERANCE,
                what = "before the slot is declared",
            )
            shown = true
            waitForIdle()
            pixels(
                tag = "c",
            ).assertColorAt(x = 50f, y = 50f, expected = SlotBlue, tolerance = TOLERANCE, what = "slot declared")
            shown = false
            waitForIdle()
            pixels(
                tag = "c",
            ).assertColorAt(x = 50f, y = 50f, expected = Color.Green, tolerance = TOLERANCE, what = "slot removed")
        }

    /**
     * Sixty-four runtime slots in an 8×8 grid all paint their own colour, and changing one
     * slot's content draws the template at most once.
     */
    @Test
    fun sixty_four_slots_all_paint() =
        runComposeUiTest {
            val instrumentation = VektorInstrumentation()
            var recoloured by mutableStateOf(value = false)
            setContent {
                CompositionLocalProvider(value = LocalVektorInstrumentation provides instrumentation) {
                    Canvas100(svg = BASE) {
                        for (row in 0 until GRID) {
                            for (column in 0 until GRID) {
                                Slot(
                                    key = row * GRID + column,
                                    placement = SlotPlacement.Top,
                                    geometry = { cell(column = column, row = row) },
                                ) {
                                    Fill(
                                        color =
                                            choose(
                                                condition = recoloured && row == 0 && column == 0,
                                                whenTrue = SlotBlue,
                                                whenFalse = cellColor(column = column, row = row),
                                            ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            waitForIdle()
            val px = pixels(tag = "c")
            for (row in 0 until GRID) {
                for (column in 0 until GRID) {
                    px.assertColorAt(
                        x = (column + 0.5f) * CELL,
                        y = (row + 0.5f) * CELL,
                        expected = cellColor(column = column, row = row),
                        tolerance = TOLERANCE,
                        what = "cell $column,$row",
                    )
                }
            }
            val draws = instrumentation.templateDraws
            recoloured = true
            waitForIdle()
            pixels(
                tag = "c",
            ).assertColorAt(
                x = CELL / 2f,
                y = CELL / 2f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "recoloured cell",
            )
            assertTrue(
                actual = instrumentation.templateDraws - draws <= 1,
                message = "template draws after one content change: ${instrumentation.templateDraws - draws}",
            )
        }

    /**
     * Swapping the `order` of two slots at one placement swaps which paints on top,
     * without re-projecting the template.
     */
    @Test
    fun reorder_swaps_overlap() =
        runComposeUiTest {
            val instrumentation = VektorInstrumentation()
            var blueFirst by mutableStateOf(value = true)
            setContent {
                CompositionLocalProvider(value = LocalVektorInstrumentation provides instrumentation) {
                    Canvas100(svg = BASE) {
                        Slot(
                            key = "blue",
                            placement = SlotPlacement.Above(id = "base"),
                            geometry = { GRID_BOX },
                            order = choose(condition = blueFirst, whenTrue = 0, whenFalse = 1),
                        ) { Fill(color = SlotBlue) }
                        Slot(
                            key = "red",
                            placement = SlotPlacement.Above(id = "base"),
                            geometry = { GRID_BOX },
                            order = choose(condition = blueFirst, whenTrue = 1, whenFalse = 0),
                        ) { Fill(color = Color.Red) }
                    }
                }
            }
            waitForIdle()
            pixels(
                tag = "c",
            ).assertColorAt(
                x = 50f,
                y = 50f,
                expected = Color.Red,
                tolerance = TOLERANCE,
                what = "red has the higher order",
            )
            val projections = instrumentation.projections
            blueFirst = false
            waitForIdle()
            pixels(
                tag = "c",
            ).assertColorAt(
                x = 50f,
                y = 50f,
                expected = SlotBlue,
                tolerance = TOLERANCE,
                what = "blue has the higher order",
            )
            assertEquals(
                expected = projections,
                actual = instrumentation.projections,
                message = "projections across the order swap",
            )
        }

    /** A placement naming an element that does not exist places nothing and warns once. */
    @Test
    fun unknown_element_warns_once() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            var tick by mutableIntStateOf(value = 0)
            setContent {
                Box(modifier = Modifier.size(size = 100.dp)) {
                    Vektor(svg = BASE, modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        check(value = tick >= 0)
                        Slot(key = "ghost", placement = SlotPlacement.Above(id = "nowhere"), geometry = {
                            GRID_BOX
                        }) { Fill(color = Color.Red) }
                    }
                }
            }
            waitForIdle()
            repeat(times = 3) {
                tick++
                waitForIdle()
            }
            val warnings = issues.filter { it.severity == Severity.Warning && "nowhere" in it.message }
            assertEquals(
                expected = 1,
                actual = warnings.size,
                message = "one warning for the missing anchor; got $issues",
            )
        }

    /** A placement naming a piece of a text says what the id names instead of denying that it exists. */
    @Test
    fun tspan_anchor_says_what_it_names() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            var tick by mutableIntStateOf(value = 0)
            setContent {
                Box(modifier = Modifier.size(size = 100.dp)) {
                    Vektor(svg = TEXT_PIECES, modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        check(value = tick >= 0)
                        Slot(key = "a", placement = SlotPlacement.Element(id = "name")) { Fill(color = Color.Red) }
                        Slot(
                            key = "b",
                            placement = SlotPlacement.TopOfGroup(id = "link"),
                            geometry = { GRID_BOX },
                        ) { Fill(color = Color.Red) }
                        Slot(key = "c", placement = SlotPlacement.Above(id = "line")) { Fill(color = Color.Red) }
                        Slot(key = "d", placement = SlotPlacement.Below(id = "nowhere")) { Fill(color = Color.Red) }
                    }
                }
            }
            waitForIdle()
            repeat(times = 3) {
                tick++
                waitForIdle()
            }
            val reason = "which is a <tspan> or <a> inside a <text>; slots stand only on elements, such as that <text>; it places nothing"
            assertEquals(
                expected =
                    listOf(
                        "slot 'a' names element id 'name', $reason",
                        "slot 'b' names element id 'link', $reason",
                        "slot 'c' has no geometry and no default box for element id 'line'; it is hidden",
                        "slot 'd' names element id 'nowhere', which does not exist; it places nothing",
                    ),
                actual = issues.map { it.message },
            )
        }

    /** An anchor in the document but not in the painted tree places nothing and warns once. */
    @Test
    fun missing_anchor_warns_once() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            var tick by mutableIntStateOf(value = 0)
            setContent {
                Box(modifier = Modifier.size(size = 100.dp)) {
                    Vektor(svg = WITH_DEFS, modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        check(value = tick >= 0)
                        Slot(key = "hidden", placement = SlotPlacement.Above(id = "unpainted"), geometry = {
                            GRID_BOX
                        }) { Fill(color = Color.Red) }
                    }
                }
            }
            waitForIdle()
            repeat(times = 3) {
                tick++
                waitForIdle()
            }
            val warnings = issues.filter { it.severity == Severity.Warning && "unpainted" in it.message }
            assertEquals(
                expected =
                    listOf(
                        element = "slot 'hidden' names element id 'unpainted', which is not in the painted tree; it places nothing",
                    ),
                actual = warnings.map { it.message },
            )
        }

    /** An anchor inside an element another slot replaces places nothing and warns once, naming that slot. */
    @Test
    fun anchor_inside_replaced_element_warns_once() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            var tick by mutableIntStateOf(value = 0)
            setContent {
                Box(modifier = Modifier.size(size = 100.dp)) {
                    Vektor(svg = NESTED, modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        check(value = tick >= 0)
                        Slot(key = "outer", placement = SlotPlacement.Element(id = "group")) { Fill(color = SlotBlue) }
                        Slot(key = "inner", placement = SlotPlacement.Element(id = "child")) { Fill(color = Color.Red) }
                    }
                }
            }
            waitForIdle()
            repeat(times = 2) {
                tick++
                waitForIdle()
            }
            val warnings = issues.filter { it.severity == Severity.Warning && "'inner'" in it.message }
            assertEquals(
                expected =
                    listOf(
                        element =
                            "slot 'inner' names element id 'child', which is inside element id 'group', " +
                                "replaced by slot 'outer'; it places nothing",
                    ),
                actual = warnings.map { it.message },
            )
        }

    /** A top-of-group slot on a group two other slots replace places nothing and names both. */
    @Test
    fun top_of_replaced_group_warns_once_naming_every_replacing_slot() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            var tick by mutableIntStateOf(value = 0)
            setContent {
                Box(modifier = Modifier.size(size = 100.dp)) {
                    Vektor(svg = NESTED, modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        check(value = tick >= 0)
                        Slot(key = "a", placement = SlotPlacement.Element(id = "group")) { Fill(color = SlotBlue) }
                        Slot(key = "b", placement = SlotPlacement.Element(id = "group")) { Fill(color = SlotBlue) }
                        Slot(key = "top", placement = SlotPlacement.TopOfGroup(id = "group"), geometry = {
                            GRID_BOX
                        }) { Fill(color = Color.Red) }
                        Slot(
                            key = "deep",
                            placement = SlotPlacement.Above(id = "child"),
                            geometry = { GRID_BOX },
                        ) { Fill(color = Color.Red) }
                    }
                }
            }
            waitForIdle()
            repeat(times = 2) {
                tick++
                waitForIdle()
            }
            val warnings = issues.filter { it.severity == Severity.Warning && "places nothing" in it.message }
            assertEquals(
                expected =
                    listOf(
                        "slot 'top' names element id 'group', which is replaced by slot 'a', slot 'b'; it places nothing",
                        "slot 'deep' names element id 'child', which is inside element id 'group', " +
                            "replaced by slot 'a', slot 'b'; it places nothing",
                    ),
                actual = warnings.map { it.message },
            )
        }

    /** A slot whose placement has no default box and no geometry is hidden and warns once. */
    @Test
    fun missing_geometry_warns_once() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            var tick by mutableIntStateOf(value = 0)
            setContent {
                Box(modifier = Modifier.size(size = 100.dp)) {
                    Vektor(svg = BASE, modifier = Modifier.fillMaxSize(), onIssue = { issues += it }) {
                        check(value = tick >= 0)
                        Slot(key = "bare", placement = SlotPlacement.Top) { Fill(color = Color.Red) }
                    }
                }
            }
            waitForIdle()
            repeat(times = 3) {
                tick++
                waitForIdle()
            }
            val warnings = issues.filter { it.severity == Severity.Warning && "no geometry" in it.message }
            assertEquals(
                expected = 1,
                actual = warnings.size,
                message = "one warning for the missing geometry; got $issues",
            )
        }

    /** The skew warning fires once per slot, not on every splice. */
    @Test
    fun skew_warns_once_per_slot() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            var extra by mutableStateOf(value = false)
            setContent {
                Box(modifier = Modifier.size(size = 100.dp)) {
                    Vektor(
                        svg = SKEWED,
                        modifier = Modifier.fillMaxSize(),
                        onIssue = { issues += it },
                    ) {
                        Slot(key = "s", placement = SlotPlacement.Element(id = "target")) { Fill(color = Color.Red) }
                        if (extra) {
                            Slot(
                                key = "x",
                                placement = SlotPlacement.Top,
                                geometry = { GRID_BOX },
                            ) { Fill(color = SlotBlue) }
                        }
                    }
                }
            }
            waitForIdle()
            repeat(times = 2) {
                extra = !extra
                waitForIdle()
                extra = !extra
                waitForIdle()
            }
            val warnings = issues.filter { it.severity == Severity.Warning && "skew" in it.message }
            assertEquals(
                expected = 1,
                actual = warnings.size,
                message = "one skew warning for the one skewed slot; got $issues",
            )
            assertTrue(
                actual = warnings.single().message.contains(other = "'s'"),
                message = "the warning names the slot key",
            )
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

private val GRID_BOX = SlotGeometry(box = Rect(x = 10f, y = 10f, width = 80f, height = 80f))

private fun cell(
    column: Int,
    row: Int,
): SlotGeometry =
    SlotGeometry(
        box =
            Rect(
                x = column * CELL + CELL_INSET,
                y = row * CELL + CELL_INSET,
                width =
                    CELL - 2 * CELL_INSET,
                height = CELL - 2 * CELL_INSET,
            ),
    )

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
    assertSame(
        expected =
            identities.getOrPut(key = name) {
                identity
            },
        actual = identity,
        message = "slot '$name' lost its remembered state",
    )
    Fill(color = Color.Red)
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
