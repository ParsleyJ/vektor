package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.PatternUnits
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.Visibility
import com.parsleyj.vektor.set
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
                Build.image(href = ImageRef.Unresolved("missing.png"), width = 8f, height = 8f, id = "image"),
            )

        assertTrue(issues.all { issue -> issue.severity == Severity.Warning })
        assertEquals(
            setOf("useOfGroup", "useOfUse", "useOfUseShape", "notAllowed", "image"),
            issues
                .filter {
                    it.message.startsWith(
                        "<clipPath>",
                    )
                }.map { it.message.substringAfter("child \"").substringBefore('"') }
                .toSet(),
        )
    }

    @Test
    fun `every child is reported once however many elements use the clipPath`() {
        val issues = issuesOf(group(id = "one"), group(id = null), group(id = null), userCount = 3)

        assertEquals(
            listOf(
                "<clipPath> \"c\" ignores its group child \"one\": only shapes and text can clip",
                "<clipPath> \"c\" ignores its group child: only shapes and text can clip",
                "<clipPath> \"c\" ignores its group child: only shapes and text can clip",
            ),
            issues.map { issue -> issue.message },
        )
    }

    @Test
    fun `a child is reported once however many elements a pattern with the clipPath paints`() {
        val tile = Build.rect(0f, 0f, 9f, 9f, style = Style(clipPath = ClipPathValue.Ref("c")))
        val side = Length(10f, LengthUnit.USER)
        val painted = Style(fill = Paint.Ref("p", fallback = null), stroke = Paint.Ref("p", fallback = null))
        val document =
            svgDocOf(
                Build.clipPath(persistentListOf(group(id = "one")), id = "c"),
                Build.pattern(
                    id = "p",
                    tile = persistentListOf(tile),
                    width = side,
                    height = side,
                    patternUnits = PatternUnits.USER_SPACE_ON_USE,
                ),
                Build.rect(0f, 0f, 60f, 60f, style = painted),
                Build.rect(0f, 0f, 50f, 50f, style = painted),
            )

        assertEquals(
            listOf("<clipPath> \"c\" ignores its group child \"one\": only shapes and text can clip"),
            issuesOf(document).map { issue -> issue.message },
        )
    }

    /** The other user of the `<clipPath>` keeps its projection, and that brings the warning too. */
    @Test
    fun `an edit of one of two elements that use the clipPath leaves one warning`() {
        val warning = listOf("<clipPath> \"c\" ignores its group child \"one\": only shapes and text can clip")
        val document = documentOf(group(id = "one"), userCount = 2)

        assertEquals(warning, issuesOf(document).map { it.message })
        for (style in listOf(Style(clipPath = ClipPathValue.Ref("c"), opacity = 0.5f), Style())) {
            assertEquals(warning, issuesOf(document.set("user0", Attributes.Style, style)).map { it.message })
        }
    }

    @Test
    fun `ids in the warning are cut to 60 characters`() {
        val issue = issuesOf(group(id = "w".repeat(500)), clipId = "c".repeat(500)).single()

        assertEquals(
            "<clipPath> \"${"c".repeat(60)}\" ignores its group child \"${"w".repeat(60)}\": only shapes and text can clip",
            issue.message,
        )
    }

    @Test
    fun `a child without an id is reported without one`() {
        assertEquals(
            listOf("<clipPath> \"c\" ignores its group child: only shapes and text can clip"),
            issuesOf(group(id = null)).map { issue -> issue.message },
        )
    }

    @Test
    fun `children that draw nothing are not reported`() {
        val hidden = Style(visibility = Visibility.Hidden)
        val gone = Style(display = Display.None)

        assertEquals(emptyList(), issuesOf())
        assertEquals(
            emptyList(),
            issuesOf(
                text(id = "none", style = gone),
                text(id = "hidden", style = hidden),
                text(id = "empty", content = ""),
                Build.g(persistentListOf(), id = "emptyGroup"),
                Build.g(persistentListOf(text(id = "inside")), style = hidden, id = "hiddenGroup"),
                Build.title("a title"),
            ),
        )
    }
}

private fun text(
    id: String?,
    content: String = "AB",
    style: Style = Style(),
): SvgNode = Build.text(x = 0f, y = 60f, runs = persistentListOf(SvgTextRun.Text(content)), style = style, id = id)

private fun group(id: String?): SvgNode = Build.g(persistentListOf(Build.circle(cx = 1f, cy = 1f, r = 1f)), id = id)

/** The issues of [userCount] rects clipped by one `<clipPath>` with [clipChildren]. */
private fun issuesOf(
    vararg clipChildren: SvgNode,
    clipId: String = "c",
    userCount: Int = 1,
): List<SvgIssue> = issuesOf(documentOf(*clipChildren, clipId = clipId, userCount = userCount))

private fun issuesOf(document: SvgDocument): List<SvgIssue> = buildList { VektorPipeline.renderTree(document, onIssue = ::add) }

private fun documentOf(
    vararg clipChildren: SvgNode,
    clipId: String = "c",
    userCount: Int = 1,
): SvgDocument =
    svgDocOf(
        Build.defs(
            persistentListOf(
                text(id = "t"),
                Build.g(persistentListOf(Build.circle(cx = 1f, cy = 1f, r = 1f)), id = "g"),
                Build.circle(cx = 1f, cy = 1f, r = 1f, id = "shape"),
                Build.use(href = "t", id = "indirect"),
                Build.use(href = "shape", id = "indirectShape"),
            ),
        ),
        Build.clipPath(persistentListOf(*clipChildren), id = clipId),
        *Array(userCount) { index -> Build.rect(0f, 0f, 60f, 60f, style = Style(clipPath = ClipPathValue.Ref(clipId)), id = "user$index") },
    )
