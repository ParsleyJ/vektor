package knotary.architecture

import com.lemonappdev.konsist.api.KoModifier
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoFunctionDeclaration
import com.lemonappdev.konsist.api.declaration.combined.KoClassAndInterfaceAndObjectDeclaration

/** LP-08 scan for command constructors in inbound adapters. */
internal object DomainLogicCommands {
    /** Finds construction of subtypes of sealed domain types accepted by use cases or facades. */
    public fun check(files: List<KoFileDeclaration>): List<Offence> {
        val declarations =
            files.filterNot { ScopeHelpers.isTestFile(file = it) }.flatMap { file ->
                file
                    .classesAndInterfacesAndObjects(includeNested = true, includeLocal = false)
                    .mapNotNull { declaration ->
                        val name = declaration.fullyQualifiedName ?: return@mapNotNull null
                        TypeFacts(name = name, file = file, declaration = declaration)
                    }
            }
        val sealedTypes =
            declarations
                .filter { type ->
                    DomainLogicText.isDomainFile(file = type.file) &&
                        type.declaration.hasModifier(modifier = KoModifier.SEALED)
                }.map { it.name }
                .toSet()
        if (sealedTypes.isEmpty()) {
            return emptyList()
        }
        val roots = commandRoots(files = files, sealedTypes = sealedTypes)
        val commands = subtypesOf(roots = roots, declarations = declarations)
        if (commands.isEmpty()) {
            return emptyList()
        }
        val scope = TypeScope(files = files)
        return files.filter { DomainLogicText.isInbound(file = it) }.flatMap { file ->
            checkIn(file = file, commands = commands, scope = scope, files = files)
        }
    }

    private fun commandRoots(
        files: List<KoFileDeclaration>,
        sealedTypes: Set<String>,
    ): Set<String> {
        val scope = TypeScope(files = files)
        return files
            .filterNot { ScopeHelpers.isTestFile(file = it) }
            .flatMap { file ->
                commandFunctions(file = file).flatMap { function ->
                    val parameters =
                        function.parameters.flatMap { parameter ->
                            scope.typesOf(type = parameter.type.text, file = file).filter { it in sealedTypes }
                        }
                    val words = function.parameters.flatMap { typeWords(type = it.type.text) }.toSet()
                    val bounds =
                        function.typeParameters.filter { it.name in words }.flatMap { parameter ->
                            parameter.upperBounds.flatMap { bound ->
                                scope.typesOf(type = bound.text, file = file).filter { it in sealedTypes }
                            }
                        }
                    parameters + bounds
                }
            }.toSet()
    }

    private fun commandFunctions(file: KoFileDeclaration): List<KoFunctionDeclaration> {
        val functions = file.functions(includeNested = true, includeLocal = false)
        val info = ScopeHelpers.classifyFile(file = file)
        return when {
            info?.zone == Zone.DOMAIN -> functions.filter { it.name == "invoke" && it.hasOperatorModifier }

            info?.zone == Zone.IN_FACADE ->
                functions.filter { function ->
                    val owner = function.containingDeclaration
                    !function.hasPrivateModifier &&
                        owner is KoClassAndInterfaceAndObjectDeclaration &&
                        owner.name.endsWith(suffix = "Facade")
                }

            else -> emptyList()
        }
    }

    private fun subtypesOf(
        roots: Set<String>,
        declarations: List<TypeFacts>,
    ): Set<String> {
        if (roots.isEmpty()) {
            return emptySet()
        }
        val knownTypes = declarations.map { it.name }.toSet()
        val scope = TypeScope(files = declarations.map { it.file }.distinct())
        val parents =
            declarations.associate { type ->
                val resolved =
                    type.declaration
                        .parents()
                        .mapNotNull { parent ->
                            val word = parent.name.substringBefore(delimiter = '<').trim()
                            scope.candidates(word = word, file = type.file).firstOrNull { it in knownTypes }
                        }.toSet()
                type.name to resolved
            }
        val commands = mutableSetOf<String>()
        var frontier = roots
        while (frontier.isNotEmpty()) {
            val next =
                parents
                    .filter { (type, supertypes) ->
                        type !in roots && type !in commands && supertypes.any { it in frontier }
                    }.keys
            if (next.isEmpty()) {
                break
            }
            commands += next
            frontier = next
        }
        return commands
    }

    private fun checkIn(
        file: KoFileDeclaration,
        commands: Set<String>,
        scope: TypeScope,
        files: List<KoFileDeclaration>,
    ): List<Offence> {
        val code = DomainLogicText.codeOf(file = file)
        val path = ScopeHelpers.relPath(file = file)
        val calls =
            DomainLogicText.constructorCall
                .findAll(input = code)
                .mapNotNull { match ->
                    val start = match.range.first
                    val before = code.substring(startIndex = maxOf(a = 0, b = start - 40), endIndex = start)
                    if (DomainLogicText.declarationBefore.containsMatchIn(input = before)) {
                        return@mapNotNull null
                    }
                    val word = match.groupValues[1].replace(regex = Regex(pattern = """\s+"""), replacement = "")
                    val command =
                        scope.candidates(word = word, file = file).firstOrNull { it in commands }
                            ?: return@mapNotNull null
                    if (DomainLogicText.isFunctionCall(
                            file = file,
                            code = code,
                            match = match,
                            files = files,
                            target = command,
                        )
                    ) {
                        return@mapNotNull null
                    }
                    start to offence(file = file, path = path, command = command, offset = start)
                }.toList()
        val references =
            DomainLogicText.constructorReference
                .findAll(input = code)
                .mapNotNull { match ->
                    val prefix = match.groupValues[1]
                    val name = match.groupValues[2]
                    val word =
                        if (prefix.isEmpty()) {
                            name
                        } else {
                            "$prefix.$name"
                        }
                    val command =
                        scope.candidates(word = word, file = file).firstOrNull { it in commands }
                            ?: return@mapNotNull null
                    match.range.first to
                        offence(file = file, path = path, command = command, offset = match.range.first)
                }.toList()
        return (calls + references).sortedBy { it.first }.map { it.second }
    }

    private fun offence(
        file: KoFileDeclaration,
        path: String,
        command: String,
        offset: Int,
    ): Offence {
        val line = Blank.lineOf(source = file.text, offset = offset)
        return Offence(
            path = path,
            what =
                "LP-08 builds domain command '$command' at line $line: " +
                    "inbound adapters never build a domain command; each action calls its own use case",
        )
    }
}
