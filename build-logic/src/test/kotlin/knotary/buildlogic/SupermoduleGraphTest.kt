package knotary.buildlogic

import knotary.buildlogic.SupermoduleClassifier.classify
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SupermoduleGraphTest {
    private val starterModules: List<ModuleDescriptor> =
        listOf(
            classify(path = ":core-id"),
            classify(path = ":infra-logging"),
            classify(path = ":infra-logging:in-facade"),
            classify(path = ":infra-logging:domain"),
            classify(path = ":infra-logging:out-console"),
            classify(path = ":shared-notes"),
            classify(path = ":shared-notes:in-facade"),
            classify(path = ":shared-notes:domain"),
            classify(path = ":shared-notes:out-data"),
            classify(path = ":feature-list", hasComposePlugin = true),
            classify(path = ":feature-list:in-presentation", hasComposePlugin = true),
            classify(path = ":feature-list:domain"),
            classify(path = ":feature-list:out-notes"),
            classify(path = ":feature-detail", hasComposePlugin = true),
            classify(path = ":feature-detail:in-presentation", hasComposePlugin = true),
            classify(path = ":feature-detail:domain"),
            classify(path = ":feature-detail:out-notes"),
            classify(path = ":app", hasComposePlugin = true),
        )

    private val starterEdges: List<DependencyEdge> =
        listOf(
            api(from = ":infra-logging", to = ":infra-logging:in-facade"),
            implementation(from = ":infra-logging", to = ":infra-logging:domain"),
            implementation(from = ":infra-logging", to = ":infra-logging:out-console"),
            implementation(from = ":infra-logging:in-facade", to = ":infra-logging:domain"),
            implementation(from = ":infra-logging:out-console", to = ":infra-logging:domain"),
            api(from = ":shared-notes", to = ":shared-notes:in-facade"),
            implementation(from = ":shared-notes", to = ":shared-notes:domain"),
            implementation(from = ":shared-notes", to = ":shared-notes:out-data"),
            implementation(from = ":shared-notes:in-facade", to = ":shared-notes:domain"),
            api(from = ":shared-notes:in-facade", to = ":core-id"),
            implementation(from = ":shared-notes:domain", to = ":core-id"),
            implementation(from = ":shared-notes:out-data", to = ":shared-notes:domain"),
            implementation(from = ":shared-notes:out-data", to = ":infra-logging"),
            api(from = ":feature-list", to = ":feature-list:in-presentation"),
            implementation(from = ":feature-list", to = ":feature-list:domain"),
            implementation(from = ":feature-list", to = ":feature-list:out-notes"),
            implementation(from = ":feature-list:in-presentation", to = ":feature-list:domain"),
            implementation(from = ":feature-list:out-notes", to = ":feature-list:domain"),
            implementation(from = ":feature-list:out-notes", to = ":shared-notes"),
            implementation(from = ":feature-list:domain", to = ":core-id"),
            api(from = ":feature-detail", to = ":feature-detail:in-presentation"),
            implementation(from = ":feature-detail", to = ":feature-detail:domain"),
            implementation(from = ":feature-detail", to = ":feature-detail:out-notes"),
            implementation(from = ":feature-detail:in-presentation", to = ":feature-detail:domain"),
            implementation(from = ":feature-detail:out-notes", to = ":feature-detail:domain"),
            implementation(from = ":feature-detail:out-notes", to = ":shared-notes"),
            implementation(from = ":app", to = ":feature-list"),
            implementation(from = ":app", to = ":feature-detail"),
            implementation(from = ":app", to = ":shared-notes"),
            implementation(from = ":app", to = ":infra-logging"),
        )

    @Test
    fun `valid 4-tier starter passes with zero violations`() {
        val report = validate()
        assertEquals(expected = emptyList(), actual = report.violations + report.orphans)
    }

    @Test
    fun `TS-03 SM-01 rejects feature to feature dependency`() {
        assertCaught(rule = "SM-01", edge = implementation(from = ":feature-list:out-notes", to = ":feature-detail"))
    }

    @Test
    fun `SM-01 rejects upward infra to shared dependency`() {
        assertCaught(rule = "SM-01", edge = implementation(from = ":infra-logging:out-console", to = ":shared-notes"))
    }

    @Test
    fun `SM-04 exempts app modules in every zone from the shared caller rule`() {
        val appDomain = classify(path = ":app:domain")
        val report =
            validate(
                modules = starterModules + appDomain,
                edges = starterEdges + implementation(from = appDomain.path, to = ":shared-notes"),
            )
        assertEquals(expected = emptyList(), actual = report.violations)
    }

    @Test
    fun `SM-01 lets a launcher depend on the app and on nothing else that ships`() {
        val launchers = listOf(classify(path = ":app-android"), classify(path = ":app-desktop"))
        val modules = starterModules + launchers
        val starts = launchers.map { implementation(from = it.path, to = ":app") }
        val inTests = implementation(from = ":app-android", to = ":infra-logging").copy(isShipped = false)
        assertEquals(
            expected = emptyList(),
            actual = validate(modules = modules, edges = starterEdges + starts + inTests).violations,
        )

        val planted =
            listOf(
                implementation(from = ":app", to = ":app-android"),
                implementation(from = ":app-android", to = ":app-desktop"),
                implementation(from = ":app-android", to = ":app-desktop").copy(isShipped = false),
                implementation(from = ":app-android", to = ":feature-list"),
                implementation(from = ":app-android", to = ":core-id"),
            )
        for (edge in planted) {
            val report = validate(modules = modules, edges = starterEdges + starts.drop(n = 1) + edge)
            assertEquals(expected = 1, actual = report.violations.size, message = "$edge: ${report.violations}")
            assertCaught(rule = "SM-01", report = report)
        }
    }

    @Test
    fun `SM-01 a sample launcher ships only its app module`() {
        val declarations = ModuleDeclarations.parse(text = ":sample tier=app sample")
        val modules =
            starterModules +
                listOf(":sample", ":sample:shared", ":sample:desktop").map {
                    classify(path = it, declarations = declarations)
                }
        val edges =
            starterEdges +
                listOf(
                    implementation(from = ":sample:desktop", to = ":sample:shared"),
                    implementation(from = ":sample:desktop", to = ":core-id"),
                )
        val report = validate(modules = modules, edges = edges)
        assertTrue(
            actual =
                "SM-01: Launcher ':sample:desktop' may ship ONLY ':sample:shared', found ':core-id'." in
                    report.violations,
            message = report.violations.toString(),
        )
    }

    @Test
    fun `SM-01 sample launchers never depend on each other, even in tests`() {
        val declarations = ModuleDeclarations.parse(text = ":sample tier=app sample")
        val modules =
            starterModules +
                listOf(":sample:shared", ":sample:desktop", ":sample:web").map {
                    classify(path = it, declarations = declarations)
                }
        val edges =
            starterEdges +
                listOf(
                    implementation(from = ":sample:desktop", to = ":sample:shared"),
                    implementation(from = ":sample:web", to = ":sample:shared"),
                    implementation(from = ":sample:desktop", to = ":sample:web").copy(isTest = true, isShipped = false),
                )
        val violations = validate(modules = modules, edges = edges).violations
        assertTrue(actual = violations.any { it.startsWith(prefix = "SM-01: Launcher ':sample:desktop'") })
    }

    @Test
    fun `SM-01 sample app assembles normally and launcher test dependencies do not ship`() {
        val declarations = ModuleDeclarations.parse(text = ":sample tier=app sample")
        val modules =
            starterModules +
                listOf(":sample", ":sample:shared", ":sample:desktop").map {
                    classify(path = it, declarations = declarations)
                }
        val edges =
            starterEdges +
                listOf(
                    implementation(from = ":sample:desktop", to = ":sample:shared"),
                    implementation(from = ":sample:desktop", to = ":core-id").copy(isTest = true, isShipped = false),
                    implementation(from = ":sample:shared", to = ":feature-list"),
                    implementation(from = ":sample:shared", to = ":infra-logging"),
                )
        assertEquals(expected = emptyList(), actual = validate(modules = modules, edges = edges).violations)
    }

    @Test
    fun `SM-01 an app not marked sample may ship modules of its own`() {
        val declarations = ModuleDeclarations.parse(text = ":admin tier=app")
        val modules =
            starterModules +
                listOf(":admin", ":admin:theme", ":admin:desktop").map {
                    classify(path = it, declarations = declarations)
                }
        val edges =
            starterEdges +
                listOf(
                    implementation(from = ":admin", to = ":admin:theme"),
                    implementation(from = ":admin:desktop", to = ":admin:theme"),
                    implementation(from = ":admin:desktop", to = ":core-id"),
                )
        assertEquals(expected = emptyList(), actual = validate(modules = modules, edges = edges).violations)
    }

    @Test
    fun `SM-01 the real app may ship a module of its own beside its features`() {
        val modules = starterModules + classify(path = ":app:theme", hasComposePlugin = true)
        val edges = starterEdges + implementation(from = ":app", to = ":app:theme")
        assertEquals(expected = emptyList(), actual = validate(modules = modules, edges = edges).violations)
    }

    @Test
    fun `SM-01 a sample launcher cannot use another app in a non-shipping configuration`() {
        val declarations = ModuleDeclarations.parse(text = ":sample tier=app sample")
        val modules =
            starterModules +
                listOf(":sample:shared", ":sample:desktop").map {
                    classify(path = it, declarations = declarations)
                }
        val edges =
            starterEdges +
                listOf(
                    implementation(from = ":sample:desktop", to = ":sample:shared"),
                    implementation(from = ":sample:desktop", to = ":app").copy(isShipped = false),
                )
        assertTrue(
            actual =
                validate(modules = modules, edges = edges).violations.any {
                    it.startsWith(prefix = "SM-01: Forbidden tier dependency ':sample:desktop'")
                },
        )
    }

    @Test
    fun `SM-01 the sample root can launch its shared app`() {
        val declarations = ModuleDeclarations.parse(text = ":sample tier=app sample")
        val modules =
            starterModules +
                listOf(":sample", ":sample:shared").map {
                    classify(path = it, declarations = declarations)
                }
        val edges = starterEdges + implementation(from = ":sample", to = ":sample:shared")
        assertEquals(expected = emptyList(), actual = validate(modules = modules, edges = edges).violations)
    }

    @Test
    fun `SM-01 rejects supermodule cycles`() {
        val modules =
            starterModules +
                listOf(
                    classify(path = ":shared-tags"),
                    classify(path = ":shared-tags:in-facade"),
                    classify(path = ":shared-tags:domain"),
                    classify(path = ":shared-tags:out-notes"),
                )
        val edges =
            starterEdges +
                listOf(
                    api(from = ":shared-tags", to = ":shared-tags:in-facade"),
                    implementation(from = ":shared-tags:out-notes", to = ":shared-notes"),
                    implementation(from = ":shared-notes:out-data", to = ":shared-tags"),
                    implementation(from = ":feature-list:out-notes", to = ":shared-tags"),
                    implementation(from = ":feature-detail:out-notes", to = ":shared-tags"),
                )
        val report = validate(modules = modules, edges = edges)
        val cycles = report.violations.filter { "cycle" in it.lowercase() }
        assertTrue(actual = cycles.isNotEmpty(), message = "Expected cycle violation, got: ${report.violations}")
    }

    @Test
    fun `SM-01 a module may use a verification module in its tests only`() {
        val modules = starterModules + classify(path = ":formal-verification")
        val inMain = implementation(from = ":feature-detail:domain", to = ":formal-verification")
        val inTests = inMain.copy(configuration = "desktopTestImplementation", isTest = true)

        assertEquals(
            expected = emptyList(),
            actual = validate(modules = modules, edges = starterEdges + inTests).violations,
        )
        assertEquals(
            expected =
                listOf(
                    element =
                        "SM-01: ':feature-detail:domain' depends on the verification module ':formal-verification' " +
                            "outside its *Test configurations.",
                ),
            actual = validate(modules = modules, edges = starterEdges + inMain).violations,
        )
    }

    @Test
    fun `TS-03 SM-02 rejects external access to private submodule even from app`() {
        assertCaught(rule = "SM-02", edge = implementation(from = ":app", to = ":shared-notes:domain"))
    }

    @Test
    fun `TS-03 SM-03 rejects supermodule root exposing domain via api`() {
        assertCaught(rule = "SM-03", edge = api(from = ":shared-notes", to = ":shared-notes:domain"))
    }

    @Test
    fun `TS-03 SM-04 rejects domain depending on infra`() {
        assertCaught(rule = "SM-04", edge = implementation(from = ":shared-notes:domain", to = ":infra-logging"))
    }

    @Test
    fun `SM-04 rejects inbound adapter calling external shared directly`() {
        assertCaught(
            rule = "SM-04",
            edge = implementation(from = ":feature-list:in-presentation", to = ":shared-notes"),
        )
    }

    @Test
    fun `TS-03 SM-05 rejects inbound depending on sibling outbound`() {
        assertCaught(
            rule = "SM-05",
            edge = implementation(from = ":feature-list:in-presentation", to = ":feature-list:out-notes"),
        )
    }

    @Test
    fun `SM-06 hard-fails on zero-consumer orphans and reports single-consumer fan-in for the trigger`() {
        val orphanEdges = starterEdges.filterNot { it.toPath == ":shared-notes" }
        val orphanReport = validate(edges = orphanEdges)
        assertTrue(
            actual = orphanReport.orphans.any { it.startsWith(prefix = "SM-06:") && "Orphan" in it },
            message = "Expected SM-06 orphan violation, got: ${orphanReport.orphans}",
        )
        assertEquals(expected = emptyList(), actual = orphanReport.violations, message = "only the repo lane fails")

        val singleFeatureEdges =
            starterEdges.filterNot { it.fromPath == ":feature-detail:out-notes" && it.toPath == ":shared-notes" }
        val singleReport = validate(edges = singleFeatureEdges)
        assertEquals(
            expected = emptyList(),
            actual = singleReport.violations + singleReport.orphans,
            message = "one consumer is a trigger verdict, not a failure",
        )
        val demotion = singleReport.fanIns.single { it.supermodule == ":shared-notes" }
        assertEquals(expected = SupermoduleTier.SHARED, actual = demotion.tier)
        assertEquals(expected = listOf(element = ":feature-list"), actual = demotion.consumers)
        assertTrue(
            actual = singleReport.fanIns.none { it.supermodule == ":infra-logging" },
            message = "infra-* is not demotable, so the report lists no fan-in for it",
        )
    }

    @Test
    fun `TS-03 SM-07 the report lists direct consumers beside reachable features for a layered shared pair`() {
        val modules =
            starterModules + listOf(classify(path = ":shared-storage"), classify(path = ":shared-document"))
        val edges =
            starterEdges +
                implementation(from = ":shared-document", to = ":shared-storage") +
                implementation(from = ":feature-list:out-notes", to = ":shared-document") +
                implementation(from = ":feature-detail:out-notes", to = ":shared-document")
        val report = validate(modules = modules, edges = edges)
        val storage = report.fanIns.single { fanIn -> fanIn.supermodule == ":shared-storage" }
        assertEquals(expected = listOf(":feature-detail", ":feature-list"), actual = storage.consumers)
        assertEquals(expected = listOf(element = ":shared-document"), actual = storage.direct)
        val document = report.fanIns.single { fanIn -> fanIn.supermodule == ":shared-document" }
        assertEquals(expected = listOf(":feature-detail", ":feature-list"), actual = document.consumers)
        assertEquals(expected = listOf(":feature-detail", ":feature-list"), actual = document.direct)
    }

    @Test
    fun `TS-03 LP-01 rejects Compose inside domain`() {
        val badModules =
            starterModules.map { it.copy(hasComposePlugin = it.hasComposePlugin || it.path == ":shared-notes:domain") }
        assertCaught(rule = "LP-01", report = validate(modules = badModules))
    }

    @Test
    fun `LP-01 lets outbound adapters use only the libraries of Compose that draw without a window`() {
        val groups = listOf("org.jetbrains.compose", "androidx.compose")
        val drawing = listOf("ui-graphics", "ui-geometry", "ui-text", "ui-unit", "ui-skiko").map { "ui:$it" }
        val rest = listOf("ui:ui", "runtime:runtime", "foundation:foundation", "material3:material3")
        val pure = listOf(":shared-notes:domain", ":shared-notes:in-facade", ":core-id")
        for (group in groups) {
            val allowed = drawing.map { library(module = ":shared-notes:out-data", coordinates = "$group.$it") }
            assertEquals(expected = emptyList(), actual = validate(externalDeps = allowed).violations)

            val planted =
                rest.map { library(module = ":shared-notes:out-data", coordinates = "$group.$it") } +
                    pure.flatMap { module -> drawing.map { library(module = module, coordinates = "$group.$it") } }
            val caught =
                validate(externalDeps = planted).violations.filter { it.startsWith(prefix = "LP-01: Compose dep") }
            assertEquals(
                expected = planted.map { "'${it.group}:${it.name}' is forbidden in '${it.modulePath}'." },
                actual = caught.map { it.substringAfter(delimiter = "dependency ") },
            )
        }
        val withPlugin = starterModules.map { it.copy(hasComposePlugin = it.path == ":shared-notes:out-data") }
        assertCaught(rule = "LP-01", report = validate(modules = withPlugin))
    }

    @Test
    fun `LP-01 lets an outbound adapter depend on a UI kit whose Compose dependencies are all windowless`() {
        val declarations =
            ModuleDeclarations.parse(
                text = ":infra-draw tier=infra ui-kit\n:infra-leaf tier=infra ui-kit",
            )
        val modules =
            starterModules +
                listOf(
                    classify(path = ":infra-draw", declarations = declarations),
                    classify(path = ":infra-leaf", declarations = declarations),
                )
        val edges = starterEdges + implementation(from = ":feature-list:out-notes", to = ":infra-draw")
        val windowlessNames = listOf("ui-graphics", "ui-geometry", "ui-text", "ui-unit", "ui-skiko")
        val direct =
            listOf("org.jetbrains.compose", "androidx.compose").flatMap { group ->
                windowlessNames.map { library(module = ":infra-draw", coordinates = "$group.ui:$it") }
            }
        assertEquals(
            expected = emptyList(),
            actual = validate(modules = modules, edges = edges, externalDeps = direct).violations,
        )

        val banned = "LP-01: Outbound adapter ':feature-list:out-notes' cannot depend on UI kit ':infra-draw'."
        val badDirect =
            direct + library(module = ":infra-draw", coordinates = "androidx.compose.foundation:foundation")
        assertEquals(
            expected = listOf(element = banned),
            actual = validate(modules = modules, edges = edges, externalDeps = badDirect).violations,
        )

        val leaf =
            listOf(
                library(module = ":infra-draw", coordinates = "androidx.compose.ui:ui-graphics"),
                library(module = ":infra-leaf", coordinates = "androidx.compose.foundation:foundation"),
            )
        assertEquals(
            expected = listOf(element = banned),
            actual =
                validate(
                    modules = modules,
                    edges = edges + implementation(from = ":infra-draw", to = ":infra-leaf"),
                    externalDeps = leaf,
                ).violations,
        )

        val withPlugin =
            modules.map { it.copy(hasComposePlugin = it.hasComposePlugin || it.path == ":infra-draw") }
        assertEquals(
            expected = listOf(element = banned),
            actual = validate(modules = withPlugin, edges = edges, externalDeps = direct).violations,
        )
    }

    @Test
    fun `TS-03 LP-04 rejects outbound submodule inside core`() {
        val badModules = starterModules + classify(path = ":core-id:out-disk")
        assertCaught(rule = "LP-04", report = validate(modules = badModules))
    }

    private fun validate(
        modules: List<ModuleDescriptor> = starterModules,
        edges: List<DependencyEdge> = starterEdges,
        externalDeps: List<ExternalDepDeclaration> = emptyList(),
    ): GraphReport = SupermoduleGraphValidator.validate(modules = modules, edges = edges, externalDeps = externalDeps)

    private fun library(
        module: String,
        coordinates: String,
    ): ExternalDepDeclaration =
        ExternalDepDeclaration(
            modulePath = module,
            group = coordinates.substringBefore(delimiter = ':'),
            name = coordinates.substringAfter(delimiter = ':'),
            isTest = false,
        )

    private fun assertCaught(
        rule: String,
        edge: DependencyEdge,
    ) {
        assertCaught(rule = rule, report = validate(edges = starterEdges + edge))
    }

    private fun assertCaught(
        rule: String,
        report: GraphReport,
    ) {
        val caught = report.violations.any { it.startsWith(prefix = "$rule:") }
        assertTrue(actual = caught, message = "Expected $rule, got: ${report.violations}")
    }
}
