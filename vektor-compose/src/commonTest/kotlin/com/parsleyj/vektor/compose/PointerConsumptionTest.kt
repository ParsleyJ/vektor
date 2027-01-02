package com.parsleyj.vektor.compose

import com.parsleyj.vektor.compose.internal.inbound.consumesPointerChange
import com.parsleyj.vektor.document.model.NodeId
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The consumption policy (ADR-0033): which raw changes an enclosing scrollable must not see. */
class PointerConsumptionTest {
    private val node = NodeId.mint()

    @Test
    fun `a scroll over a node is consumed`() {
        assertTrue(actual = consumesPointerChange(kind = SvgPointerKind.Scroll, node = node, pressed = false))
    }

    @Test
    fun `a scroll over empty space is not consumed`() {
        assertFalse(actual = consumesPointerChange(kind = SvgPointerKind.Scroll, node = null, pressed = false))
    }

    @Test
    fun `a drag of a pressed pointer over a node is consumed`() {
        assertTrue(actual = consumesPointerChange(kind = SvgPointerKind.Move, node = node, pressed = true))
    }

    @Test
    fun `a drag that began over empty space is not consumed`() {
        assertFalse(actual = consumesPointerChange(kind = SvgPointerKind.Move, node = null, pressed = true))
    }

    @Test
    fun `a hover move is never consumed`() {
        assertFalse(actual = consumesPointerChange(kind = SvgPointerKind.Move, node = node, pressed = false))
    }

    @Test
    fun `down and up are never consumed`() {
        assertFalse(actual = consumesPointerChange(kind = SvgPointerKind.Down, node = node, pressed = true))
        assertFalse(actual = consumesPointerChange(kind = SvgPointerKind.Up, node = node, pressed = false))
    }
}
