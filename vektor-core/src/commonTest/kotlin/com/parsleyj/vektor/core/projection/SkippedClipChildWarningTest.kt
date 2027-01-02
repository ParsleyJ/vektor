package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.PatternUnits
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.Visibility
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.testsupport.svgDocOf
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A `<clipPath>` child that cannot clip is skipped with a warning that names it. */
class SkippedClipChildWarningTest {
    /** @covers SVG11.14.3.10 */
    @Test
    fun `text may clip directly or through a use but groups images and indirect uses are warned`() {
        val issues =
            issuesOf(
                Build.circle(cx = 5f, cy = 5f, r = 5f, id = "fine"),
                text(id = "words"),
                Build.use(href = "t", id = "useOfText"),
                Build.use(href = "g", id = "useOfGroup"),
                Build.use(href = "shape", id = "useOfShape"),
                Build.use(href = "indirect", id = "useOfUse"),
                Build.use(href = "indirectShape", id = "useOfUseShape"),
                group(id = "notAllowed"),
                Build.image(href = ImageRef.Unresolved(href = "missing.png"), width = 8f, height = 8f, id = "image"),
            )

        assertTrue(actual = issues.all { issue -> issue.severity == Severity.Warning })
        assertEquals(
            expected = setOf("useOfGroup", "useOfUse", "useOfUseShape", "notAllowed", "image"),
            actual =
                issues
                    .filter {
                        it.message.startsWith(
                            prefix = "<clipPath>",
                        )
                    }.map { it.message.substringAfter(delimiter = "child \"").substringBefore(delimiter = '"') }
                    .toSet(),
        )
    }

    @Test
    fun `every child is reported once however many elements use the clipPath`() {
        val issues = issuesOf(group(id = "one"), group(id = null), group(id = null), userCount = 3)

        assertEquals(
            expected =
                listOf(
                    "<clipPath> \"c\" ignores its group child \"one\": only shapes and text can clip",
                    "<clipPath> \"c\" ignores its group child: only shapes and text can clip",
                    "<clipPath> \"c\" ignores its group child: only shapes and text can clip",
                ),
            actual = issues.map { issue -> issue.message },
        )
    }

    @Test
    fun `a child is reported once however many elements a pattern with the clipPath paints`() {
        val tile =
            Build.rect(
                x = 0f,
                y = 0f,
                width = 9f,
                height = 9f,
                style = Style(clipPath = ClipPathValue.Ref(id = "c")),
            )
        val side = Length(value = 10f, unit = LengthUnit.USER)
        val painted = Style(fill = Paint.Ref(id = "p", fallback = null), stroke = Paint.Ref(id = "p", fallback = null))
        val document =
            svgDocOf(
                Build.clipPath(children = persistentListOf(group(id = "one")), id = "c"),
                Build.pattern(
                    id = "p",
                    tile = persistentListOf(tile),
                    width = side,
                    height = side,
                    patternUnits = PatternUnits.USER_SPACE_ON_USE,
                ),
                Build.rect(x = 0f, y = 0f, width = 60f, height = 60f, style = painted),
                Build.rect(x = 0f, y = 0f, width = 50f, height = 50f, style = painted),
            )

        assertEquals(
            expected =
                listOf(
                    element = "<clipPath> \"c\" ignores its group child \"one\": only shapes and text can clip",
                ),
            actual = issuesOf(document = document).map { issue -> issue.message },
        )
    }

    /** The other user of the `<clipPath>` keeps its projection, and that brings the warning too. */
    @Test
    fun `an edit of one of two elements that use the clipPath leaves one warning`() {
        val warning =
            listOf(element = "<clipPath> \"c\" ignores its group child \"one\": only shapes and text can clip")
        val document = documentOf(group(id = "one"), userCount = 2)

        assertEquals(expected = warning, actual = issuesOf(document = document).map { it.message })
        for (style in listOf(Style(clipPath = ClipPathValue.Ref(id = "c"), opacity = 0.5f), Style())) {
            assertEquals(
                expected = warning,
                actual =
                    issuesOf(
                        document = document.set(svgId = "user0", attr = Attributes.Style, value = style),
                    ).map {
                        it.message
                    },
            )
        }
    }

    @Test
    fun `ids in the warning are cut to 60 characters`() {
        val issue = issuesOf(group(id = "w".repeat(n = 500)), clipId = "c".repeat(n = 500)).single()

        assertEquals(
            expected = "<clipPath> \"${"c".repeat(
                n = 60,
            )}\" ignores its group child \"${"w".repeat(n = 60)}\": only shapes and text can clip",
            actual = issue.message,
        )
    }

    @Test
    fun `a child without an id is reported without one`() {
        assertEquals(
            expected = listOf(element = "<clipPath> \"c\" ignores its group child: only shapes and text can clip"),
            actual = issuesOf(group(id = null)).map { issue -> issue.message },
        )
    }

    @Test
    fun `children that draw nothing are not reported`() {
        val hidden = Style(visibility = Visibility.Hidden)
        val gone = Style(display = Display.None)

        assertEquals(expected = emptyList(), actual = issuesOf())
        assertEquals(
            expected = emptyList(),
            actual =
                issuesOf(
                    text(id = "none", style = gone),
                    text(id = "hidden", style = hidden),
                    text(id = "empty", content = ""),
                    Build.g(children = persistentListOf(), id = "emptyGroup"),
                    Build.g(children = persistentListOf(text(id = "inside")), style = hidden, id = "hiddenGroup"),
                    Build.title(text = "a title"),
                ),
        )
    }
}

private fun text(
    id: String?,
    content: String = "AB",
    style: Style = Style(),
): SvgNode =
    Build.text(x = 0f, y = 60f, runs = persistentListOf(SvgTextRun.Text(content = content)), style = style, id = id)

private fun group(id: String?): SvgNode =
    Build.g(children = persistentListOf(Build.circle(cx = 1f, cy = 1f, r = 1f)), id = id)

/** The issues of [userCount] rects clipped by one `<clipPath>` with [clipChildren]. */
private fun issuesOf(
    vararg clipChildren: SvgNode,
    clipId: String = "c",
    userCount: Int = 1,
): List<SvgIssue> = issuesOf(document = documentOf(*clipChildren, clipId = clipId, userCount = userCount))

private fun issuesOf(document: SvgDocument): List<SvgIssue> =
    buildList {
        VektorPipeline.renderTree(document = document, onIssue = ::add)
    }

private fun documentOf(
    vararg clipChildren: SvgNode,
    clipId: String = "c",
    userCount: Int = 1,
): SvgDocument =
    svgDocOf(
        Build.defs(
            children =
                persistentListOf(
                    text(id = "t"),
                    Build.g(children = persistentListOf(Build.circle(cx = 1f, cy = 1f, r = 1f)), id = "g"),
                    Build.circle(cx = 1f, cy = 1f, r = 1f, id = "shape"),
                    Build.use(href = "t", id = "indirect"),
                    Build.use(href = "shape", id = "indirectShape"),
                ),
        ),
        Build.clipPath(children = persistentListOf(*clipChildren), id = clipId),
        *Array(
            size = userCount,
        ) { index ->
            Build.rect(
                x = 0f,
                y = 0f,
                width = 60f,
                height = 60f,
                style = Style(clipPath = ClipPathValue.Ref(id = clipId)),
                id = "user$index",
            )
        },
    )
