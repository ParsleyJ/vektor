package knotary.architecture

import com.lemonappdev.konsist.api.declaration.KoFileDeclaration

private val WORD = Regex(pattern = """[A-Za-z_][\w.]*""")
private val ONLY_NAMED = Regex(pattern = """\b(Comparator|KClass|(Providable)?CompositionLocal)<[^>]*>""")
private val FUNCTION = Regex(pattern = """([\w.]+(<[^()]*>)?\.)?\(.*""", option = RegexOption.DOT_MATCHES_ALL)

/** The type names written in [type], without function types or the type arguments of types that don't hold a value. */
internal fun typeWords(type: String): List<String> {
    val named =
        type
            .replace(regex = ONLY_NAMED, replacement = "")
            .replace(regex = FUNCTION, replacement = "")
    return WORD.findAll(input = named).map { it.value }.toList()
}

/** Kotlin's own way to find a class by its short name: imports, then the file, then the package. */
internal class TypeNames(
    file: KoFileDeclaration,
    private val declared: Set<String>,
) {
    private val imports =
        file.imports.associate {
            (it.alias?.name ?: it.name.substringAfterLast(delimiter = ".")) to
                it.name
        }
    private val packageName = file.packagee?.name.orEmpty()
    private val ownClasses =
        file
            .classesAndInterfacesAndObjects(
                includeNested = true,
            ).associate { it.name to it.fullyQualifiedName.orEmpty() }

    /** The full name, or the word itself for what Kotlin imports by default. */
    public fun resolve(word: String): String {
        val first = word.substringBefore(delimiter = '.')
        val inPackage = "$packageName.$first"
        val found =
            when {
                word in declared -> return word
                first in imports -> imports.getValue(key = first)
                first in ownClasses -> ownClasses.getValue(key = first)
                inPackage in declared -> inPackage
                else -> first
            }
        return found + word.removePrefix(prefix = first)
    }
}

/**
 * The declared names and type aliases of every scanned file, collected once and shared by the checks that read
 * written types (K-04, K-13).
 */
internal class TypeScope(
    files: List<KoFileDeclaration>,
) {
    private val declared: Set<String> =
        files
            .flatMap { file ->
                file.classesAndInterfacesAndObjects(includeNested = true).mapNotNull { it.fullyQualifiedName } +
                    file.typeAliases.mapNotNull { it.fullyQualifiedName }
            }.toSet()

    private val names: Map<KoFileDeclaration, TypeNames> =
        files.associateWith { TypeNames(file = it, declared = declared) }

    private val aliases: Map<String, Alias> =
        files
            .flatMap { file ->
                file.typeAliases.mapNotNull { alias ->
                    alias.fullyQualifiedName?.let { it to Alias(file = file, text = alias.type.text) }
                }
            }.toMap()

    public fun namesIn(file: KoFileDeclaration): TypeNames = names[file] ?: TypeNames(file = file, declared = declared)

    /** Resolves a written name and follows type aliases, including an alias used as a qualifier. */
    public fun candidates(
        word: String,
        file: KoFileDeclaration,
    ): Set<String> {
        val first = word.substringBefore(delimiter = '.')
        val suffix = word.removePrefix(prefix = first)
        val resolved = namesIn(file = file).resolve(word = first)
        val targets = typesOf(type = first, file = file)
        return (targets + resolved).map { it + suffix }.toSet() + namesIn(file = file).resolve(word = word)
    }

    /** Every type name written in [type] in [file], with type aliases followed and function types left out. */
    public fun typesOf(
        type: String,
        file: KoFileDeclaration,
    ): Set<String> {
        val found = mutableSetOf<String>()
        typeWords(type = type).forEach { word -> expand(word = word, file = file, into = found) }
        return found
    }

    /** Each type alias by its full name, with the type names that its target writes, aliases followed. */
    public fun aliasTypes(): Map<String, Set<String>> =
        aliases.mapValues { (_, alias) -> typesOf(type = alias.text, file = alias.file) }

    private fun expand(
        word: String,
        file: KoFileDeclaration,
        into: MutableSet<String>,
    ) {
        val resolved = namesIn(file = file).resolve(word = word)
        if (!into.add(element = resolved)) {
            return
        }
        val alias = aliases[resolved] ?: return
        typeWords(type = alias.text).forEach { inner -> expand(word = inner, file = alias.file, into = into) }
    }

    private class Alias(
        val file: KoFileDeclaration,
        val text: String,
    )
}
