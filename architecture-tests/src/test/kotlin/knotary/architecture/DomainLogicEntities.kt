package knotary.architecture

import com.lemonappdev.konsist.api.KoModifier
import com.lemonappdev.konsist.api.declaration.KoClassDeclaration
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration

/** LP-08 scan for domain entities constructed by inbound adapters. */
internal object DomainLogicEntities {
    /** Finds calls and constructor references for domain classes with immutable IDs, excluding value classes. */
    public fun check(files: List<KoFileDeclaration>): List<Offence> {
        val entities =
            files
                .filter { DomainLogicText.isDomainFile(file = it) }
                .flatMap { file ->
                    file
                        .classes(includeNested = true)
                        .filter { !it.hasModifier(modifier = KoModifier.VALUE) && declaresId(declaration = it) }
                        .mapNotNull { it.fullyQualifiedName }
                }.toSet()
        if (entities.isEmpty()) {
            return emptyList()
        }
        val scope = TypeScope(files = files)
        return files.filter { DomainLogicText.isInbound(file = it) }.flatMap { file ->
            checkIn(file = file, entities = entities, scope = scope, files = files)
        }
    }

    private fun declaresId(declaration: KoClassDeclaration): Boolean =
        declaration.primaryConstructor?.parameters?.any { it.name == "id" && it.isVal } == true ||
            declaration.properties(includeNested = false).any { it.name == "id" && it.isVal }

    private fun checkIn(
        file: KoFileDeclaration,
        entities: Set<String>,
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
                    val entity =
                        scope.candidates(word = word, file = file).firstOrNull { it in entities }
                            ?: return@mapNotNull null
                    if (DomainLogicText.isFunctionCall(
                            file = file,
                            code = code,
                            match = match,
                            files = files,
                            target = entity,
                        )
                    ) {
                        return@mapNotNull null
                    }
                    start to offence(file = file, path = path, entity = entity, offset = start)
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
                    val entity =
                        scope.candidates(word = word, file = file).firstOrNull { it in entities }
                            ?: return@mapNotNull null
                    match.range.first to offence(file = file, path = path, entity = entity, offset = match.range.first)
                }.toList()
        return (calls + references).sortedBy { it.first }.map { it.second }
    }

    private fun offence(
        file: KoFileDeclaration,
        path: String,
        entity: String,
        offset: Int,
    ): Offence {
        val line = Blank.lineOf(source = file.text, offset = offset)
        return Offence(
            path = path,
            what =
                "LP-08 constructs domain entity '$entity' at line $line: " +
                    "a use case creates the object with its defaults",
        )
    }
}
