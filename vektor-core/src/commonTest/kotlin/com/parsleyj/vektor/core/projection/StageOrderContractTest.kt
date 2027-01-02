package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.core.projection.internal.domain.RootFitToCanvas
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.scene.projection.Container
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Pipeline stage-order contract: a raw un-expanded `<use>` reaching
 * stage 3 (projection) is a LOUD, collected Warning — not a silent empty
 * output. [VektorPipeline.renderTree] can never trip this (it always runs [com.parsleyj.vektor.core.projection.internal.domain.ExpandUses]
 * first); invoking the stage directly is the trap the issue makes audible.
 */
class StageOrderContractTest {
    private val pg = BasicShapesProjectGeometry()

    @Test
    fun `un-expanded use reaching projection reports a Warning and renders nothing`() {
        val issues = mutableListOf<SvgIssue>()
        val out = pg(doc = docWithUse(), viewport = null, onIssue = IssueSink { issues += it })

        val root = assertIs<Container>(value = out.single())
        assertTrue(
            actual = root.children.isEmpty(),
            message = "the raw <use> must project to nothing; got ${root.children}",
        )

        val warning = issues.single { "un-expanded <use>" in it.message }
        assertEquals(expected = Severity.Warning, actual = warning.severity)
        assertTrue(
            actual = "ExpandUses" in warning.message,
            message = "the message must name the missing stage so the fix is self-evident; got: ${warning.message}",
        )
    }

    @Test
    fun `renderTree runs the canonical order and never reports the stage-order warning`() {
        val issues = mutableListOf<SvgIssue>()
        val out = VektorPipeline.renderTree(document = docWithUse(), onIssue = { issues += it })

        val root = assertIs<Container>(value = out.single())
        assertEquals(expected = 1, actual = root.children.size, message = "the expanded <use> clone must render")
        assertTrue(
            actual = issues.none { "un-expanded <use>" in it.message },
            message = "the canonical pipeline must never trip the stage-order warning; got $issues",
        )
    }

    @Test
    fun `renderTree and a directly built pipeline agree on the use document`() {
        val defaultIssues = mutableListOf<SvgIssue>()
        val directIssues = mutableListOf<SvgIssue>()
        val doc = docWithUse()
        val viaDefault = VektorPipeline.renderTree(document = doc, onIssue = { defaultIssues += it })
        val viaConstructor = directPipeline().renderTree(document = doc, onIssue = { directIssues += it })

        assertEquals(
            expected = viaDefault,
            actual = viaConstructor,
            message = "the Koin-wired Default and the constructor must give equal trees",
        )
        assertEquals(
            expected = defaultIssues,
            actual = directIssues,
            message = "the Koin-wired Default and the constructor must report the same issues",
        )
    }

    @Test
    fun `renderTree and a directly built pipeline agree on every edit case`() {
        // One direct pipeline for the whole sequence, so its cache sees the
        // same before-then-after history as Default's shared cache.
        val direct = directPipeline()
        for (edit in allProjectionEdits()) {
            for (doc in listOf(edit.before, edit.after)) {
                assertEquals(
                    expected = VektorPipeline.renderTree(document = doc, viewport = edit.viewport),
                    actual = direct.renderTree(document = doc, viewport = edit.viewport),
                    message = "the Koin-wired Default and the constructor must give equal trees",
                )
            }
        }
    }

    /** The stages `Default` wires through Koin, built by constructor. */
    private fun directPipeline(): VektorPipeline =
        VektorPipeline(
            expandUses = InliningExpandUses(),
            cascadeStyle = InheritingCascadeStyle(),
            projectGeometry = BasicShapesProjectGeometry(),
            fitToCanvas = RootFitToCanvas(),
        )

    private fun docWithUse(): SvgDocument =
        Build.document {
            svg(viewBox = null) {
                defs { circle(cx = 1f, cy = 2f, r = 3f, id = "dot") }
                use(href = "#dot")
            }
        }
}
