package com.parsleyj.vektor.compose

import com.parsleyj.vektor.compose.internal.domain.PointerCapture
import com.parsleyj.vektor.document.model.NodeId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Pins the [PointerCapture] state machine (ADR-0033): a pointer keeps the node it went down on until
 * it is released or cancelled, and each pointer id has its own capture.
 */
class PointerCaptureTest {
    private val nodeA = NodeId.mint()
    private val nodeB = NodeId.mint()

    @Test
    fun `a pressed pointer keeps its Down node while it moves over another node`() {
        val capture = PointerCapture()
        capture.onDown(pointerId = 1L, hit = nodeA)
        assertEquals(expected = nodeA, actual = capture.onMove(pointerId = 1L) { nodeB })
    }

    @Test
    fun `a hovering pointer that is not down reports the node under it`() {
        val capture = PointerCapture()
        assertEquals(expected = nodeB, actual = capture.onMove(pointerId = 1L) { nodeB })
    }

    @Test
    fun `a Down over empty space captures no node and still holds the pointer`() {
        val capture = PointerCapture()
        assertNull(actual = capture.onDown(pointerId = 1L, hit = null))
        assertTrue(actual = capture.isCaptured(pointerId = 1L))
        assertNull(actual = capture.onMove(pointerId = 1L) { nodeB })
    }

    @Test
    fun `two simultaneous pointers capture their own nodes independently`() {
        val capture = PointerCapture()
        capture.onDown(pointerId = 1L, hit = nodeA)
        capture.onDown(pointerId = 2L, hit = nodeB)
        assertEquals(expected = nodeA, actual = capture.onMove(pointerId = 1L) { nodeB })
        assertEquals(expected = nodeB, actual = capture.onMove(pointerId = 2L) { nodeA })
        assertEquals(expected = nodeA, actual = capture.onUp(pointerId = 1L) { nodeB })
        assertEquals(expected = nodeB, actual = capture.onMove(pointerId = 2L) { nodeA })
    }

    @Test
    fun `Up releases the capture so the next move reports the node under the pointer`() {
        val capture = PointerCapture()
        capture.onDown(pointerId = 1L, hit = nodeA)
        assertEquals(expected = nodeA, actual = capture.onUp(pointerId = 1L) { nodeB })
        assertFalse(actual = capture.isCaptured(pointerId = 1L))
        assertEquals(expected = nodeB, actual = capture.onMove(pointerId = 1L) { nodeB })
    }

    @Test
    fun `Up of a pointer that was never down reports the node under it`() {
        val capture = PointerCapture()
        assertEquals(expected = nodeB, actual = capture.onUp(pointerId = 1L) { nodeB })
    }

    @Test
    fun `Cancel reports the captured node and releases the capture`() {
        val capture = PointerCapture()
        capture.onDown(pointerId = 1L, hit = nodeA)
        assertEquals(expected = nodeA, actual = capture.onCancel(pointerId = 1L))
        assertFalse(actual = capture.isCaptured(pointerId = 1L))
        assertNull(actual = capture.onCancel(pointerId = 1L))
    }

    @Test
    fun `a hover move after a lost Up releases the stale capture and reports the node under the pointer`() {
        val capture = PointerCapture()
        capture.onDown(pointerId = 1L, hit = nodeA)
        assertEquals(expected = nodeB, actual = capture.onHover(pointerId = 1L) { nodeB })
        assertFalse(actual = capture.isCaptured(pointerId = 1L))
    }
}
