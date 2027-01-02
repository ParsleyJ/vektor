package com.parsleyj.vektor.shared.render.outbound.project

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import com.parsleyj.vektor.shared.render.domain.TreeProjector
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Behaviour every [TreeProjector] implementation shares. */
abstract class TreeProjectorContractTest {
    protected abstract fun createProjector(): TreeProjector

    @Test
    fun `projects a document into a viewBox-space tree`() {
        val document =
            Build.document(
                root = Build.svg(viewBox = null, children = persistentListOf(Build.rect(x = 0f, y = 0f, width = 1f, height = 1f))),
            )
        val issues = mutableListOf<SvgIssue>()

        val tree = createProjector().project(document = document, budget = CreationBudget(), onIssue = { issues += it })

        assertEquals(expected = 1, actual = tree.size)
        assertEquals(expected = emptyList(), actual = issues)
    }

    @Test
    fun `forwards projection issues to the callback`() {
        val document =
            Build.document(
                root = Build.svg(viewBox = null, children = persistentListOf(Build.use(href = "#missing"))),
            )
        val issues = mutableListOf<SvgIssue>()

        createProjector().project(document = document, budget = CreationBudget(), onIssue = { issues += it })

        assertTrue(actual = issues.any { "unresolved use" in it.message })
    }
}

class PipelineTreeProjectorContractTest : TreeProjectorContractTest() {
    override fun createProjector(): TreeProjector = PipelineTreeProjector(pipeline = ProjectAssembly.pipeline())
}
