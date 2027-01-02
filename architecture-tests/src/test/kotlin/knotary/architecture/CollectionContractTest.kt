package knotary.architecture

import com.lemonappdev.konsist.api.KoModifier
import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoBaseDeclaration
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.provider.KoConstructorProvider
import com.lemonappdev.konsist.api.provider.KoNameProvider
import com.lemonappdev.konsist.api.provider.KoPropertyProvider
import com.lemonappdev.konsist.api.provider.KoReceiverTypeProvider
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

internal object CollectionContractChecks {
    private val bannedKotlin =
        setOf(
            "Iterable",
            "Collection",
            "MutableIterable",
            "MutableCollection",
            "MutableList",
            "MutableSet",
            "MutableMap",
            "ArrayList",
            "HashSet",
            "LinkedHashSet",
            "HashMap",
            "LinkedHashMap",
            "ArrayDeque",
        )
    private val bannedJava =
        setOf(
            "Collection",
            "List",
            "Set",
            "Map",
            "ArrayList",
            "HashSet",
            "LinkedHashSet",
            "HashMap",
            "LinkedHashMap",
            "ArrayDeque",
        )
    private val bannedQualified =
        bannedKotlin.map { "kotlin.collections.$it" }.toSet() +
            bannedJava.map { "java.util.$it" }.toSet() +
            "java.lang.Iterable"

    private data class Candidate(
        val what: String,
        val type: String,
    )

    /**
     * K-04: what code outside a file or a private class can see — public, internal or protected, not private — must
     * not return or hold a loose or mutable collection type, in any type name of the written type. Overrides don't
     * count: their type is given. A property from a constructor counts once. Only written types are read, with type
     * aliases followed across the scanned files.
     */
    public fun check(files: List<KoFileDeclaration>): List<Offence> {
        val scope = TypeScope(files = files)
        return files.flatMap { file -> offencesIn(file = file, scope = scope) }
    }

    private fun offencesIn(
        file: KoFileDeclaration,
        scope: TypeScope,
    ): List<Offence> {
        val candidates = mutableListOf<Candidate>()
        collectFunctions(file = file, into = candidates)
        val properties = linkedMapOf<String, String>()
        collectProperties(provider = file, owner = null, into = properties)
        file
            .classesAndInterfacesAndObjects(includeNested = true, includeLocal = false)
            .forEach { cls -> collectProperties(provider = cls, owner = cls.name, into = properties) }
        properties.forEach { (what, type) -> candidates.add(element = Candidate(what = what, type = type)) }
        return candidates
            .filter { isBanned(type = it.type, file = file, scope = scope) }
            .map { Offence(path = ScopeHelpers.relPath(file = file), what = "K-04 ${it.what}") }
    }

    private fun collectFunctions(
        file: KoFileDeclaration,
        into: MutableList<Candidate>,
    ) {
        file
            .functions(includeNested = true, includeLocal = false)
            .filter { isContract(declaration = it) && !it.hasOverrideModifier }
            .forEach { fn ->
                fn.returnType?.text?.let { type ->
                    into.add(element = Candidate(what = "function '${fullName(of = fn)}' returns '$type'", type = type))
                }
            }
    }

    private fun collectProperties(
        provider: KoPropertyProvider,
        owner: String?,
        into: MutableMap<String, String>,
    ) {
        provider
            .properties(includeNested = false)
            .filter { isContract(declaration = it) && !it.hasOverrideModifier }
            .forEach { property ->
                property.type?.text?.let { type ->
                    into[propertyWhat(name = property.name, type = type, owner = owner)] =
                        type
                }
            }
        if (provider is KoConstructorProvider) {
            provider.constructors
                .filter { isContract(declaration = it) }
                .flatMap { it.parameters }
                .filter {
                    (it.isVal || it.isVar) && !it.hasModifier(modifier = KoModifier.PRIVATE) &&
                        !it.hasModifier(modifier = KoModifier.OVERRIDE)
                }.forEach { parameter ->
                    val type = parameter.type.text
                    into[propertyWhat(name = parameter.name, type = type, owner = owner)] = type
                }
        }
    }

    private fun propertyWhat(
        name: String,
        type: String,
        owner: String?,
    ): String = "'$name: $type'" + owner?.let { " in '$it'" }.orEmpty()

    private fun isContract(declaration: KoBaseDeclaration): Boolean = !ScopeHelpers.isPrivate(declaration = declaration)

    private fun isBanned(
        type: String,
        file: KoFileDeclaration,
        scope: TypeScope,
    ): Boolean =
        scope
            .typesOf(type = type, file = file)
            .any { name -> name in bannedQualified || ('.' !in name && name in bannedKotlin) }

    private fun <T> fullName(of: T): String where T : KoReceiverTypeProvider, T : KoNameProvider =
        of.receiverType?.let { "${it.text}." }.orEmpty() + of.name
}

class CollectionContractTest {
    @Test
    fun `K-04 visible contracts return read-only collection types`() {
        assertNone(
            rule = "K-04: Visible contracts return the tightest read-only collection type",
            offences = CollectionContractChecks.check(files = ScopeHelpers.productionFiles()),
            where = ".claude/rules/kotlin-contracts.md",
        )
    }

    @Test
    fun `TS-03 K-04 catches loose and mutable return types in visible contracts`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "core-id",
            path = "Contracts.kt",
            content =
                """
                internal val top: Iterable<Int> = listOf()
                private val own: MutableList<Int> = mutableListOf()
                fun loose(): Collection<Int> = listOf()
                fun tight(): List<Int> = listOf()
                fun stream(): Sequence<Int> = sequenceOf()
                private fun alone(): MutableSet<Int> = mutableSetOf()
                internal fun inside(): MutableMap<String, Int> = mutableMapOf()
                open class Base {
                    open fun mutable(): MutableList<Int> = mutableListOf()
                    protected fun guarded(): MutableSet<Int> = mutableSetOf()
                    private fun hidden(): MutableList<Int> = mutableListOf()
                    val held: Iterable<Int> = listOf()
                    private val secret: MutableList<Int> = mutableListOf()
                }
                class Child : Base() {
                    override fun mutable(): MutableList<Int> = mutableListOf()
                }
                class Box(val rows: MutableList<Int>, plain: MutableList<Int>, private val secret2: MutableList<Int>) {
                    fun get(): List<Int> = rows
                }
                private class Hidden { fun deep(): MutableList<Int> = mutableListOf() }
                interface Shape { val ends: Iterable<Int> }
                typealias Rows = MutableList<Int>
                fun aliased(): Rows = mutableListOf()
                fun qualified(): kotlin.collections.MutableSet<Int> = mutableSetOf()
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                setOf(
                    "K-04 'top: Iterable<Int>'",
                    "K-04 function 'loose' returns 'Collection<Int>'",
                    "K-04 function 'inside' returns 'MutableMap<String, Int>'",
                    "K-04 function 'mutable' returns 'MutableList<Int>'",
                    "K-04 function 'guarded' returns 'MutableSet<Int>'",
                    "K-04 'held: Iterable<Int>' in 'Base'",
                    "K-04 'rows: MutableList<Int>' in 'Box'",
                    "K-04 'ends: Iterable<Int>' in 'Shape'",
                    "K-04 function 'aliased' returns 'Rows'",
                    "K-04 function 'qualified' returns 'kotlin.collections.MutableSet<Int>'",
                ),
            actual = CollectionContractChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-04 catches a mutable collection nested in another type and leaves function types alone`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "core-id",
            path = "Nested.kt",
            content =
                """
                import kotlinx.coroutines.flow.StateFlow

                class Row
                class Note
                class Holder {
                    val rows: StateFlow<MutableList<Row>> = TODO()
                    fun load(): Result<MutableList<Note>> = TODO()
                    fun index(): Map<String, MutableSet<Int>> = TODO()
                    fun plain(): List<Row> = emptyList()
                    fun nested(): List<List<String>> = emptyList()
                    fun block(): (Int) -> MutableList<Int> = { mutableListOf() }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                setOf(
                    "K-04 'rows: StateFlow<MutableList<Row>>' in 'Holder'",
                    "K-04 function 'load' returns 'Result<MutableList<Note>>'",
                    "K-04 function 'index' returns 'Map<String, MutableSet<Int>>'",
                ),
            actual = CollectionContractChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-04 follows a type alias declared in another file`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "core-id",
            path = "Rows.kt",
            content = "package core.id\n\ntypealias Rows = MutableList<Int>\ntypealias Grid = Map<String, Rows>\n",
        )
        writeFixture(
            root = dir,
            module = "core-id",
            path = "Grid.kt",
            content = "package core.id\n\nfun rows(): Rows = mutableListOf()\nfun grid(): Grid = mapOf()\n",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                setOf(
                    "K-04 function 'rows' returns 'Rows'",
                    "K-04 function 'grid' returns 'Grid'",
                ),
            actual = CollectionContractChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-04 keeps a project's own Collection class apart from kotlin collections`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "core-id",
            path = "Collection.kt",
            content = "package model\n\ndata class Collection(val id: Int)\n",
        )
        writeFixture(
            root = dir,
            module = "core-id",
            path = "Grid.kt",
            content = "package model\n\nfun open(id: Int): Collection = Collection(id)\n",
        )
        writeFixture(
            root = dir,
            module = "core-id",
            path = "View.kt",
            content =
                "package other\n\nimport model.Collection\n\nfun open(id: Int): Collection = Collection(id)\n",
        )
        writeFixture(
            root = dir,
            module = "core-id",
            path = "Loose.kt",
            content = "package other\n\nfun loose(): Collection<Int> = listOf()\n",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected = setOf(element = "K-04 function 'loose' returns 'Collection<Int>'"),
            actual = CollectionContractChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-04 catches concrete mutable classes and MutableCollection`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "core-id",
            path = "Concrete.kt",
            content =
                """
                class Row
                class Note
                class Holder {
                    val index: HashMap<Int, Note> = hashMapOf()
                    fun rows(): ArrayList<Row> = arrayListOf()
                    fun set(): HashSet<Int> = hashSetOf()
                    fun linkedMap(): LinkedHashMap<Int, Note> = linkedMapOf()
                    fun ordered(): LinkedHashSet<Int> = linkedSetOf()
                    fun queue(): ArrayDeque<Int> = ArrayDeque()
                    fun loose(): MutableCollection<Int> = mutableListOf()
                    fun iterable(): MutableIterable<Int> = mutableListOf()
                    protected fun guarded(): ArrayList<Int> = arrayListOf()
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                setOf(
                    "K-04 'index: HashMap<Int, Note>' in 'Holder'",
                    "K-04 function 'rows' returns 'ArrayList<Row>'",
                    "K-04 function 'set' returns 'HashSet<Int>'",
                    "K-04 function 'linkedMap' returns 'LinkedHashMap<Int, Note>'",
                    "K-04 function 'ordered' returns 'LinkedHashSet<Int>'",
                    "K-04 function 'queue' returns 'ArrayDeque<Int>'",
                    "K-04 function 'loose' returns 'MutableCollection<Int>'",
                    "K-04 function 'iterable' returns 'MutableIterable<Int>'",
                    "K-04 function 'guarded' returns 'ArrayList<Int>'",
                ),
            actual = CollectionContractChecks.check(files = files).map { it.what }.toSet(),
        )
    }

    @Test
    fun `TS-03 K-04 clean contracts pass`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "core-id",
            path = "Contracts.kt",
            content =
                """
                class Value {
                    fun list(): List<Int> = listOf()
                    fun set(): Set<Int> = setOf()
                    fun map(): Map<String, Int> = mapOf()
                    fun seq(): Sequence<Int> = sequenceOf()
                    fun scalar(): Int = 0
                    fun block(): (Int) -> Int = { it }
                    private fun own(): MutableList<Int> = mutableListOf()
                    val good: List<Int> = listOf()
                    private val ownList: MutableList<Int> = mutableListOf()
                }
                class Box(plain: MutableList<Int>) { fun size(): Int = plain.size }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected = emptySet<String>(),
            actual = CollectionContractChecks.check(files = files).map { it.what }.toSet(),
        )
    }
}
