package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** Core (LP-05): an inbound adapter reaches an outbound port only through a use case. */
internal object OutboundPortChecks {
    private val inbound: Set<Zone> = setOf(Zone.IN_FACADE, Zone.IN_PRESENTATION, Zone.IN_OTHER)
    private val word = Regex(pattern = """[A-Za-z_][\w.]*""")

    /** The supertypes of an `object :` expression, up to its body or the arguments of its class. */
    private val objectExpression = Regex(pattern = """\bobject\s*:\s*([^{(]+)""")

    /** A capitalised name before `{` or `(`: `Port { }` or `Port(::f)` is a SAM constructor of a fun interface. */
    private val called = Regex(pattern = """\b([A-Z][\w.]*)\s*[{(]""")
    private val typeAlias = Regex(pattern = """\btypealias\s+(\w+)\s*(?:<[^=]*>)?\s*=\s*([\w.]+)""")

    /** Each line of an `:in-*` file that names an outbound port: by import, alias, full or nested name. */
    public fun checkPortImports(files: List<KoFileDeclaration>): List<Offence> {
        val ports = outboundPorts(files = files)
        return files
            .filter { ScopeHelpers.classifyFile(file = it)?.zone in inbound }
            .flatMap { file ->
                val names = TypeNames(file = file, declared = ports)
                val code = Blank.strip(source = file.text)
                word
                    .findAll(input = code)
                    .map { names.resolve(word = it.value) to Blank.lineOf(source = code, offset = it.range.first) }
                    .filter { (name, _) -> name in ports }
                    .distinct()
                    .map { (name, line) ->
                        Offence(
                            path = ScopeHelpers.relPath(file = file),
                            what = "names the outbound port '$name' at line $line",
                        )
                    }.toList()
            }
    }

    /**
     * The interfaces of a `:domain` that an `:out-*` of the same supermodule implements by a class, an object, an
     * `object :` expression or a SAM constructor, with the `:domain` interfaces they extend and their type aliases.
     */
    internal fun outboundPorts(files: List<KoFileDeclaration>): Set<String> {
        val modules = files.associateWith { ScopeHelpers.classifyFile(file = it) }
        val domainFiles = files.filter { modules[it]?.zone == Zone.DOMAIN }
        val domain =
            domainFiles
                .flatMap { file ->
                    file.interfaces(includeNested = true).map {
                        it.fullyQualifiedName.orEmpty() to
                            modules[file]?.supermodule
                    }
                }.toMap()
        val implemented =
            files
                .filter { modules[it]?.zone == Zone.OUTBOUND }
                .flatMap { file ->
                    implementedNames(file = file, domain = domain.keys, samTypes = funInterfaces(files = domainFiles))
                        .filter { it in domain && domain[it] == modules[file]?.supermodule }
                }.toSet()
        val ports = extended(ports = implemented, supertypes = supertypes(files = domainFiles, domain = domain.keys))
        return ports + aliases(files = domainFiles, domain = domain.keys).filterValues { it in ports }.keys
    }

    /** The full names of the types that [file] implements by a class, an object, an `object :` or a SAM constructor. */
    internal fun implementedNames(
        file: KoFileDeclaration,
        domain: Set<String>,
        samTypes: Set<String>,
    ): List<String> {
        val names = TypeNames(file = file, declared = domain)
        val code = Blank.strip(source = file.text)
        val parents = file.classesAndObjects(includeNested = true).flatMap { it.parents() }.map { it.name }
        val expressions =
            objectExpression.findAll(input = code).flatMap { it.groupValues[1].split(',') }.map {
                it.substringBefore(delimiter = '<').substringBefore(delimiter = " by ").trim()
            }
        val constructed =
            called
                .findAll(input = code)
                .filterNot {
                    Regex(pattern = """(?:\binterface|:)\s*$""")
                        .containsMatchIn(input = code.substring(startIndex = 0, endIndex = it.range.first))
                }.map { names.resolve(word = it.groupValues[1]) }
                .filter {
                    it in
                        samTypes
                }
        return (parents + expressions).map { names.resolve(word = it.substringBefore(delimiter = '<')) } + constructed
    }

    internal fun funInterfaces(files: List<KoFileDeclaration>): Set<String> =
        files
            .flatMap { file -> file.interfaces(includeNested = true).filter { it.hasFunModifier } }
            .map { it.fullyQualifiedName.orEmpty() }
            .toSet()

    /** Each `:domain` interface, and the `:domain` interfaces it extends. */
    private fun supertypes(
        files: List<KoFileDeclaration>,
        domain: Set<String>,
    ): Map<String, List<String>> =
        files
            .flatMap { file ->
                val names = TypeNames(file = file, declared = domain)
                file.interfaces(includeNested = true).map { declaration ->
                    declaration.fullyQualifiedName.orEmpty() to
                        declaration.parents().map { names.resolve(word = it.name.substringBefore(delimiter = '<')) }
                }
            }.toMap()

    /** [ports] and every interface that one of them extends, however far up. */
    private fun extended(
        ports: Set<String>,
        supertypes: Map<String, List<String>>,
    ): Set<String> {
        var found = ports
        var grown = true
        while (grown) {
            val next = found + found.flatMap { supertypes[it].orEmpty() }.filter { it in supertypes }
            grown = next.size > found.size
            found = next
        }
        return found
    }

    /** Each type alias declared in a `:domain`, by full name, and the full name of what it stands for. */
    private fun aliases(
        files: List<KoFileDeclaration>,
        domain: Set<String>,
    ): Map<String, String> =
        files
            .flatMap { file ->
                val names = TypeNames(file = file, declared = domain)
                typeAlias.findAll(input = Blank.strip(source = file.text)).map {
                    "${file.packagee?.name}.${it.groupValues[1]}" to names.resolve(word = it.groupValues[2])
                }
            }.toMap()
}

class OutboundPortTest {
    @Test
    fun `LP-05 no inbound adapter imports an outbound port`() {
        assertNone(
            rule = "LP-05: An :in-* adapter never imports an outbound port; it calls a use case",
            offences = OutboundPortChecks.checkPortImports(files = ScopeHelpers.productionFiles()),
            where = ".claude/rules/02-layer-placement.md",
        )
    }

    @Test
    fun `TS-03 LP-05 flags the import of a port and passes a use case and an interface no adapter implements`(
        @TempDir dir: File,
    ) {
        val domain = "package knotary.shared.notes.domain"
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Notes.kt",
            content =
                "$domain\ninterface NotesPort { fun load(): String }\ninterface Clock { fun now(): Long }\n" +
                    "class LoadNote(private val port: NotesPort) { operator fun invoke(): String = port.load() }",
        )
        writeFixture(
            root = dir,
            module = "shared-notes/out-data",
            path = "DiskNotes.kt",
            content =
                "package knotary.shared.notes.outbound.data\nimport knotary.shared.notes.domain.NotesPort\n" +
                    "internal class DiskNotes : NotesPort { override fun load(): String = \"\" }",
        )
        // the same simple name in another supermodule, which no adapter implements
        writeFixture(
            root = dir,
            module = "shared-tags/domain",
            path = "NotesPort.kt",
            content = "package knotary.shared.tags.domain\ninterface NotesPort { fun load(): String }",
        )
        val facade = "package knotary.shared.notes.inbound.facade"
        writeFixture(
            root = dir,
            module = "shared-notes/in-facade",
            path = "Bad.kt",
            content = "$facade\n\nimport knotary.shared.notes.domain.NotesPort\nclass Bad(val port: NotesPort)",
        )
        writeFixture(
            root = dir,
            module = "shared-notes/in-facade",
            path = "Fine.kt",
            content =
                "$facade\nimport knotary.shared.notes.domain.Clock\nimport knotary.shared.notes.domain.LoadNote\n" +
                    "class Fine(val load: LoadNote, val clock: Clock)",
        )
        writeFixture(
            root = dir,
            module = "shared-tags/in-facade",
            path = "Tags.kt",
            content =
                "package knotary.shared.tags.inbound.facade\nimport knotary.shared.tags.domain.NotesPort\n" +
                    "class Tags(val port: NotesPort)",
        )

        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = OutboundPortChecks.checkPortImports(files = files)

        assertEquals(
            expected =
                listOf(3, 4).map {
                    "shared-notes/in-facade/src/commonMain/kotlin/Bad.kt: " +
                        "names the outbound port 'knotary.shared.notes.domain.NotesPort' at line $it"
                },
            actual = found.map { "${it.path.substringAfter(delimiter = "${dir.name}/")}: ${it.what}" },
        )
    }

    @Test
    fun `TS-03 LP-05 finds a port by full name, alias or nesting, the ports it extends and ports with no class`(
        @TempDir dir: File,
    ) {
        writeFixture(root = dir, module = "shared-notes/domain", path = "Ports.kt", content = DOMAIN)
        writeFixture(root = dir, module = "shared-notes/out-data", path = "Out.kt", content = OUT)
        writeFixture(root = dir, module = "shared-notes/in-facade", path = "Uses.kt", content = USES)

        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = OutboundPortChecks.checkPortImports(files = files)

        val named =
            listOf(
                "NoteReader" to 2,
                "NoteReader" to 9,
                "TagsPort" to 3,
                "TagsPort" to 10,
                "PhotoStore" to 4,
                "PhotoStore" to 11,
                "Outer.Inner" to 12,
                "Reader" to 6,
                "Reader" to 13,
                "LogPort" to 7,
                "LogPort" to 14,
                "NotesPort" to 16,
            )
        assertEquals(
            expected =
                named
                    .map { (port, line) -> "names the outbound port 'knotary.shared.notes.domain.$port' at line $line" }
                    .sorted(),
            actual = found.map { it.what }.sorted(),
        )
    }

    private companion object {
        const val DOMAIN =
            "package knotary.shared.notes.domain\ninterface NoteReader { fun load(): String }\n" +
                "interface NotesPort : NoteReader\ninterface TagsPort { fun tags(): List<String> }\n" +
                "fun interface PhotoStore { fun save(photo: String) }\nclass Outer { interface Inner { fun x() } }\n" +
                "interface LogPort { fun log() }\ninterface Unused\ntypealias Reader = NotesPort\n"
        const val OUT =
            "package knotary.shared.notes.outbound.data\nimport knotary.shared.notes.domain.LogPort\n" +
                "import knotary.shared.notes.domain.NotesPort\nimport knotary.shared.notes.domain.Outer\n" +
                "import knotary.shared.notes.domain.PhotoStore\nimport knotary.shared.notes.domain.TagsPort\n" +
                "internal class DiskNotes : NotesPort { override fun load(): String = \"\" }\n" +
                "internal fun tags(): TagsPort = object : TagsPort { override fun tags() = emptyList<String>() }\n" +
                "internal val photos = PhotoStore { }\n" +
                "internal class Deep : Outer.Inner { override fun x() = Unit }\n" +
                "internal class Logged(log: LogPort) : LogPort by log\n"
        const val USES =
            "package knotary.shared.notes.inbound.facade\nimport knotary.shared.notes.domain.NoteReader\n" +
                "import knotary.shared.notes.domain.TagsPort as Tags\nimport knotary.shared.notes.domain.PhotoStore\n" +
                "import knotary.shared.notes.domain.Outer\nimport knotary.shared.notes.domain.Reader\n" +
                "import knotary.shared.notes.domain.LogPort\nimport knotary.shared.notes.domain.Unused\n" +
                "class A(val a: NoteReader)\nclass B(val b: Tags)\nclass C(val c: PhotoStore)\n" +
                "class D(val d: Outer.Inner)\nclass E(val e: Reader)\nclass F(val f: LogPort)\n" +
                "class G(val g: Unused)\n" +
                "class FullName(val port: knotary.shared.notes.domain.NotesPort)\n"
    }
}
