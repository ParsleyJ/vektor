package knotary.buildlogic

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The pack `library` on the modules of a real library, Scriba 0.2.0, whose names say nothing about tiers. */
class LibraryGraphTest {
    private val declared =
        ModuleDeclarations.parse(
            text =
                """
                :scriba-mermaid-core     tier=core          package=scriba.mermaid.core     published
                :scriba-math             tier=infra         package=scriba.math             published  ui-kit
                :scriba-effects          tier=infra         package=scriba.effects          published  ui-kit
                :scriba-markdown         tier=infra         package=scriba.markdown         published  ui-kit
                :scriba-mermaid-compose  tier=infra         package=scriba.mermaid.compose  published  ui-kit
                :scriba-chat             tier=infra         package=scriba.chat             published  ui-kit
                :sample                  tier=app           package=scriba.sample.android  sample
                :sample:shared                              package=scriba.sample
                :testing                 tier=testing       package=scriba.testing
                :konsist                 tier=verification  package=scriba.konsist
                """.trimIndent(),
        )
    private val withoutCompose = setOf(":scriba-mermaid-core", ":konsist", ":testing")
    private val modules =
        declared.lines.map {
            SupermoduleClassifier.classify(
                path = it.path,
                hasComposePlugin = it.path !in withoutCompose,
                declarations = declared,
            )
        }
    private val edges =
        listOf(
            api(from = ":scriba-mermaid-compose", to = ":scriba-mermaid-core"),
            api(from = ":scriba-mermaid-compose", to = ":scriba-effects"),
            api(from = ":scriba-chat", to = ":scriba-mermaid-core"),
            api(from = ":scriba-chat", to = ":scriba-mermaid-compose"),
            api(from = ":scriba-chat", to = ":scriba-math"),
            api(from = ":scriba-chat", to = ":scriba-effects"),
            api(from = ":scriba-chat", to = ":scriba-markdown"),
            implementation(from = ":sample", to = ":sample:shared"),
            implementation(from = ":sample:shared", to = ":scriba-chat"),
        )
    private val compose =
        listOf(":scriba-math", ":scriba-effects", ":scriba-markdown", ":scriba-mermaid-compose", ":sample:shared")
            .map {
                ExternalDepDeclaration(
                    modulePath = it,
                    group = "org.jetbrains.compose.foundation",
                    name = "foundation",
                    isTest = false,
                )
            }

    @Test
    fun `the library as it is passes`() {
        val report = validate(edges = edges)
        assertEquals(expected = emptyList(), actual = report.violations + report.orphans)
        assertEquals(
            expected = emptyList(),
            actual = report.fanIns,
            message = "every shared-* and core-* here is published, whose users the graph can't see",
        )
    }

    @Test
    fun `without the pack its names mean nothing`() {
        val byName = declared.lines.map { SupermoduleClassifier.classify(path = it.path) }
        val report = SupermoduleGraphValidator.validate(modules = byName, edges = edges, externalDeps = compose)
        assertEquals(
            expected = declared.lines.size,
            actual =
                report.violations.count { it.startsWith(prefix = "SM-01: Unclassified") },
        )
    }

    @Test
    fun `TS-03 LB-01 SM-01 rejects a line for a module that is not there`() {
        val lines =
            listOf(ModuleDeclaration(path = ":", packageName = "scriba"), ModuleDeclaration(path = ":scriba-maths"))
        val report = validate(edges = edges, declarations = ModuleDeclarations(lines = declared.lines + lines))
        assertCaught(rule = "SM-01", module = ":scriba-maths", report = report)
        assertEquals(expected = 1, actual = report.violations.size, message = "the root project's line is fine")
    }

    @Test
    fun `KM-03 rejects api on a module that is not published`() {
        val report =
            validate(
                edges = edges,
                modules = modules.map { it.copy(isPublished = it.isPublished && it.path != ":scriba-math") },
            )
        assertCaught(rule = "KM-03", module = ":scriba-math", report = report)
    }

    @Test
    fun `KM-03 rejects api of a published core module on an unpublished one`() {
        val core = ModuleDeclaration(path = ":core-ink", isPublished = true)
        val declarations = ModuleDeclarations(lines = declared.lines + core)
        val more =
            listOf(
                core.path,
                ":core-dot",
            ).map { SupermoduleClassifier.classify(path = it, declarations = declarations) }
        val used = implementation(from = ":scriba-math", to = ":core-dot")
        val hidden =
            validate(
                edges = edges + used + implementation(from = core.path, to = ":core-dot"),
                modules = modules + more,
                declarations = declarations,
            )
        assertEquals(expected = emptyList(), actual = hidden.violations + hidden.orphans)
        assertCaught(
            rule = "KM-03",
            module = core.path,
            report =
                validate(
                    edges = edges + used + api(from = core.path, to = ":core-dot"),
                    modules = modules + more,
                    declarations = declarations,
                ),
        )
    }

    @Test
    fun `TS-03 LB-03 rejects an unpublished orphan or demotion candidate and passes a published one`() {
        val unused = edges.filter { it.toPath != ":scriba-markdown" }
        assertEquals(expected = emptyList(), actual = validate(edges = unused).let { it.violations + it.orphans })
        val unpublished = modules.map { it.copy(isPublished = it.isPublished && it.path != ":scriba-markdown") }
        val report = validate(edges = unused, modules = unpublished)
        assertCaught(rule = "SM-06", module = ":scriba-markdown", report = report)

        // the SM-06 trigger reads fan-in: an unpublished module with one consumer is in it, a published one is not
        val single = edges.filterNot { it.fromPath == ":scriba-chat" && it.toPath == ":scriba-mermaid-core" }
        val unpublishedCore = modules.map { it.copy(isPublished = it.isPublished && it.path != ":scriba-mermaid-core") }
        val core =
            validate(edges = single, modules = unpublishedCore).fanIns.single {
                it.supermodule ==
                    ":scriba-mermaid-core"
            }
        assertEquals(expected = 1, actual = core.consumers.size, message = "$core")
        assertEquals(
            expected = emptyList(),
            actual = validate(edges = single).fanIns.filter { it.supermodule == ":scriba-mermaid-core" },
            message = "a published module never reaches the SM-06 trigger",
        )
    }

    @Test
    fun `declared tiers obey the DAG like named ones`() {
        assertCaught(
            rule = "SM-01",
            module = ":scriba-mermaid-core",
            report = validate(edges = edges + implementation(from = ":scriba-mermaid-core", to = ":scriba-math")),
        )
        assertCaught(
            rule = "SM-01",
            module = ":scriba-chat",
            report = validate(edges = edges + implementation(from = ":scriba-chat", to = ":sample")),
        )
        val coreWithCompose =
            compose +
                ExternalDepDeclaration(
                    modulePath = ":scriba-mermaid-core",
                    group = "org.jetbrains.compose.ui",
                    name = "ui",
                    isTest = false,
                )
        assertCaught(
            rule = "LP-01",
            module = ":scriba-mermaid-core",
            report = validate(edges = edges, compose = coreWithCompose),
        )
    }

    @Test
    fun `TS-03 LB-05 keeps shared test helpers out of production code`() {
        val inTests =
            DependencyEdge(
                fromPath = ":scriba-math",
                toPath = ":testing",
                configuration = "commonTestImplementation",
                isApi = false,
                isTest = true,
            )
        assertEquals(
            expected = emptyList(),
            actual =
                validate(
                    edges = edges + inTests + api(from = ":testing", to = ":scriba-mermaid-core"),
                ).violations,
        )
        assertCaught(
            rule = "SM-02",
            module = ":testing",
            report = validate(edges = edges + implementation(from = ":scriba-math", to = ":testing")),
        )
    }

    private fun validate(
        edges: List<DependencyEdge>,
        modules: List<ModuleDescriptor> = this.modules,
        compose: List<ExternalDepDeclaration> = this.compose,
        declarations: ModuleDeclarations = declared,
    ): GraphReport =
        SupermoduleGraphValidator.validate(
            modules = modules,
            edges = edges,
            externalDeps = compose,
            declarations = declarations,
        )

    private fun assertCaught(
        rule: String,
        module: String,
        report: GraphReport,
    ) {
        assertTrue(
            actual =
                (report.violations + report.orphans).any { it.startsWith(prefix = "$rule:") && module in it },
            message = "Expected $rule on $module, got: ${report.violations + report.orphans}",
        )
    }
}
