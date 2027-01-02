package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.fail

/**
 * Projection equivalence tests for the `<a>` transparent wrapper.
 *
 * An `<a>` container must project identically to a `<g>` container
 * wrapping the same children: same child count, same geometry, same
 * resolved fill, same CTM contribution from a `transform` attribute.
 */
class AnchorProjectionTest {
    @Test
    fun `anchor wrapped shape projects identically to group wrapped shape`() =
        runTest {
            // Both documents contain the same geometry: a 10×10 rect with green fill.
            val anchorRoot =
                projectRootContainer(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<a><rect x="0" y="0" width="10" height="10" fill="#008000"/></a>""" +
                            """</svg>""",
                )
            val groupRoot =
                projectRootContainer(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<g><rect x="0" y="0" width="10" height="10" fill="#008000"/></g>""" +
                            """</svg>""",
                )

            // Both must project to exactly one child Container (the <a>/<g> wrapper).
            assertEquals(
                expected = 1,
                actual = anchorRoot.children.size,
                message = "<a> must produce exactly one child container just like <g>",
            )
            assertEquals(
                expected = 1,
                actual = groupRoot.children.size,
                message = "<g> reference must produce exactly one child container",
            )

            val anchorChild = assertIs<Container>(value = anchorRoot.children[0])
            val groupChild = assertIs<Container>(value = groupRoot.children[0])

            // Both wrappers must have one PathLike child (the rect).
            assertEquals(expected = 1, actual = anchorChild.children.size)
            assertEquals(expected = 1, actual = groupChild.children.size)

            val anchorLeaf = assertIs<PathLike>(value = anchorChild.children[0])
            val groupLeaf = assertIs<PathLike>(value = groupChild.children[0])

            // Geometry and paint must be identical.
            assertEquals(
                expected = groupLeaf.bounds,
                actual = anchorLeaf.bounds,
                message = "anchor-wrapped rect bounds must equal group-wrapped rect bounds",
            )
            assertEquals(
                expected = groupLeaf.fill,
                actual = anchorLeaf.fill,
                message = "anchor-wrapped rect fill must equal group-wrapped rect fill",
            )
        }

    @Test
    fun `transform on anchor applies to child geometry`() =
        runTest {
            // <a transform="translate(50,0)"> shifts the child's projected CTM by 50 in x,
            // matching the <g> baseline.
            val anchorRoot =
                projectRootContainer(
                    xml =
                        """<svg viewBox="0 0 200 100">""" +
                            """<a transform="translate(50,0)"><rect x="0" y="0" width="10" height="10"/></a>""" +
                            """</svg>""",
                )
            val groupRoot =
                projectRootContainer(
                    xml =
                        """<svg viewBox="0 0 200 100">""" +
                            """<g transform="translate(50,0)"><rect x="0" y="0" width="10" height="10"/></g>""" +
                            """</svg>""",
                )

            val anchorWrapper = assertIs<Container>(value = anchorRoot.children.single())
            val groupWrapper = assertIs<Container>(value = groupRoot.children.single())

            // The wrapper Container's CTM must carry the translate in both cases.
            assertEquals(
                expected = groupWrapper.ctm,
                actual = anchorWrapper.ctm,
                message = "anchor wrapper CTM must equal group wrapper CTM when both carry translate(50,0)",
            )

            val anchorLeaf = assertIs<PathLike>(value = anchorWrapper.children.single())
            val groupLeaf = assertIs<PathLike>(value = groupWrapper.children.single())

            assertEquals(
                expected = groupLeaf.bounds,
                actual = anchorLeaf.bounds,
                message = "anchor-child geometry bounds must equal group-child geometry bounds",
            )
        }

    @Test
    fun `presentation attr on anchor inherits to child`() =
        runTest {
            // <a fill="#008000"> carries green fill; the cascade must push it down to
            // the uncoloured child <rect>, matching a <g fill="#008000"> baseline.
            val anchorRoot =
                projectRootContainer(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<a fill="#008000"><rect x="0" y="0" width="10" height="10"/></a>""" +
                            """</svg>""",
                )
            val groupRoot =
                projectRootContainer(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<g fill="#008000"><rect x="0" y="0" width="10" height="10"/></g>""" +
                            """</svg>""",
                )

            val anchorWrapper = assertIs<Container>(value = anchorRoot.children.single())
            val groupWrapper = assertIs<Container>(value = groupRoot.children.single())

            val anchorLeaf = assertIs<PathLike>(value = anchorWrapper.children.single())
            val groupLeaf = assertIs<PathLike>(value = groupWrapper.children.single())

            // The resolved fill on the child must be the same green in both trees.
            assertEquals(
                expected = groupLeaf.fill,
                actual = anchorLeaf.fill,
                message = "fill from <a fill=#008000> must cascade to child just as <g fill=#008000> does",
            )
            // Sanity-check against the expected resolved colour (SVG #008000 = (0, 0.502, 0, 1)).
            val expectedGreen =
                ResolvedPaint.Solid(color = Color.Resolved(r = 0f, g = 0x80.toFloat() / 0xff.toFloat(), b = 0f, a = 1f))
            assertEquals(
                expected = expectedGreen,
                actual = anchorLeaf.fill,
                message = "the resolved fill must be SVG named-colour 'green' = #008000",
            )
        }

    /**
     * Parse [xml], run the full pipeline (expand uses → cascade style →
     * project geometry), and return the single root [Container].
     */
    private suspend fun projectRootContainer(xml: String): Container {
        val doc = VektorParser.parse(xml = xml).doc
        val tree = ProjectAssembly.pipeline().renderTree(document = doc)
        return tree.single() as? Container ?: fail(message = "expected a single root Container, got: $tree")
    }
}
