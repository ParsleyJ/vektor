package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.model.NodeId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class NodeIdTest {
    @Test
    fun `two independent mints are not equal`() {
        val a = NodeId.mint()
        val b = NodeId.mint()
        assertNotEquals(illegal = a, actual = b)
    }

    @Test
    fun `raw Long roundtrip`() {
        assertEquals(expected = 42L, actual = NodeId(raw = 42L).raw)
    }

    @Test
    fun `equality by raw value`() {
        assertEquals(expected = NodeId(raw = 1L), actual = NodeId(raw = 1L))
        assertNotEquals(illegal = NodeId(raw = 1L), actual = NodeId(raw = 2L))
    }

    @Test
    fun `many independent mints are all distinct`() {
        val ids = (1..100).map { NodeId.mint() }
        assertEquals(expected = 100, actual = ids.toSet().size)
    }

    @Test
    fun `mint produces strictly increasing raw values`() {
        val a = NodeId.mint()
        val b = NodeId.mint()
        assertTrue(actual = b.raw > a.raw, message = "expected ${b.raw} > ${a.raw}")
    }
}
