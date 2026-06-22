package com.parsleyj.vektor.core.geometry

import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.testutil.assertCloseTo
import kotlin.test.Test

class LengthTest {
    private val ctx96 = LengthContext(viewportRefLength = 200f, fontSize = 16f, dpi = 96f)

    @Test
    fun `USER unit passes through`() {
        assertCloseTo(50f, Length(50f, LengthUnit.USER).resolve(ctx96))
    }

    @Test
    fun `PX unit passes through`() {
        assertCloseTo(50f, Length(50f, LengthUnit.PX).resolve(ctx96))
    }

    @Test
    fun `PT at 96dpi - uses 96 over 72`() {
        assertCloseTo(96f / 72f, Length(1f, LengthUnit.PT).resolve(ctx96))
        assertCloseTo(96f * 12f / 72f, Length(12f, LengthUnit.PT).resolve(ctx96))
    }

    @Test
    fun `PC at 96dpi`() {
        // 1pc = 12pt = 12 * 96/72 = 16 px
        assertCloseTo(16f, Length(1f, LengthUnit.PC).resolve(ctx96))
    }

    @Test
    fun `MM at 96dpi`() {
        assertCloseTo(96f / 25.4f, Length(1f, LengthUnit.MM).resolve(ctx96))
    }

    @Test
    fun `CM at 96dpi`() {
        assertCloseTo(96f / 2.54f, Length(1f, LengthUnit.CM).resolve(ctx96))
    }

    @Test
    fun `IN at 96dpi`() {
        assertCloseTo(96f, Length(1f, LengthUnit.IN).resolve(ctx96))
    }

    @Test
    fun `EM uses fontSize`() {
        assertCloseTo(16f, Length(1f, LengthUnit.EM).resolve(ctx96))
        assertCloseTo(24f, Length(1.5f, LengthUnit.EM).resolve(ctx96))
    }

    @Test
    fun `EX is half of fontSize`() {
        assertCloseTo(8f, Length(1f, LengthUnit.EX).resolve(ctx96))
    }

    @Test
    fun `PERCENT uses viewportRefLength`() {
        assertCloseTo(100f, Length(50f, LengthUnit.PERCENT).resolve(ctx96))
        assertCloseTo(0f, Length(0f, LengthUnit.PERCENT).resolve(ctx96))
    }

    @Test
    fun `PERCENT resolution depends on viewportRefLength`() {
        val ctx400 = ctx96.copy(viewportRefLength = 400f)
        assertCloseTo(200f, Length(50f, LengthUnit.PERCENT).resolve(ctx400))
    }

    @Test
    fun `EM resolution depends on fontSize`() {
        val ctx20 = ctx96.copy(fontSize = 20f)
        assertCloseTo(20f, Length(1f, LengthUnit.EM).resolve(ctx20))
    }

    @Test
    fun `EX resolution depends on fontSize`() {
        val ctx20 = ctx96.copy(fontSize = 20f)
        assertCloseTo(10f, Length(1f, LengthUnit.EX).resolve(ctx20))
    }

    @Test
    fun `physical units depend on dpi`() {
        val ctx72 = ctx96.copy(dpi = 72f)
        // 1pt = 72/72 = 1 px at 72dpi
        assertCloseTo(1f, Length(1f, LengthUnit.PT).resolve(ctx72))
        assertCloseTo(72f, Length(1f, LengthUnit.IN).resolve(ctx72))
    }
}
