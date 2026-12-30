package com.parsleyj.vektor.compose

import com.parsleyj.vektor.compose.internal.inbound.consumesPointerChange
import com.parsleyj.vektor.core.model.NodeId
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The consumption policy (ADR-0033): which raw changes an enclosing scrollable must not see. */
class PointerConsumptionTest {
    private val node = NodeId.mint()

    @Test
    fun `a scroll over a node is consumed`() {
        assertTrue(consumesPointerChange(SvgPointerKind.Scroll, node, pressed = false))
    }

    @Test
    fun `a scroll over empty space is not consumed`() {
        assertFalse(consumesPointerChange(SvgPointerKind.Scroll, null, pressed = false))
    }

    @Test
    fun `a drag of a pressed pointer over a node is consumed`() {
        assertTrue(consumesPointerChange(SvgPointerKind.Move, node, pressed = true))
    }

    @Test
    fun `a drag that began over empty space is not consumed`() {
        assertFalse(consumesPointerChange(SvgPointerKind.Move, null, pressed = true))
    }

    @Test
    fun `a hover move is never consumed`() {
        assertFalse(consumesPointerChange(SvgPointerKind.Move, node, pressed = false))
    }

    @Test
    fun `down and up are never consumed`() {
        assertFalse(consumesPointerChange(SvgPointerKind.Down, node, pressed = true))
        assertFalse(consumesPointerChange(SvgPointerKind.Up, node, pressed = false))
    }
}
