package com.parsleyj.vektor.shared.project.assembly

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.geometry.Affine
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The project assembly builds a working pipeline.
 */
class ProjectModuleGraphTest {
    @Test
    fun `assembly provides everything VektorPipeline needs`() {
        val pipeline = ProjectAssembly.pipeline()
        val doc =
            Build.document(
                root =
                    Build.svg(
                        viewBox = null,
                        children = persistentListOf(Build.rect(x = 0f, y = 0f, width = 1f, height = 1f)),
                    ),
            )
        val tree = pipeline.toCanvas(tree = pipeline.renderTree(document = doc), fit = Affine.identity())
        assertEquals(expected = 1, actual = tree.size)
    }
}
