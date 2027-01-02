package com.parsleyj.vektor

import com.parsleyj.vektor.build.document
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.style.EnableBackground
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * The `enableBackground` attribute of the container factories ([Build.g],
 * [Build.svg], [Build.symbol] and their DSL twins): it folds into the
 * node's [Style.enableBackground], the parameter wins over the style field,
 * and `null` leaves the style untouched. Only containers where a backdrop
 * root can form carry the attribute — shaders inside clip paths, masks,
 * markers, patterns and defs are ignored, so those factories stay without
 * it.
 */
class EnableBackgroundBuildTest {
    @Test
    fun `the g factory folds the enableBackground attribute into the style`() {
        val node = Build.g(children = persistentListOf(), enableBackground = EnableBackground.New(region = null))
        assertEquals(expected = EnableBackground.New(region = null), actual = node.style.enableBackground)
    }

    @Test
    fun `the attribute parameter wins over the style field`() {
        val region = Rect(x = 1f, y = 2f, width = 3f, height = 4f)
        val node =
            Build.g(
                children = persistentListOf(),
                style = Style(enableBackground = EnableBackground.Accumulate),
                enableBackground = EnableBackground.New(region = region),
            )
        assertEquals(expected = EnableBackground.New(region = region), actual = node.style.enableBackground)
    }

    @Test
    fun `a null attribute parameter keeps the style field`() {
        val node =
            Build.g(
                children = persistentListOf(),
                style = Style(enableBackground = EnableBackground.New(region = null)),
            )
        assertEquals(expected = EnableBackground.New(region = null), actual = node.style.enableBackground)
    }

    @Test
    fun `the svg factory takes the attribute`() {
        val node =
            Build.svg(
                viewBox = null,
                children = persistentListOf(),
                enableBackground = EnableBackground.New(region = null),
            )
        assertEquals(expected = EnableBackground.New(region = null), actual = node.style.enableBackground)
    }

    @Test
    fun `the symbol factory takes the attribute`() {
        val node = Build.symbol(children = persistentListOf(), enableBackground = EnableBackground.New(region = null))
        assertEquals(expected = EnableBackground.New(region = null), actual = node.style.enableBackground)
    }

    @Test
    fun `the DSL block forms take the attribute`() {
        val doc =
            Build.document {
                svg(viewBox = null, enableBackground = EnableBackground.New(region = null)) {
                    g(enableBackground = EnableBackground.New(region = Rect(x = 1f, y = 2f, width = 3f, height = 4f))) {
                        rect(x = 0f, y = 0f, width = 1f, height = 1f)
                    }
                }
            }
        assertEquals(expected = EnableBackground.New(region = null), actual = doc.root.style.enableBackground)
        val group = assertIs<SvgG>(value = doc.root.children.single())
        assertEquals(
            expected = EnableBackground.New(region = Rect(x = 1f, y = 2f, width = 3f, height = 4f)),
            actual = group.style.enableBackground,
        )
    }

    @Test
    fun `a container without the attribute keeps the property unset`() {
        val node = Build.g(children = persistentListOf())
        assertNull(actual = node.style.enableBackground)
    }
}
