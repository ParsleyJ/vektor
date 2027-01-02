package knotary.buildlogic

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PublicationRulesTest {
    private val declarations = ModuleDeclarations.parse(text = ": mode=library")
    private val paths =
        listOf(
            ":lib-svg",
            ":feature-svg",
            ":feature-svg:in-presentation",
            ":feature-svg:domain",
            ":shared-geometry",
            ":shared-geometry:domain",
            ":infra-draw",
            ":infra-draw:out-svg",
            ":core-id",
            ":samples:demo",
        )
    private val modules = paths.map { SupermoduleClassifier.classify(path = it, declarations = declarations) }
    private val edges =
        listOf(
            edge(from = ":lib-svg", to = ":feature-svg", configuration = "api", isApi = true),
            edge(from = ":lib-svg", to = ":core-id", configuration = "api", isApi = true),
            edge(from = ":feature-svg", to = ":feature-svg:in-presentation", configuration = "api", isApi = true),
            edge(from = ":feature-svg", to = ":feature-svg:domain"),
            edge(from = ":feature-svg", to = ":shared-geometry"),
            edge(from = ":shared-geometry", to = ":shared-geometry:domain"),
            edge(from = ":feature-svg", to = ":infra-draw"),
            edge(from = ":infra-draw", to = ":infra-draw:out-svg"),
            edge(from = ":samples:demo", to = ":lib-svg"),
        )
    private val artifacts = publishedArtifacts()
    private val bomConstraints = artifacts.map { constraint(artifact = it) }
    private val kotlin = paths.toSet()

    @Test
    fun `prefixed BOM and public artifacts reject invalid ids`() {
        val settings = ModuleDeclarations.parse(text = ": mode=library artifact-prefix=acme-")
        val module = SupermoduleClassifier.classify(path = ":lib-svg", declarations = settings)
        val artifact =
            PublishedArtifact(
                modulePath = ":lib-svg",
                publication = "maven",
                groupId = "org.example",
                artifactId = "acme-lib-svg",
                version = "1.0",
            )
        val bom = artifact.copy(modulePath = ":", artifactId = "wrong-bom")
        val facts =
            PublicationFacts(
                mode = KnotaryMode.LIBRARY,
                modules = listOf(element = module),
                publications = listOf(artifact, bom),
                bomPaths = setOf(element = ":"),
                bomConstraints = listOf(element = constraint(artifact = artifact)),
                declarations = settings,
            )
        for (id in listOf("wrong-bom", "acme-")) {
            assertTrue(
                actual =
                    PublicationRules
                        .violations(
                            facts =
                                facts.copy(
                                    publications = listOf(artifact, bom.copy(artifactId = id)),
                                ),
                        ).any { id in it && "LB-06" in it },
            )
        }
    }

    @Test
    fun `public artifacts cannot end in internal`() {
        val artifact = artifacts.first { it.modulePath == ":lib-svg" }.copy(artifactId = "lib-svg-internal")
        val violations =
            verified(
                publications =
                    artifacts.map {
                        if (it == artifacts.first()) {
                            artifact
                        } else {
                            it
                        }
                    },
            )
        assertTrue(
            actual = violations.any { "lib-svg-internal" in it && "LB-06" in it },
            message = violations.toString(),
        )
    }

    @Test
    fun `duplicate publication names fail`() {
        val publications =
            listOf(
                PublishedArtifact(
                    modulePath = ":lib-one",
                    publication = "maven",
                    groupId = "org.acme",
                    artifactId = "acme-one",
                    version = "1.0",
                ),
                PublishedArtifact(
                    modulePath = ":lib-two",
                    publication = "maven",
                    groupId = "org.acme",
                    artifactId = "acme-one",
                    version = "1.0",
                ),
            )
        val violations =
            PublicationRules.violations(
                facts = PublicationFacts(mode = KnotaryMode.LIBRARY, publications = publications),
            )
        assertTrue(actual = violations.any { "acme-one" in it && "duplicate" in it }, message = violations.toString())
    }

    @Test
    fun `configured artifact names are accepted by publication verification`() {
        val settings =
            ModuleDeclarations.parse(
                text = ": mode=library artifact-prefix=acme-\n:lib-svg artifact-name=svg",
            )
        val module = SupermoduleClassifier.classify(path = ":lib-svg", declarations = settings)
        val publication =
            PublishedArtifact(
                modulePath = ":lib-svg",
                publication = "maven",
                groupId = "org.acme",
                artifactId = "acme-svg",
                version = "1.0",
            )
        val violations =
            PublicationRules.violations(
                facts =
                    PublicationFacts(
                        mode = KnotaryMode.LIBRARY,
                        modules = listOf(element = module),
                        publications = listOf(element = publication),
                        bomConstraints =
                            listOf(
                                element =
                                    BomConstraint(
                                        bomPath = ":bom",
                                        groupId = "org.acme",
                                        artifactId = "acme-svg",
                                        version = "1.0",
                                    ),
                            ),
                        declarations = settings,
                    ),
            )
        assertEquals(expected = emptyList(), actual = violations)
    }

    @Test
    fun `library modules are the lib roots and everything reachable through non-test dependencies`() {
        assertEquals(
            expected = paths.filterNot { it == ":samples:demo" }.toSet(),
            actual = PublicationRules.libraryModules(modules = modules, edges = edges),
        )
    }

    @Test
    fun `app mode has no publication violations`() {
        assertEquals(
            expected = emptyList(),
            actual =
                PublicationRules.violations(
                    facts =
                        PublicationFacts(
                            mode = KnotaryMode.APP,
                            modules = modules,
                            edges = edges,
                            kotlinModules = kotlin,
                        ),
                ),
        )
    }

    @Test
    fun `a valid library build passes`() {
        assertEquals(expected = emptyList(), actual = verified())
    }

    @Test
    fun `internal publications without the suffix fail naming every artifact`() {
        val broken =
            artifacts.map {
                if (it.modulePath == ":feature-svg:domain" && it.artifactId == "feature-svg-domain-internal") {
                    it.copy(artifactId = "domain")
                } else {
                    it
                }
            }
        val violations =
            verified(publications = broken).filter { it.startsWith(prefix = "LB-06:") && "suffix" in it }
        assertEquals(expected = 1, actual = violations.size, message = violations.toString())
        val message = violations.single()
        assertTrue(actual = "':feature-svg:domain'" in message, message = message)
        assertTrue(actual = "'com.example:domain:1.0'" in message, message = message)
    }

    @Test
    fun `a publication whose artifactId is not the flat module path fails naming publication and expected name`() {
        val broken =
            artifacts.map {
                when {
                    it.modulePath == ":lib-svg" && it.artifactId == "lib-svg" ->
                        it.copy(artifactId = "svg-custom")

                    it.modulePath == ":feature-svg:domain" && it.artifactId == "feature-svg-domain-internal" ->
                        it.copy(artifactId = "custom-internal")

                    else -> it
                }
            }
        val violations =
            verified(publications = broken).filter { it.startsWith(prefix = "LB-06:") && "flattened" in it }
        assertEquals(expected = 2, actual = violations.size, message = violations.toString())
        val public = violations.single { "':lib-svg'" in it }
        assertTrue(
            actual =
                "'kotlinMultiplatform'" in public && "'svg-custom'" in public && "expected 'lib-svg'" in public,
            message = public,
        )
        val internal = violations.single { "':feature-svg:domain'" in it }
        assertTrue(
            actual = "'custom-internal'" in internal && "expected 'feature-svg-domain-internal'" in internal,
            message = internal,
        )
    }

    @Test
    fun `a BOM constraint whose version differs from the published artifact fails`() {
        val target = artifacts.single { it.modulePath == ":lib-svg" && it.artifactId == "lib-svg-jvm" }
        val stale =
            bomConstraints.map {
                if (it.groupId == target.groupId && it.artifactId == target.artifactId) {
                    it.copy(version = "0.9")
                } else {
                    it
                }
            }
        val violations = verified(bomConstraints = stale)
        assertEquals(expected = 1, actual = violations.size, message = violations.toString())
        val message = violations.single()
        assertTrue(actual = message.startsWith(prefix = "LB-07:"), message = message)
        assertTrue(actual = "'com.example:lib-svg-jvm:1.0'" in message, message = message)
    }

    @Test
    fun `a module behind a lib without a publication fails naming it`() {
        val missing = ":shared-geometry:domain"
        val violations = verified(publications = artifacts.filterNot { it.modulePath == missing })
        assertTrue(
            actual = violations.any { it.startsWith(prefix = "LB-06:") && "'$missing'" in it && "not published" in it },
            message = violations.toString(),
        )
    }

    @Test
    fun `a missing BOM constraint fails naming the artifact, target publications included`() {
        val target = artifacts.single { it.modulePath == ":lib-svg" && it.artifactId == "lib-svg-jvm" }
        val violations =
            verified(
                bomConstraints =
                    bomConstraints.filterNot {
                        it.artifactId == target.artifactId &&
                            it.groupId == target.groupId
                    },
            )
        assertEquals(expected = 1, actual = violations.size, message = violations.toString())
        val message = violations.single()
        assertTrue(actual = message.startsWith(prefix = "LB-07:"), message = message)
        assertTrue(actual = "'com.example:lib-svg-jvm:1.0'" in message, message = message)
        assertTrue(actual = ":lib-svg" in message, message = message)
    }

    @Test
    fun `a BOM listing every artifact of the build passes, its own publication excepted`() {
        val bomArtifact =
            PublishedArtifact(
                modulePath = ":bom",
                publication = "maven",
                groupId = "com.example",
                artifactId = "bom",
                version = "1.0",
            )
        assertEquals(
            expected = emptyList(),
            actual = verified(publications = artifacts + bomArtifact, bomPaths = setOf(element = ":bom")),
        )
    }

    @Test
    fun `no BOM lists the published artifacts`() {
        val violations = verified(bomConstraints = emptyList(), bomPaths = emptySet())
        assertEquals(
            expected = artifacts.map { "${it.groupId}:${it.artifactId}" }.toSet(),
            actual =
                violations
                    .filter { it.startsWith(prefix = "LB-07:") }
                    .map {
                        it
                            .substringAfter(
                                delimiter = "'",
                            ).substringBefore(delimiter = "'")
                            .substringBeforeLast(delimiter = ":")
                    }.toSet(),
        )
    }

    @Test
    fun `public modules need Kotlin ABI validation in their gate`() {
        val withoutDump = verified(abiModules = kotlin - ":lib-svg")
        assertTrue(
            actual =
                withoutDump.any {
                    it.startsWith(prefix = "LB-06:") && "':lib-svg'" in it && "abiValidation()" in it
                },
            message = withoutDump.toString(),
        )
        val withoutGate = verified(abiGates = kotlin - ":lib-svg")
        assertTrue(
            actual =
                withoutGate.any {
                    it.startsWith(prefix = "LB-06:") && "':lib-svg'" in it && "checkKotlinAbi" in it
                },
            message = withoutGate.toString(),
        )
    }

    @Test
    fun `internal modules have no Kotlin ABI validation`() {
        val violations = verified(abiModules = PUBLIC + ":feature-svg:domain")
        assertTrue(
            actual =
                violations.any {
                    it.startsWith(prefix = "LB-06:") && "':feature-svg:domain'" in it && "no API dump" in it
                },
            message = violations.toString(),
        )
    }

    @Test
    fun `non-Kotlin public modules need no ABI validation`() {
        assertEquals(
            expected = emptyList(),
            actual =
                verified(
                    kotlinModules = kotlin - ":lib-svg",
                    abiModules = PUBLIC - ":lib-svg",
                    abiGates =
                        PUBLIC - ":lib-svg",
                ),
        )
    }

    private fun verified(
        publications: List<PublishedArtifact> = artifacts,
        bomConstraints: List<BomConstraint> = this.bomConstraints,
        bomPaths: Set<String> = emptySet(),
        kotlinModules: Set<String> = kotlin,
        abiModules: Set<String> = PUBLIC,
        abiGates: Set<String> = PUBLIC,
    ): List<String> =
        PublicationRules.violations(
            facts =
                PublicationFacts(
                    mode = KnotaryMode.LIBRARY,
                    modules = modules,
                    edges = edges,
                    publications = publications,
                    bomConstraints = bomConstraints,
                    bomPaths = bomPaths,
                    kotlinModules = kotlinModules,
                    abiModules = abiModules,
                    abiGates = abiGates,
                ),
        )

    private fun publishedArtifacts(): List<PublishedArtifact> =
        paths.filterNot { it == ":samples:demo" }.flatMap { module ->
            val name = module.removePrefix(prefix = ":").replace(oldChar = ':', newChar = '-')
            val suffix =
                if (module in PUBLIC) {
                    ""
                } else {
                    "-internal"
                }
            listOf(
                PublishedArtifact(
                    modulePath = module,
                    publication = "kotlinMultiplatform",
                    groupId = "com.example",
                    artifactId = "$name$suffix",
                    version = "1.0",
                ),
                PublishedArtifact(
                    modulePath = module,
                    publication = "jvm",
                    groupId = "com.example",
                    artifactId = "$name-jvm$suffix",
                    version = "1.0",
                ),
            )
        }

    private fun constraint(artifact: PublishedArtifact): BomConstraint =
        BomConstraint(
            bomPath = ":bom",
            groupId = artifact.groupId,
            artifactId = artifact.artifactId,
            version = artifact.version,
        )

    private fun edge(
        from: String,
        to: String,
        configuration: String = "implementation",
        isApi: Boolean = false,
    ): DependencyEdge =
        DependencyEdge(
            fromPath = from,
            toPath = to,
            configuration = configuration,
            isApi = isApi,
            isTest = false,
        )

    private companion object {
        val PUBLIC: Set<String> = setOf(":lib-svg", ":feature-svg", ":feature-svg:in-presentation", ":core-id")
    }
}
