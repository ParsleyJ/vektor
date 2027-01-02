package knotary.architecture

import com.lemonappdev.konsist.api.declaration.KoClassDeclaration
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoObjectDeclaration
import com.lemonappdev.konsist.api.declaration.KoPropertyDeclaration
import com.lemonappdev.konsist.api.declaration.combined.KoClassAndInterfaceAndObjectDeclaration

/** What a class, object or file keeps under [name]: mutable itself, or of the classes in [types]. */
internal data class Kept(
    val name: String,
    val isMutable: Boolean,
    val types: Set<String>,
)

/** Core (ST-01). The rule says what is left to a reviewer. */
internal object MutableStateChecks {
    private val word = Regex(pattern = """[A-Za-z_][\w.]*""")
    private val composeState =
        """androidx\.compose\.runtime\.([\w.]+\.)?(mutable\w+Of|Mutable\w+|toMutable\w+|SnapshotState\w+)""".toRegex()
    private val arrayType =
        Regex(pattern = """(?i)(kotlin\.)?(u?byte|u?short|u?int|u?long|float|double|char|boolean)?array(of)?""")
    private val mutableType =
        listOf(
            """(kotlin\.collections\.)?(Mutable(List|Map|Set|Collection)|Array(List|Deque)|(Linked)?Hash(Map|Set))""",
            """(kotlin\.text\.)?String(Builder|Buffer)|ThreadLocal(\.\w+)?""",
            """(kotlin\.collections\.)?(mutable(List|Map|Set)|arrayList|(hash|linked)(Map|Set))Of""",
            """to(Mutable(List|Map|Set)|HashSet|Sorted(Map|Set))""",
            """java\.util\.([\w.]+\.)?\w*(List|Map|Set|Deque|Queue|Stack|Vector)""",
            """(java\.util\.concurrent\.atomic|kotlin\.concurrent\.atomics)\.\w+""",
            """kotlinx\.atomicfu\.\w+|androidx\.collection\.(Mutable\w+|mutable\w+Of)""",
            """kotlinx\.coroutines\.(flow\.Mutable\w+|channels\.Channel)""",
            composeState.pattern,
        ).joinToString(separator = "|").toRegex()

    private val collectionOf = Regex(pattern = """(listOf|setOf|mapOf|arrayOf|List|Array)\b""")
    private val copied = Regex(pattern = """\.((to|as)(?!Reversed)[A-Z]\w*)\([^)]*\)$""")
    private val objectWithVar = Regex(pattern = """^object\b[^{]*\{[^{}]*\bvar\s""")
    private val lazily = Regex(pattern = """^lazy\s*(\([^)]*\))?\s*\{""")
    private val delegated = Regex(pattern = """\bby\s+(.*)$""", option = RegexOption.DOT_MATCHES_ALL)
    private val called = Regex(pattern = """([A-Za-z_][\w.]*)(<[^()]*>)?\(""")
    private val registration = Regex(pattern = """\b(single|scoped|factory)(Of)?\s*(<[^{(]*>)?\s*[({]""")
    private val remembering = Regex(pattern = """\bremember\w*\s*(<[^{(]*>)?\s*[({]""")
    private val viewModelName = Regex(pattern = """\b\w*ViewModel\b""")
    private val flowBuilder = Regex(pattern = """\bflow\s*(<[^{(]*>)?\s*\{""")
    private val inbound = setOf(Zone.IN_FACADE, Zone.IN_PRESENTATION, Zone.IN_OTHER)
    private val ownerNames = listOf("Repository", "DataSource", "Cache", "Pool", "Engine")

    /** Mutable properties of companion objects, including properties holding project-defined mutable classes. */
    public fun mutableCompanionFields(files: List<KoFileDeclaration>): Map<KoObjectDeclaration, Set<String>> {
        val scope = TypeScope(files = files)
        val classes = files.flatMap { it.classesAndInterfacesAndObjects(includeNested = true) }
        val kept =
            classes.associateWith { keptBy(declaration = it, names = scope.namesIn(file = it.containingFile)) }
        val working = workingClasses(kept = kept)
        val mutableAliases = mutableAliases(aliases = scope.aliasTypes(), working = working)
        val companions = classes.filterIsInstance<KoObjectDeclaration>().filter { it.hasCompanionModifier }
        return companions.associateWith { companion ->
            companion
                .properties(includeNested = false)
                .mapNotNull {
                    kept(
                        property = it,
                        names = scope.namesIn(file = companion.containingFile),
                        includeGetter = true,
                    )
                }.filter {
                    isWorking(kept = it, working = working + mutableAliases) ||
                        it.types.any { type -> arrayType.matches(input = type) }
                }.map { it.name }
                .toSet()
        }
    }

    private fun mutableAliases(
        aliases: Map<String, Set<String>>,
        working: Set<String>,
    ): Set<String> {
        var mutable = emptySet<String>()
        do {
            val before = mutable
            mutable =
                aliases
                    .filterValues { types ->
                        types.any {
                            it in working || it in before || mutableType.matches(input = it) ||
                                arrayType.matches(input = it)
                        }
                    }.keys
        } while (mutable != before)
        return mutable
    }

    public fun check(files: List<KoFileDeclaration>): List<Offence> {
        val scope = TypeScope(files = files)
        val classes = files.flatMap { it.classesAndInterfacesAndObjects(includeNested = true) }
        val kept =
            classes.associateWith { keptBy(declaration = it, names = scope.namesIn(file = it.containingFile)) }
        val working = workingClasses(kept = kept)
        val mayLast = classes.filter { isNamedOwner(declaration = it) || isSession(declaration = it) }
        val mayRegister = mayLast.mapNotNull { it.fullyQualifiedName }.toSet()
        val unowned = workingClasses(kept = kept - mayLast.toSet())

        return files
            .filter {
                ScopeHelpers
                    .classifyFile(
                        file = it,
                    )?.tier !in setOf(null, Tier.SAMPLE)
            }.flatMap { file ->
                val names = scope.namesIn(file = file)
                val found =
                    file.classesAndInterfacesAndObjects(includeNested = true).flatMap { cls ->
                        val held = kept.getValue(key = cls).filter { isWorking(kept = it, working = working) }
                        val ownerless = held.filter { isWorking(kept = it, working = unowned) }
                        offencesOf(
                            declaration = cls,
                            held = held.map { it.name },
                            ownerless = ownerless.map { it.name },
                        )
                    } +
                        file
                            .properties(includeNested = false)
                            .mapNotNull { kept(property = it, names = names) }
                            .filter { isWorking(kept = it, working = working) }
                            .map { "top-level '${it.name}' is mutable state that lasts" } +
                        registered(file = file, names = names)
                            .filter { it in working && it !in mayRegister }
                            .map { it.substringAfterLast(delimiter = '.') }
                            .map { "DI keeps '$it', which has mutable state and no named owner" } +
                        remembered(file = file, names = names)
                            .filter { mutableType.matches(input = it) || it in unowned }
                            .map { it.substringAfterLast(delimiter = '.') }
                            .map { "'$it' is state that a root module or :app remembers" } +
                        namedViewModels(file = file)
                found.map { Offence(path = ScopeHelpers.relPath(file = file), what = "ST-01 $it") }
            }
    }

    private fun offencesOf(
        declaration: KoClassAndInterfaceAndObjectDeclaration,
        held: List<String>,
        ownerless: List<String>,
    ): List<String> =
        when {
            held.isEmpty() -> {
                emptyList()
            }

            zoneOf(declaration = declaration) == Zone.DOMAIN && livesForOneCollection(declaration = declaration) -> {
                emptyList()
            }

            zoneOf(declaration = declaration) == Zone.DOMAIN -> {
                held.map { "'$it' is mutable state in :domain" }
            }

            isNamedOwner(declaration = declaration) -> {
                emptyList()
            }

            declaration is KoObjectDeclaration -> {
                listOf(
                    element = "object '${declaration.name}' keeps mutable state: $held",
                )
            }

            (declaration as? KoClassDeclaration)?.hasEnumModifier == true -> {
                listOf(element = "enum class '${declaration.name}' keeps mutable state: $held")
            }

            isSession(declaration = declaration) -> {
                emptyList()
            }

            ScopeHelpers.isPublic(
                declaration = declaration,
            ) -> {
                listOf(element = "public '${declaration.name}' keeps mutable state: $held")
            }

            ScopeHelpers.isAssembly(file = declaration.containingFile) && ownerless.isNotEmpty() -> {
                listOf(element = "'${declaration.name}' keeps mutable state in a root module or :app: $ownerless")
            }

            else -> {
                emptyList()
            }
        }

    /** A flat UI kit (LB-04) has no `:out-*`, so its named owners live in the module itself. */
    private fun isNamedOwner(declaration: KoClassAndInterfaceAndObjectDeclaration): Boolean {
        val isHome =
            zoneOf(declaration = declaration) == Zone.OUTBOUND ||
                ScopeHelpers.isFlatUiKit(file = declaration.containingFile)
        return isHome && ownerNames.any { declaration.name.endsWith(suffix = it) }
    }

    /** Rule 3: a private class of `:domain` whose every instance its file builds inside `flow { }`. */
    private fun livesForOneCollection(declaration: KoClassAndInterfaceAndObjectDeclaration): Boolean {
        val text = declaration.containingFile.text
        val code = Blank.strip(source = text)
        val own = text.indexOf(string = declaration.text).let { it..it + declaration.text.length }
        val flows =
            flowBuilder.findAll(input = code).map { it.range.first..endOfCall(code = code, start = it.range.first) }
        val built = Regex(pattern = """\b${declaration.name}\s*(<[^()]*>)?\(""").findAll(input = code)
        val outside = built.map { it.range.first }.filter { it !in own }.toList()
        return ScopeHelpers.isPrivate(declaration = declaration) && outside.isNotEmpty() &&
            outside.all { at -> flows.any { at in it } }
    }

    private fun isSession(declaration: KoClassAndInterfaceAndObjectDeclaration): Boolean =
        zoneOf(declaration = declaration) in inbound || ScopeHelpers.isFlatUiKit(file = declaration.containingFile)

    private fun zoneOf(declaration: KoClassAndInterfaceAndObjectDeclaration): Zone? =
        ScopeHelpers.classifyFile(file = declaration.containingFile)?.zone

    private fun isWorking(
        kept: Kept,
        working: Set<String>,
    ): Boolean = kept.isMutable || kept.types.any { it in working }

    /** A class that keeps a working class is one too, however long the chain. */
    private fun workingClasses(kept: Map<KoClassAndInterfaceAndObjectDeclaration, List<Kept>>): Set<String> {
        var working = emptySet<String>()
        do {
            val before = working
            working =
                kept
                    .filterValues { all -> all.any { isWorking(kept = it, working = before) } }
                    .keys
                    .mapNotNull { it.fullyQualifiedName }
                    .toSet()
        } while (working != before)
        return working
    }

    private fun keptBy(
        declaration: KoClassAndInterfaceAndObjectDeclaration,
        names: TypeNames,
    ): List<Kept> {
        val parents =
            declaration.parents().map { names.resolve(word = it.name.substringBefore(delimiter = '<')) }.toSet()
        return declaration.properties(includeNested = false).mapNotNull { kept(property = it, names = names) } +
            Kept(name = "its superclass", isMutable = parents.any { mutableType.matches(input = it) }, types = parents)
    }

    private fun kept(
        property: KoPropertyDeclaration,
        names: TypeNames,
        includeGetter: Boolean = false,
    ): Kept? {
        val value = property.value ?: delegated.find(input = property.text)?.groupValues?.last()
        return if (property.hasGetter && value == null && !includeGetter) {
            null
        } else {
            val type = property.type?.text
            val words =
                when {
                    type == null -> builtBy(value = value.orEmpty())
                    else -> typeWords(type = type)
                }
            val types = words.map { names.resolve(word = it) }.toSet()
            Kept(
                name = property.name,
                isMutable =
                    property.isVar || types.any { mutableType.matches(input = it) } ||
                        objectWithVar.containsMatchIn(input = value.orEmpty()),
                types = types,
            )
        }
    }

    /** The classes in a value without a written type: a constructor or factory names them, another call does not. */
    private fun builtBy(value: String): List<String> {
        val made = value.replace(regex = lazily, replacement = "").trim()
        val first = word.matchAt(input = made, index = 0)?.value.orEmpty()
        val copy = copied.find(input = made.trimEnd('}', ' ', '\n'))
        return when {
            copy != null -> listOf(element = copy.groupValues[1])
            collectionOf.matches(input = first) -> called.findAll(input = made).map { it.groupValues[1] }.toList()
            else -> listOf(element = first)
        }
    }

    /** Every class that a Koin registration names. */
    private fun registered(
        file: KoFileDeclaration,
        names: TypeNames,
    ): List<String> {
        if (file.imports.none { it.name.startsWith(prefix = "org.koin.") }) {
            return emptyList()
        }
        val code = Blank.strip(source = file.text)
        return registration.findAll(input = code).toList().flatMap { match ->
            val body =
                code.substring(
                    startIndex = match.range.first,
                    endIndex = endOfCall(code = code, start = match.range.first),
                )
            word.findAll(input = body).map { names.resolve(word = it.value) }.toSet()
        }
    }

    /** What Compose's `remember` functions build and then keep, in a root module or in `:app`. */
    private fun remembered(
        file: KoFileDeclaration,
        names: TypeNames,
    ): List<String> {
        if (!ScopeHelpers.isAssembly(file = file) || ScopeHelpers.isFlatUiKit(file = file)) {
            return emptyList()
        }
        val code = Blank.strip(source = file.text)
        return remembering.findAll(input = code).toList().flatMap { match ->
            val call =
                code.substring(
                    startIndex = match.range.first,
                    endIndex = endOfCall(code = code, start = match.range.first),
                )
            val anywhere =
                word
                    .findAll(input = call)
                    .flatMap { listOf(it.value, it.value.substringAfterLast(delimiter = '.')) }
                    .map { names.resolve(word = it) }
                    .filter { composeState.matches(input = it) }
            (builtBy(value = lastStatement(call = call)).map { names.resolve(word = it) } + anywhere).distinct()
        }
    }

    /** Every name in `:app` and its launchers that ends in `ViewModel`. */
    private fun namedViewModels(file: KoFileDeclaration): List<String> {
        val module = ScopeHelpers.classifyFile(file = file)
        if (module == null || module.tier != Tier.APP) {
            return emptyList()
        }
        val code = Blank.strip(source = file.text)
        return viewModelName
            .findAll(input = code)
            .map {
                val line = Blank.lineOf(source = code, offset = it.range.first)
                "${module.path} names '${it.value}' at line $line; " +
                    "a feature's <Name>Destination holds its ViewModel (cookbook: AndroidX ViewModels and Destinations)"
            }.toList()
    }

    /** Of the last block in [call]: the value that the block returns. A line that begins with a dot isn't a new one. */
    private fun lastStatement(call: String): String {
        val end = call.lastIndexOf(char = '}')
        var depth = 0
        for (i in end - 1 downTo 0) {
            val rest = call.substring(startIndex = i + 1, endIndex = end).trim()
            when (call[i]) {
                ')', '}' -> {
                    depth += 1
                }

                '(', '{' -> {
                    depth -= 1
                }
            }
            val isNewLine = depth == 0 && call[i] in "\n;" && rest.isNotEmpty() && rest.first() !in ".?:"
            if (depth < 0 || isNewLine) {
                return rest
            }
        }
        return ""
    }

    /** Behind the last closing bracket of `single<…>(…) { … }`. */
    private fun endOfCall(
        code: String,
        start: Int,
    ): Int {
        var depth = 0
        for (i in start until code.length) {
            when (code[i]) {
                '(', '{' -> {
                    depth += 1
                }

                ')', '}' -> {
                    depth -= 1
                    val next = code.substring(startIndex = i + 1).trimStart(' ').firstOrNull()
                    if (depth == 0 && next != '{') {
                        return i + 1
                    }
                }
            }
        }
        return code.length
    }
}
