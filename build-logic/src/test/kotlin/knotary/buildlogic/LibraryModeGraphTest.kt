package knotary.buildlogic

import org.junit.jupiter.api.BeforeEach
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibraryModeGraphTest {
    @BeforeEach
    fun requiresLibraryPack() {
        assumeLibraryPack()
    }

    @Test
    fun `lib composition root may use compose`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library")
        val module =
            SupermoduleClassifier.classify(
                path = ":lib-draw",
                hasComposePlugin = true,
                declarations = declarations,
            )
        val report =
            SupermoduleGraphValidator.validate(
                modules = listOf(element = module),
                edges = emptyList(),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertEquals(expected = emptyList(), actual = report.violations)
    }

    @Test
    fun `sample may use testing tier only in test configurations`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library\n:testing tier=testing")
        val modules =
            listOf(":samples:demo", ":testing").map {
                SupermoduleClassifier.classify(path = it, declarations = declarations)
            }
        val testEdge =
            DependencyEdge(
                fromPath = ":samples:demo",
                toPath = ":testing",
                configuration = "testImplementation",
                isApi = false,
                isTest = true,
            )
        val testReport =
            SupermoduleGraphValidator.validate(
                modules = modules,
                edges = listOf(element = testEdge),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        val mainReport =
            SupermoduleGraphValidator.validate(
                modules = modules,
                edges = listOf(element = testEdge.copy(configuration = "implementation", isTest = false)),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertEquals(expected = emptyList(), actual = testReport.violations)
        assertTrue(actual = mainReport.violations.any { it.startsWith(prefix = "SM-01:") })
    }

    @Test
    fun `library mode rejects app names even with an overridden tier`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library\n:app tier=core")
        val module = SupermoduleClassifier.classify(path = ":app", declarations = declarations)
        val report =
            SupermoduleGraphValidator.validate(
                modules = listOf(element = module),
                edges = emptyList(),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertTrue(actual = report.violations.any { it.startsWith(prefix = "SM-01:") })
    }

    @Test
    fun `library names cannot override their tiers`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library\n:lib-draw tier=core")
        val module = SupermoduleClassifier.classify(path = ":lib-draw", declarations = declarations)
        val report =
            SupermoduleGraphValidator.validate(
                modules = listOf(element = module),
                edges = emptyList(),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertTrue(actual = report.violations.any { it.startsWith(prefix = "SM-01:") })
    }

    @Test
    fun `library sample names cannot override their tiers`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library\n:samples:demo tier=core")
        val module = SupermoduleClassifier.classify(path = ":samples:demo", declarations = declarations)
        val report =
            SupermoduleGraphValidator.validate(
                modules = listOf(element = module),
                edges = emptyList(),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertTrue(
            actual =
                report.violations.any {
                    it.startsWith(prefix = "SM-01:") && "must have the SAMPLE tier" in it
                },
            message = report.violations.toString(),
        )
    }

    @Test
    fun `library tiers cannot be declared in app mode`() {
        for (tier in listOf("lib", "sample")) {
            val declarations = ModuleDeclarations.parse(text = ":custom tier=$tier")
            val module = SupermoduleClassifier.classify(path = ":custom", declarations = declarations)
            val report =
                SupermoduleGraphValidator.validate(
                    modules = listOf(element = module),
                    edges = emptyList(),
                    externalDeps = emptyList(),
                    declarations = declarations,
                )
            assertTrue(
                actual =
                    report.violations.any {
                        it.startsWith(prefix = "SM-01:") && "forbidden in app mode" in it
                    },
                message = report.violations.toString(),
            )
        }
    }

    @Test
    fun `lib tests cannot depend on verification modules`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library")
        val modules =
            listOf(":lib-draw", ":architecture-tests").map {
                SupermoduleClassifier.classify(path = it, declarations = declarations)
            }
        val edge =
            DependencyEdge(
                fromPath = ":lib-draw",
                toPath = ":architecture-tests",
                configuration = "testImplementation",
                isApi = false,
                isTest = true,
            )
        val report =
            SupermoduleGraphValidator.validate(
                modules = modules,
                edges = listOf(element = edge),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertTrue(actual = report.violations.any { it.startsWith(prefix = "SM-01:") })
    }

    @Test
    fun `sample tests cannot depend on verification modules`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library")
        val modules =
            listOf(":samples:demo", ":architecture-tests").map {
                SupermoduleClassifier.classify(path = it, declarations = declarations)
            }
        val edge =
            DependencyEdge(
                fromPath = ":samples:demo",
                toPath = ":architecture-tests",
                configuration = "testImplementation",
                isApi = false,
                isTest = true,
            )
        val report =
            SupermoduleGraphValidator.validate(
                modules = modules,
                edges = listOf(element = edge),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertTrue(actual = report.violations.any { it.startsWith(prefix = "SM-01:") })
    }

    @Test
    fun `lib consumes core and is never an orphan`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library")
        val modules =
            listOf(":lib-draw", ":lib-unused", ":core-geometry").map {
                SupermoduleClassifier.classify(path = it, declarations = declarations)
            }
        val edge =
            DependencyEdge(
                fromPath = ":lib-draw",
                toPath = ":core-geometry",
                configuration = "api",
                isApi = true,
                isTest = false,
            )
        val report =
            SupermoduleGraphValidator.validate(
                modules = modules,
                edges = listOf(element = edge),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertEquals(expected = emptyList(), actual = report.violations + report.orphans)
        assertEquals(expected = listOf(element = ":lib-draw"), actual = report.fanIns.single().consumers)
    }

    @Test
    fun `sample may expose a lib with api`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library")
        val modules =
            listOf(":samples:demo", ":lib-draw").map {
                SupermoduleClassifier.classify(path = it, declarations = declarations)
            }
        val edge =
            DependencyEdge(
                fromPath = ":samples:demo",
                toPath = ":lib-draw",
                configuration = "api",
                isApi = true,
                isTest = false,
            )
        val report =
            SupermoduleGraphValidator.validate(
                modules = modules,
                edges = listOf(element = edge),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertEquals(expected = emptyList(), actual = report.violations)
    }

    @Test
    fun `lib cannot depend on shared infra or another lib`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library")
        val paths = listOf(":lib-draw", ":lib-other", ":shared-geometry", ":infra-render")
        val modules = paths.map { SupermoduleClassifier.classify(path = it, declarations = declarations) }
        val edges =
            paths.drop(n = 1).map {
                DependencyEdge(
                    fromPath = ":lib-draw",
                    toPath = it,
                    configuration = "implementation",
                    isApi = false,
                    isTest = false,
                )
            }
        val report =
            SupermoduleGraphValidator.validate(
                modules = modules,
                edges = edges,
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertEquals(expected = 3, actual = report.violations.count { it.startsWith(prefix = "SM-01:") })
    }

    @Test
    fun `test helpers cannot depend on samples`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library\n:testing tier=testing")
        val modules =
            listOf(":testing", ":samples:demo").map {
                SupermoduleClassifier.classify(path = it, declarations = declarations)
            }
        val edge =
            DependencyEdge(
                fromPath = ":testing",
                toPath = ":samples:demo",
                configuration = "implementation",
                isApi = false,
                isTest = false,
            )
        val report =
            SupermoduleGraphValidator.validate(
                modules = modules,
                edges = listOf(element = edge),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertTrue(actual = report.violations.any { it.startsWith(prefix = "SM-01:") })
    }

    @Test
    fun `lib and feature cannot depend on samples`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library")
        val modules =
            listOf(":lib-draw", ":feature-draw", ":samples:demo").map {
                SupermoduleClassifier.classify(path = it, declarations = declarations)
            }
        for (caller in listOf(":lib-draw", ":feature-draw")) {
            val edge =
                DependencyEdge(
                    fromPath = caller,
                    toPath = ":samples:demo",
                    configuration = "implementation",
                    isApi = false,
                    isTest = false,
                )
            val report =
                SupermoduleGraphValidator.validate(
                    modules = modules,
                    edges = listOf(element = edge),
                    externalDeps = emptyList(),
                    declarations = declarations,
                )
            assertTrue(
                actual =
                    report.violations.any {
                        it.startsWith(prefix = "SM-01:") && "cannot depend on sample" in it
                    },
                message = report.violations.toString(),
            )
        }
    }

    @Test
    fun `sample internal modules may use compose`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library")
        val module =
            SupermoduleClassifier.classify(
                path = ":samples:demo:domain",
                hasComposePlugin = true,
                declarations = declarations,
            )
        val report =
            SupermoduleGraphValidator.validate(
                modules = listOf(element = module),
                edges = emptyList(),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertEquals(expected = emptyList(), actual = report.violations)
    }

    @Test
    fun `library mode rejects app modules`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library")
        val modules =
            listOf(":app", ":app-android").map {
                SupermoduleClassifier.classify(path = it, declarations = declarations)
            }
        val report =
            SupermoduleGraphValidator.validate(
                modules = modules,
                edges = emptyList(),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertEquals(expected = 2, actual = report.violations.count { it.startsWith(prefix = "SM-01:") })
    }

    @Test
    fun `a lib cannot contain submodules`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library")
        val modules =
            listOf(":lib-draw", ":lib-draw:domain").map {
                SupermoduleClassifier.classify(path = it, declarations = declarations)
            }
        val report =
            SupermoduleGraphValidator.validate(
                modules = modules,
                edges = emptyList(),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertTrue(actual = report.violations.any { it.startsWith(prefix = "SM-01:") && ":lib-draw:domain" in it })
    }

    @Test
    fun `sample modules may depend on lib roots`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library")
        val modules =
            listOf(":samples:demo:ui", ":lib-draw").map {
                SupermoduleClassifier.classify(path = it, declarations = declarations)
            }
        val edge =
            DependencyEdge(
                fromPath = ":samples:demo:ui",
                toPath = ":lib-draw",
                configuration = "implementation",
                isApi = false,
                isTest = false,
            )
        val report =
            SupermoduleGraphValidator.validate(
                modules = modules,
                edges = listOf(element = edge),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertEquals(expected = emptyList(), actual = report.violations)
    }

    @Test
    fun `sample internals are free but samples cannot depend on each other`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library")
        val paths = listOf(":samples:one", ":samples:one:ui", ":samples:two")
        val modules = paths.map { SupermoduleClassifier.classify(path = it, declarations = declarations) }
        val internal =
            DependencyEdge(
                fromPath = ":samples:one",
                toPath = ":samples:one:ui",
                configuration = "implementation",
                isApi = false,
                isTest = false,
            )
        val external = internal.copy(toPath = ":samples:two")
        val inside =
            SupermoduleGraphValidator.validate(
                modules = modules,
                edges = listOf(element = internal),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        val outside =
            SupermoduleGraphValidator.validate(
                modules = modules,
                edges = listOf(element = external),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertEquals(expected = emptyList(), actual = inside.violations)
        assertTrue(
            actual =
                outside.violations.any {
                    it.startsWith(prefix = "SM-01:")
                },
            message = outside.violations.toString(),
        )
    }

    @Test
    fun `library mode passes a shared and a feature with facade and domain only, no out adapters`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library")
        val report =
            hexagonWithoutOutbound(
                declarations = declarations,
                topToFeature = edge(from = ":lib-parse", to = ":feature-parse", api = true),
            )
        assertEquals(expected = emptyList(), actual = report.violations, message = report.violations.toString())
        assertEquals(expected = emptyList(), actual = report.orphans, message = report.orphans.toString())
    }

    @Test
    fun `app mode also passes a shared and a feature with no out adapters, as before`() {
        val declarations = ModuleDeclarations.parse(text = ": package=knotary")
        val report =
            hexagonWithoutOutbound(
                declarations = declarations,
                topToFeature = edge(from = ":app", to = ":feature-parse"),
            )
        assertEquals(expected = emptyList(), actual = report.violations, message = report.violations.toString())
    }

    /** A feature and a shared that have only a facade and a domain: no check refuses the missing `:out-*`. */
    private fun hexagonWithoutOutbound(
        declarations: ModuleDeclarations,
        topToFeature: DependencyEdge,
    ): GraphReport {
        val paths =
            listOf(
                topToFeature.fromPath,
                ":feature-parse",
                ":feature-parse:in-facade",
                ":feature-parse:domain",
                ":shared-parse",
                ":shared-parse:in-facade",
                ":shared-parse:domain",
            )
        val modules = paths.map { SupermoduleClassifier.classify(path = it, declarations = declarations) }
        val edges =
            listOf(
                topToFeature,
                edge(from = ":feature-parse", to = ":feature-parse:in-facade", api = true),
                edge(from = ":feature-parse", to = ":feature-parse:domain"),
                edge(from = ":feature-parse:in-facade", to = ":feature-parse:domain"),
                edge(from = ":feature-parse", to = ":shared-parse"),
                edge(from = ":shared-parse", to = ":shared-parse:in-facade", api = true),
                edge(from = ":shared-parse", to = ":shared-parse:domain"),
                edge(from = ":shared-parse:in-facade", to = ":shared-parse:domain"),
            )
        return SupermoduleGraphValidator.validate(
            modules = modules,
            edges = edges,
            externalDeps = emptyList(),
            declarations = declarations,
        )
    }

    private fun edge(
        from: String,
        to: String,
        api: Boolean = false,
    ): DependencyEdge =
        DependencyEdge(
            fromPath = from,
            toPath = to,
            configuration =
                if (api) {
                    "api"
                } else {
                    "implementation"
                },
            isApi = api,
            isTest = false,
        )

    @Test
    fun `LB-01 a public feature root may declare a consumer package in library mode`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library\n:feature-draw package=com.example.draw")
        val module = SupermoduleClassifier.classify(path = ":feature-draw", declarations = declarations)
        val report =
            SupermoduleGraphValidator.validate(
                modules = listOf(element = module),
                edges = emptyList(),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertEquals(expected = emptyList(), actual = report.violations)
        assertTrue(actual = module.isPublicApi)
    }

    @Test
    fun `LB-01 an internal module cannot declare a consumer package in library mode`() {
        val declarations =
            ModuleDeclarations.parse(text = ": mode=library\n:feature-draw:domain package=com.example.domain")
        val module = SupermoduleClassifier.classify(path = ":feature-draw:domain", declarations = declarations)
        val report =
            SupermoduleGraphValidator.validate(
                modules = listOf(element = module),
                edges = emptyList(),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertTrue(
            actual = report.violations.any { it.startsWith(prefix = "LB-01:") && ":feature-draw:domain" in it },
            message = report.violations.toString(),
        )
    }

    @Test
    fun `a lib may reexport a feature root`() {
        val declarations = ModuleDeclarations.parse(text = ": mode=library")
        val modules =
            listOf(":lib-draw", ":feature-draw").map {
                SupermoduleClassifier.classify(path = it, declarations = declarations)
            }
        val edge =
            DependencyEdge(
                fromPath = ":lib-draw",
                toPath = ":feature-draw",
                configuration = "api",
                isApi = true,
                isTest = false,
            )
        val report =
            SupermoduleGraphValidator.validate(
                modules = modules,
                edges = listOf(element = edge),
                externalDeps = emptyList(),
                declarations = declarations,
            )
        assertEquals(expected = emptyList(), actual = report.violations)
    }
}
