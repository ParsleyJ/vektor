package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.document.model.ConvolveEdgeMode
import com.parsleyj.vektor.document.model.MorphologyOperator
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.projection.FilterGraphSpec
import com.parsleyj.vektor.scene.projection.FilterInputSpec
import com.parsleyj.vektor.scene.projection.FilterNodeSpec
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [triageEffect] and [isDisabledPassThrough] over plain filter graphs. */
class EffectTriageTest {
    @Test
    fun `shader narrowing returns only shader steps`() {
        val shader = RenderEffectSpec.Shader(effect = "tint")

        assertEquals(expected = shader, actual = shader.shaderStepOrNull())
        assertNull(actual = RenderEffectSpec.Blur(radius = 1f).shaderStepOrNull())
    }

    @Test
    fun `an empty graph draws its children unfiltered`() {
        assertEquals(expected = EffectTriage.Unfiltered, actual = triageEffect(effect = graphOf()))
    }

    @Test
    fun `an in-error convolution anywhere suppresses the element`() {
        val graph = graphOf(convolve(disabled = true), RenderEffectSpec.Blur(radius = 2f))

        assertEquals(expected = EffectTriage.Suppressed, actual = triageEffect(effect = graph))
    }

    @Test
    fun `a graph with valid primitives is filtered`() {
        val graph = graphOf(convolve(disabled = false), RenderEffectSpec.Blur(radius = 0f))

        assertEquals(expected = EffectTriage.Filtered, actual = triageEffect(effect = graph))
    }

    @Test
    fun `a blur without spread and a morphology with a zero radius pass through`() {
        assertTrue(actual = isDisabledPassThrough(op = RenderEffectSpec.Blur(radius = 0f)))
        assertTrue(
            actual =
                isDisabledPassThrough(
                    op = RenderEffectSpec.Morphology(operator = MorphologyOperator.Erode, rx = 2f, ry = 0f),
                ),
        )
        assertFalse(actual = isDisabledPassThrough(op = RenderEffectSpec.Blur(radius = 1f)))
        assertFalse(
            actual =
                isDisabledPassThrough(
                    op = RenderEffectSpec.Morphology(operator = MorphologyOperator.Dilate, rx = 1f, ry = 1f),
                ),
        )
        assertFalse(
            actual =
                isDisabledPassThrough(
                    op = RenderEffectSpec.Flood(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)),
                ),
        )
    }

    private fun graphOf(vararg ops: RenderEffectSpec): FilterGraphSpec =
        FilterGraphSpec(
            nodes =
                ops
                    .map {
                        FilterNodeSpec(op = it, inputs = persistentListOf(FilterInputSpec.SourceGraphic))
                    }.toPersistentList(),
        )

    private fun convolve(disabled: Boolean): RenderEffectSpec.ConvolveMatrix =
        RenderEffectSpec.ConvolveMatrix(
            orderX = 1,
            orderY = 1,
            kernel = persistentListOf(1f),
            divisor = 1f,
            bias = 0f,
            targetX = 0,
            targetY = 0,
            edgeMode = ConvolveEdgeMode.Duplicate,
            preserveAlpha = false,
            disabled = disabled,
        )
}
