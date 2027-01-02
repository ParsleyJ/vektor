package knotary.architecture

import com.lemonappdev.konsist.api.KoModifier
import com.lemonappdev.konsist.api.declaration.KoClassDeclaration
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoFunctionDeclaration
import com.lemonappdev.konsist.api.declaration.KoObjectDeclaration
import com.lemonappdev.konsist.api.declaration.KoPropertyDeclaration
import com.lemonappdev.konsist.api.declaration.combined.KoClassAndInterfaceAndObjectDeclaration
import com.lemonappdev.konsist.api.provider.KoConstructorProvider

/** K-13: a `companion object` holds only provably immutable values and named factories. */
internal object CompanionChecks {
    /** A verdict reason that exempts a file starts with a person's approval (`GV-01`). */
    public val approved: Regex = Regex(pattern = "^approved by .+ 20\\d\\d-[01]\\d-[0-3]\\d")

    private val primitives =
        setOf(
            "Byte",
            "Short",
            "Int",
            "Long",
            "Float",
            "Double",
            "Char",
            "Boolean",
            "UByte",
            "UShort",
            "UInt",
            "ULong",
            "String",
            "Unit",
            "Nothing",
        )
    private val readOnlyCollections = setOf("List", "Set", "Map")
    private val readOnlyFactories =
        setOf("listOf", "setOf", "mapOf", "emptyList", "emptySet", "emptyMap", "listOfNotNull")
    private val factoryPrefixes = listOf("from", "parse", "of", "create")
    private val jvmStatic = Regex(pattern = """@(?:[\w.]*\.)?JvmStatic\b""")
    private val lifecycle = Regex(pattern = """@(?:[\w.]*\.)?(?:BeforeAll|AfterAll)\b""")
    private val testSourceSet = Regex(pattern = """(test|androidTest)[A-Z]\w*""")

    internal enum class Kind {
        CLASS,
        OBJECT,
        INTERFACE,
        ENUM,
    }

    internal class Prop(
        val name: String,
        val isVar: Boolean,
        val isConst: Boolean,
        val type: String?,
        val initializer: String,
    )

    internal class Decl(
        val kind: Kind,
        val properties: List<Prop>,
        val names: TypeNames,
        val aliases: Map<String, String>,
    )

    /** The resolution context a check reads: the companion's own vals, the file's names and aliases, the index. */
    private class Env(
        val locals: Map<String, Prop>,
        val names: TypeNames,
        val aliases: Map<String, String>,
        val index: Map<String, Decl>,
    )

    public fun check(files: List<KoFileDeclaration>): List<Offence> {
        val index = declarationIndex(files = files)
        return files.flatMap { file ->
            val names = TypeNames(file = file, declared = index.keys)
            val aliases = file.typeAliases.associate { alias -> alias.name to alias.type.text }
            val path = ScopeHelpers.relPath(file = file)
            file.objects(includeNested = true).filter { obj -> obj.hasCompanionModifier }.flatMap { companion ->
                val locals =
                    companion.properties(includeNested = false).associate { property ->
                        property.name to propOf(property = property)
                    }
                val env = Env(locals = locals, names = names, aliases = aliases, index = index)
                val implements = companion.parents().isNotEmpty()
                val badProperties =
                    companion.properties(includeNested = false).mapNotNull { property ->
                        when {
                            property.isVar -> "K-13 var property '${property.name}'"
                            property.hasModifier(modifier = KoModifier.CONST) -> null
                            implements && property.hasOverrideModifier -> null
                            else -> badValue(property = property, env = env)
                        }
                    }
                val badFunctions =
                    companion
                        .functions(includeNested = false)
                        .filterNot { fn ->
                            isFactory(name = fn.name) || exemptFunction(file = file, companion = companion, fn = fn)
                        }.map { fn -> "K-13 non-factory function ${fn.name}" }
                val badNested =
                    companion
                        .classesAndInterfacesAndObjects(includeNested = false)
                        .map { nested -> "K-13 nested declaration ${nested.name}" }
                val badInit = companion.initBlocks.map { "K-13 initialization block" }
                (badProperties + badFunctions + badNested + badInit).map { what -> Offence(path = path, what = what) }
            }
        }
    }

    private fun propOf(property: KoPropertyDeclaration): Prop =
        Prop(
            name = property.name,
            isVar = property.isVar,
            isConst = property.hasModifier(modifier = KoModifier.CONST),
            type = property.type?.text,
            initializer = CompanionText.initializerOf(text = property.text),
        )

    /**
     * A factory name ends with its prefix or continues with a capital: `fromJson`, `of`; not `offset`, `offer`,
     * `parser`.
     */
    private fun isFactory(name: String): Boolean =
        factoryPrefixes.any { prefix ->
            name == prefix || (name.startsWith(prefix = prefix) && name[prefix.length].isUpperCase())
        }

    /**
     * Exemptions: an `override` member of a companion that implements an interface or class, and a `@JvmStatic`
     * `@BeforeAll`/`@AfterAll` hook in a test source set.
     */
    private fun exemptFunction(
        file: KoFileDeclaration,
        companion: KoObjectDeclaration,
        fn: KoFunctionDeclaration,
    ): Boolean {
        if (companion.parents().isNotEmpty() && fn.hasOverrideModifier) {
            return true
        }
        if (!isTestSourceSet(file = file)) {
            return false
        }
        val text = Blank.strip(source = fn.text)
        return jvmStatic.containsMatchIn(input = text) && lifecycle.containsMatchIn(input = text)
    }

    /** The source set of [file] is a test one, read from its path so an external scan needs no modules file. */
    private fun isTestSourceSet(file: KoFileDeclaration): Boolean {
        val set = ScopeHelpers.sourceSet(file = file)
        return set == "test" || set.endsWith(suffix = "Test") || testSourceSet.matches(input = set)
    }

    /** A `val` whose type is not provably immutable, with the type as written or as its initializer shows it. */
    private fun badValue(
        property: KoPropertyDeclaration,
        env: Env,
    ): String? {
        val written = property.type?.text
        val immutable =
            if (written != null) {
                immutableType(type = written, env = env, visited = emptySet())
            } else {
                immutableExpression(
                    expr = CompanionText.initializerOf(text = property.text),
                    env = env,
                    visited = emptySet(),
                )
            }
        return if (immutable) {
            null
        } else {
            "K-13 property '${property.name}' holds " +
                (written?.let { type -> "'$type'" } ?: "an inferred type") + ", not provably immutable"
        }
    }

    /**
     * Every class, object, interface and enum of the scanned files, with its properties and its file's name
     * resolver.
     */
    private fun declarationIndex(files: List<KoFileDeclaration>): Map<String, Decl> {
        val declared =
            files
                .flatMap { file ->
                    file.classesAndInterfacesAndObjects(includeNested = true).mapNotNull { it.fullyQualifiedName } +
                        file.typeAliases.mapNotNull { alias -> alias.fullyQualifiedName }
                }.toSet()
        val index = mutableMapOf<String, Decl>()
        for (file in files) {
            val names = TypeNames(file = file, declared = declared)
            val aliases = file.typeAliases.associate { alias -> alias.name to alias.type.text }
            for (declaration in file.classesAndInterfacesAndObjects(includeNested = true)) {
                val fullName = declaration.fullyQualifiedName ?: continue
                val kind =
                    when {
                        (declaration as? KoClassDeclaration)?.hasEnumModifier == true -> Kind.ENUM
                        declaration is KoObjectDeclaration -> Kind.OBJECT
                        declaration is KoClassDeclaration -> Kind.CLASS
                        else -> Kind.INTERFACE
                    }
                val properties =
                    declaration.properties(includeNested = false).map { property -> propOf(property = property) } +
                        constructorProperties(declaration = declaration)
                index[fullName] = Decl(kind = kind, properties = properties, names = names, aliases = aliases)
            }
        }
        return index
    }

    private fun constructorProperties(declaration: KoClassAndInterfaceAndObjectDeclaration): List<Prop> =
        (declaration as? KoConstructorProvider)?.constructors.orEmpty().flatMap { constructor ->
            constructor.parameters
                .filter { parameter -> parameter.isVal || parameter.isVar }
                .map { parameter ->
                    Prop(
                        name = parameter.name,
                        isVar = parameter.isVar,
                        isConst = false,
                        type = parameter.type.text,
                        initializer = "",
                    )
                }
        }

    /** Whether the written [type] is provably immutable, resolved through the [env]. */
    private fun immutableType(
        type: String,
        env: Env,
        visited: Set<String>,
    ): Boolean {
        val (head, rawArgs) = CompanionText.splitType(text = type)
        val args =
            rawArgs.map { arg ->
                arg
                    .trim()
                    .removePrefix(
                        prefix = "out ",
                    ).removePrefix(prefix = "in ")
                    .trim()
                    .removeSuffix(suffix = "?")
                    .trim()
            }
        if (args.any { arg -> arg.isEmpty() || arg == "*" }) {
            return false
        }
        val resolved = resolveWord(word = head, env = env)
        val simple = resolved.substringAfterLast(delimiter = '.')
        return when {
            simple in primitives && (resolved == simple || resolved.startsWith(prefix = "kotlin.")) -> true

            resolved == "Regex" || resolved == "kotlin.text.Regex" -> true

            resolved == "kotlin.time.Duration" -> true

            isReadOnlyCollection(resolved = resolved, simple = simple) ->
                args.all { arg ->
                    immutableType(type = arg, env = env, visited = visited)
                }

            resolved.startsWith(prefix = "kotlinx.collections.immutable.") ->
                args.all { arg ->
                    immutableType(type = arg, env = env, visited = visited)
                }

            else -> immutableDeclaration(resolved = resolved, env = env, visited = visited)
        }
    }

    /** Whether [resolved] names a read-only `kotlin.collections` type whose simple name is [simple]. */
    private fun isReadOnlyCollection(
        resolved: String,
        simple: String,
    ): Boolean =
        simple in readOnlyCollections &&
            (resolved == simple || resolved.startsWith(prefix = "kotlin.collections."))

    /**
     * Whether the initializer [expr] shows a provably immutable type: a literal, a read-only factory, a reference to
     * an enum entry, an object or a companion member, a sum of immutable values, or a project type.
     */
    private fun immutableExpression(
        expr: String,
        env: Env,
        visited: Set<String>,
    ): Boolean {
        val text = expr.trim()
        if (text.isEmpty()) {
            return false
        }
        val infixParts = CompanionText.splitInfix(text = text)
        if (infixParts.size > 1) {
            return immutableAllParts(parts = infixParts, env = env, visited = visited)
        }
        val sumParts = CompanionText.splitTopLevelOn(text = text, operator = '+')
        if (sumParts.size > 1) {
            return immutableAllParts(parts = sumParts, env = env, visited = visited)
        }
        return immutableSingle(text = text, env = env, visited = visited)
    }

    /** Whether every part of a top-level split of an initializer is itself provably immutable. */
    private fun immutableAllParts(
        parts: List<String>,
        env: Env,
        visited: Set<String>,
    ): Boolean =
        parts.all { part ->
            immutableExpression(expr = part, env = env, visited = visited)
        }

    /** Whether one unsplit initializer text shows a provably immutable type. */
    private fun immutableSingle(
        text: String,
        env: Env,
        visited: Set<String>,
    ): Boolean {
        if (immutableLiteral(text = text)) {
            return true
        }
        if (CompanionText.isQualifiedName(text = text)) {
            return immutableReference(text = text, env = env, visited = visited)
        }
        return immutableCall(text = text, env = env, visited = visited)
    }

    /** Whether [text] is a string, char, number, boolean or null literal, or an immutable numeric extension. */
    private fun immutableLiteral(text: String): Boolean {
        if (text.startsWith(prefix = "\"") || text.startsWith(prefix = "'")) {
            return true
        }
        if (CompanionText.isNumberLiteral(text = text)) {
            return true
        }
        if (text == "true" || text == "false" || text == "null") {
            return true
        }
        return CompanionText.isImmutableNumericExtension(text = text)
    }

    /** Whether the call [text] starts with shows a provably immutable type. */
    private fun immutableCall(
        text: String,
        env: Env,
        visited: Set<String>,
    ): Boolean {
        val call = CompanionText.leadingCall(text = text) ?: return false
        val resolved = resolveWord(word = call.first, env = env)
        val simple = resolved.substringAfterLast(delimiter = '.')
        return when {
            resolved == "Regex" || resolved == "kotlin.text.Regex" -> true

            isReadOnlyFactory(resolved = resolved, simple = simple) ->
                immutableArguments(
                    text = call.second,
                    env = env,
                    visited = visited,
                )

            resolved.startsWith(prefix = "kotlinx.collections.immutable.") ->
                immutableArguments(
                    text = call.second,
                    env = env,
                    visited = visited,
                )

            else -> immutableDeclaration(resolved = resolved, env = env, visited = visited)
        }
    }

    /** Whether [resolved] names a read-only `kotlin.collections` factory whose simple name is [simple]. */
    private fun isReadOnlyFactory(
        resolved: String,
        simple: String,
    ): Boolean =
        simple in readOnlyFactories &&
            (resolved == simple || resolved.startsWith(prefix = "kotlin.collections."))

    private fun immutableArguments(
        text: String,
        env: Env,
        visited: Set<String>,
    ): Boolean =
        CompanionText.splitTopLevel(text = text).all { arg ->
            immutableExpression(
                expr = CompanionText.stripNamedArgument(text = arg),
                env = env,
                visited = visited,
            )
        }

    /**
     * A plain name or qualified reference: a val of the same companion, an enum entry, an object or its member, or a
     * class companion's member.
     */
    private fun immutableReference(
        text: String,
        env: Env,
        visited: Set<String>,
    ): Boolean {
        val segments = text.split('.')
        if (segments.size == 1) {
            val local = env.locals[segments[0]]
            if (local != null) {
                val key = "local:${segments[0]}"
                if (key in visited) {
                    return false
                }
                return immutableLocal(
                    prop = local,
                    env = env,
                    visited = visited + key,
                )
            }
            val resolved = resolveWord(word = text, env = env)
            return resolved in env.index && immutableDeclaration(resolved = resolved, env = env, visited = visited)
        }
        val owner = resolveWord(word = segments[0], env = env)
        val declaration = env.index[owner]
        if (declaration == null) {
            val whole = resolveWord(word = text, env = env)
            return whole in env.index && immutableDeclaration(resolved = whole, env = env, visited = visited)
        }
        if (segments.size > 2) {
            return false
        }
        val member = segments[1]
        return when (declaration.kind) {
            Kind.ENUM -> true

            Kind.OBJECT ->
                memberImmutable(
                    declaration = declaration,
                    member = member,
                    env = env,
                    visited = visited + owner,
                )

            Kind.CLASS, Kind.INTERFACE -> {
                val companion = env.index["$owner.Companion"] ?: return false
                memberImmutable(declaration = companion, member = member, env = env, visited = visited + owner)
            }
        }
    }

    /** The member [member] of [declaration] (an object or a companion), when its value is provably immutable. */
    private fun memberImmutable(
        declaration: Decl,
        member: String,
        env: Env,
        visited: Set<String>,
    ): Boolean {
        val prop = declaration.properties.firstOrNull { candidate -> candidate.name == member } ?: return false
        return immutableProperty(prop = prop, declaration = declaration, env = env, visited = visited)
    }

    private fun immutableLocal(
        prop: Prop,
        env: Env,
        visited: Set<String>,
    ): Boolean =
        when {
            prop.isVar -> false

            prop.isConst -> true

            prop.type != null ->
                immutableType(
                    type = prop.type,
                    env = env,
                    visited = visited,
                )

            else ->
                immutableExpression(
                    expr = prop.initializer,
                    env = env,
                    visited = visited,
                )
        }

    /**
     * A project type is provably immutable when it is an enum, or a class or object whose properties all are; a type
     * already being checked counts as immutable, so a recursive val-only tree passes while any `var` still fails.
     */
    private fun immutableDeclaration(
        resolved: String,
        env: Env,
        visited: Set<String>,
    ): Boolean {
        val target = env.index[resolved] ?: return false
        if (resolved in visited) {
            return true
        }
        return when (target.kind) {
            Kind.ENUM -> true

            Kind.INTERFACE -> false

            Kind.CLASS, Kind.OBJECT ->
                target.properties.all { prop ->
                    immutableProperty(prop = prop, declaration = target, env = env, visited = visited + resolved)
                }
        }
    }

    private fun immutableProperty(
        prop: Prop,
        declaration: Decl,
        env: Env,
        visited: Set<String>,
    ): Boolean {
        val propertyEnv =
            Env(
                locals = emptyMap(),
                names = declaration.names,
                aliases = declaration.aliases,
                index = env.index,
            )
        return when {
            prop.isVar -> false

            prop.isConst -> true

            prop.type != null ->
                immutableType(
                    type = prop.type,
                    env = propertyEnv,
                    visited = visited,
                )

            else ->
                immutableExpression(
                    expr = prop.initializer,
                    env = propertyEnv,
                    visited = visited,
                )
        }
    }

    private fun resolveWord(
        word: String,
        env: Env,
    ): String {
        val seen = mutableSetOf<String>()
        var current = CompanionText.firstWord(text = word)
        while (seen.add(element = current)) {
            val target =
                env.aliases[current.substringAfterLast(delimiter = '.')]
                    ?: return env.names.resolve(word = current)
            current = CompanionText.firstWord(text = target)
        }
        return env.names.resolve(word = current)
    }
}
