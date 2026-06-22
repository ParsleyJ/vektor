package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.core.model.NodeId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class NodeIdTest {
    @Test
    fun `two independent mints are not equal`() {
        val a = NodeId.mint()
        val b = NodeId.mint()
        assertNotEquals(a, b)
    }

    @Test
    fun `raw Long roundtrip`() {
        assertEquals(42L, NodeId(42L).raw)
    }

    @Test
    fun `equality by raw value`() {
        assertEquals(NodeId(1L), NodeId(1L))
        assertNotEquals(NodeId(1L), NodeId(2L))
    }

    @Test
    fun `many independent mints are all distinct`() {
        val ids = (1..100).map { NodeId.mint() }
        assertEquals(100, ids.toSet().size)
    }

    @Test
    fun `mint produces strictly increasing raw values`() {
        val a = NodeId.mint()
        val b = NodeId.mint()
        assertTrue(b.raw > a.raw, "expected ${b.raw} > ${a.raw}")
    }
}
