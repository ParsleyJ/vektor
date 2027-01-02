package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

internal object PortContractChecks {
    /** Reports outbound ports with multiple implementations and no contract test naming the port. */
    fun check(files: List<KoFileDeclaration>): List<Offence> {
        val ports = OutboundPortChecks.outboundPorts(files = files.filterNot { ScopeHelpers.isTestFile(file = it) })
        val samTypes = OutboundPortChecks.funInterfaces(files = files)
        val ancestors =
            files
                .flatMap { file ->
                    val names = TypeNames(file = file, declared = ports)
                    file.interfaces(includeNested = true).map { declaration ->
                        declaration.fullyQualifiedName.orEmpty() to
                            declaration.parents(indirectParents = true).map {
                                names.resolve(word = it.name.substringBefore(delimiter = '<'))
                            }
                    }
                }.toMap()
        val implementations = implementations(files = files, ports = ports, samTypes = samTypes, ancestors = ancestors)
        return implementations.filterValues { it.size >= 2 }.keys.mapNotNull { port ->
            val named =
                files.any { file ->
                    file
                        .classes(includeNested = true)
                        .filter { it.name.endsWith(suffix = "ContractTest") }
                        .any { suite ->
                            Regex(pattern = """[A-Za-z_][\w.]*""")
                                .findAll(input = Blank.strip(source = suite.text))
                                .any { TypeNames(file = file, declared = ports).resolve(word = it.value) == port }
                        }
                }
            if (named) {
                null
            } else {
                val location =
                    files.firstOrNull { file ->
                        file.interfaces(includeNested = true).any { it.fullyQualifiedName == port }
                    }
                Offence(
                    path = location?.let { ScopeHelpers.relPath(file = it) } ?: port,
                    what =
                        "$port has multiple implementations but no contract test: " +
                            implementations[port].orEmpty().joinToString(),
                )
            }
        }
    }

    private fun implementations(
        files: List<KoFileDeclaration>,
        ports: Set<String>,
        samTypes: Set<String>,
        ancestors: Map<String, List<String>>,
    ): Map<String, List<String>> =
        files
            .flatMap { file ->
                val names = TypeNames(file = file, declared = ports)
                val declarations =
                    file
                        .classesAndObjects(includeNested = true)
                        .filterNot {
                            Regex(
                                pattern = """\babstract\s+class\b""",
                            ).containsMatchIn(input = it.text.substringBefore(delimiter = '{'))
                        }.flatMap { declaration ->
                            declaration.parents(indirectParents = true).map { parent ->
                                names.resolve(word = parent.name.substringBefore(delimiter = '<')) to
                                    "${ScopeHelpers.classifyFile(
                                        file = file,
                                    )?.path}:${declaration.fullyQualifiedName}"
                            }
                        }.filter { it.first in ports }
                        .flatMap { (port, implementation) ->
                            (listOf(element = port) + ancestors[port].orEmpty()).map { it to implementation }
                        }.filter { it.first in ports }
                val unassigned =
                    OutboundPortChecks
                        .implementedNames(file = file, domain = ports, samTypes = samTypes)
                        .filter { it in ports }
                        .toMutableList()
                file.classesAndObjects(includeNested = true).flatMap { it.parents() }.forEach { parent ->
                    unassigned.remove(element = names.resolve(word = parent.name.substringBefore(delimiter = '<')))
                }
                declarations + unassigned.mapIndexed { index, port -> port to "${file.path}:$index" }
            }.distinct()
            .groupBy(keySelector = { it.first }, valueTransform = { it.second })
}

class PortContractTest {
    @Test
    fun `Knotary skill pack list has consistent indentation`() {
        val root = locateRepoRoot()
        assumeKnotaryRepository(root = root)
        val skill = root.resolve(relative = "skills/knotary/SKILL.md").readLines()
        val line = skill.single { "Without `kmp`" in it }
        assertTrue(actual = line.startsWith(prefix = "     - ") && !line.startsWith(prefix = "      "))
    }

    @Test
    fun `TS-02 check names collaborator-only suite limitation`() {
        val rules = locateRepoRoot().resolve(relative = ".claude/rules/tests.md").readText()
        val section = rules.substringAfter(delimiter = "## TS-02").substringBefore(delimiter = "## TS-03")
        assertTrue(actual = "collaborator" in section)
    }

    @Test
    fun `TS-02 reports port location and implementation names`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Notes.kt",
            content = "package planted\ninterface NotesPort",
        )
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Adapters.kt",
            content = "package planted\nclass Disk : NotesPort\nclass Memory : NotesPort",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val offence = PortContractChecks.check(files = files).single()
        assertTrue(actual = offence.path.endsWith(suffix = "Notes.kt"))
        assertTrue(actual = "Disk" in offence.what && "Memory" in offence.what)
    }

    @Test
    fun `TS-02 ignores port names in contract comments`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Notes.kt",
            content = "package planted\ninterface NotesPort",
        )
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Adapters.kt",
            content = "package planted\nclass Disk : NotesPort\nclass Memory : NotesPort",
        )
        writeFixture(
            root = dir,
            module = "shared-notes/testing",
            path = "Contract.kt",
            content = "package planted\nabstract class NotesContractTest { /* NotesPort */ }",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = PortContractChecks.check(files = files).size)
    }

    @Test
    fun `TS-02 counts fake classes objects and SAM constructors in tests`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "NotesPort.kt",
            content = "package planted\nfun interface NotesPort { fun load(): String }",
        )
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Disk.kt",
            content = "package planted\nclass Disk : NotesPort { override fun load() = \"\" }",
        )
        val fake = dir.resolve(relative = "shared-notes/out-store/src/commonTest/kotlin/Fakes.kt")
        fake.parentFile.mkdirs()
        listOf(
            "class Fake : NotesPort { override fun load() = \"\" }",
            "val fake = object : NotesPort { override fun load() = \"\" }",
            "val fake = NotesPort { \"\" }",
        ).forEach { content ->
            fake.writeText(text = "package planted\n$content")
            val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
            assertEquals(expected = 1, actual = PortContractChecks.check(files = files).size, message = content)
        }
    }

    @Test
    fun `TS-02 counts implementations through a subinterface`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "NotesPort.kt",
            content = "package planted\ninterface NotesPort\ninterface SearchableNotes : NotesPort",
        )
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Adapters.kt",
            content = "package planted\nclass Disk : NotesPort\nclass Sql : SearchableNotes",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = PortContractChecks.check(files = files).size)
    }

    @Test
    fun `TS-02 counts concrete indirect implementations`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "NotesPort.kt",
            content = "package planted\ninterface NotesPort",
        )
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Adapters.kt",
            content =
                "package planted\nabstract class StoredNotes : NotesPort\n" +
                    "class Disk : StoredNotes()\nclass Sql : StoredNotes()",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = PortContractChecks.check(files = files).size)
    }

    @Test
    fun `TS-02 a fun interface with one adapter has one implementation`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "NotesPort.kt",
            content = "package planted\nfun interface NotesPort { fun load(): String }",
        )
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Disk.kt",
            content = "package planted\nclass Disk : NotesPort { override fun load(): String = \"\" }",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 0, actual = PortContractChecks.check(files = files).size)
    }

    @Test
    fun `TS-02 ports with multiple implementations name a contract test`() {
        val files = ScopeHelpers.productionFiles() + ScopeHelpers.testFiles()
        assertTrue(actual = files.isNotEmpty())
        assertNone(
            rule = "TS-02: A port with multiple implementations has a contract test",
            offences = PortContractChecks.check(files = files),
            where = ".claude/rules/tests.md",
        )
    }

    @Test
    fun `TS-03 TS-02 flags a port with two adapters and no contract suite`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "NotesPort.kt",
            content = "package planted\ninterface NotesPort",
        )
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Adapters.kt",
            content = "package planted\nclass Disk : NotesPort\nclass Memory : NotesPort",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = PortContractChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 TS-02 a contract test naming the port clears the offence`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "NotesPort.kt",
            content = "package planted\ninterface NotesPort",
        )
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Adapters.kt",
            content = "package planted\nclass Disk : NotesPort\nclass Memory : NotesPort",
        )
        writeFixture(
            root = dir,
            module = "shared-notes/testing",
            path = "NotesContractTest.kt",
            content = "package planted\nabstract class NotesContractTest { abstract fun port(): NotesPort }",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 0, actual = PortContractChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 TS-02 unrelated contract with the same simple name does not clear a port`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "NotesPort.kt",
            content = "package notes\ninterface NotesPort",
        )
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Adapters.kt",
            content = "package notes\nclass Disk : NotesPort\nclass Memory : NotesPort",
        )
        writeFixture(
            root = dir,
            module = "shared-tags/testing",
            path = "OtherContractTest.kt",
            content =
                "package tags\ninterface NotesPort\n" +
                    "abstract class OtherContractTest { abstract fun port(): NotesPort }",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = PortContractChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 TS-02 port named outside contract class does not clear it`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "NotesPort.kt",
            content = "package planted\ninterface NotesPort",
        )
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Adapters.kt",
            content = "package planted\nclass Disk : NotesPort\nclass Memory : NotesPort",
        )
        writeFixture(
            root = dir,
            module = "shared-notes/testing",
            path = "Tests.kt",
            content = "package planted\nclass OtherContractTest\nclass Uses(val port: NotesPort)",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = PortContractChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 TS-02 a fake alone does not turn a domain interface into an outbound port`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "NotesPort.kt",
            content = "package planted\ninterface NotesPort",
        )
        val fake = dir.resolve(relative = "shared-notes/out-store/src/commonTest/kotlin/Fakes.kt")
        fake.parentFile.mkdirs()
        fake.writeText(text = "package planted\nclass FakeOne : NotesPort\nclass FakeTwo : NotesPort")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 0, actual = PortContractChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 TS-02 expect and actual adapters are one implementation`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "NotesPort.kt",
            content = "package planted\ninterface NotesPort",
        )
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Store.kt",
            content = "package planted\nexpect class Store : NotesPort",
        )
        listOf("androidMain", "iosMain").forEach { sourceSet ->
            val file = dir.resolve(relative = "shared-notes/out-store/src/$sourceSet/kotlin/Store.kt")
            file.parentFile.mkdirs()
            file.writeText(text = "package planted\nactual class Store : NotesPort")
        }
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 0, actual = PortContractChecks.check(files = files).size)
    }
}
