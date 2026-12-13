package com.parsleyj.vektor.konsist

import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtClassBody
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtEnumEntry
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtModifierListOwner
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtPackageDirective
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtPrimaryConstructor
import org.jetbrains.kotlin.psi.KtSimpleNameExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtUserType
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.parentsWithSelf

internal const val EDGE_MANIFEST_PATH = "config/konsist/edges.tsv"
internal const val EDGE_MANIFEST_HEADER = "consumer\tprovider\tsourceSet\tvariant\tsignature\taccess\towner\treason"
internal const val NOT_APPLICABLE = "-"
private const val UNKNOWN = "?"
private const val MAIN_SOURCE_SET = "main"
private const val DEPENDENCIES_BLOCK = "dependencies"
private const val ASSOCIATE_WITH = "associateWith"
private const val COMPANION_SEGMENT = ".Companion."
private val manifestColumns: Int = EDGE_MANIFEST_HEADER.split('\t').size
private val ownerPattern = Regex("O\\d+")

private val lineComment = Regex("(^|\\s)//.*$", RegexOption.MULTILINE)
private val blockComment = Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL)
private val accessorDependency = Regex("""(\w+)\(\s*projects\.(\w+)\s*\)""")
private val namedAccessorDependency = Regex("""add\(\s*"(\w+)"\s*,\s*projects\.(\w+)\s*\)""")
private val pathDependency = Regex("""(\w+)\(\s*project\(\s*":([\w-]+)"\s*\)\s*\)""")
private val coordinateDependency = Regex("""(\w+)\(\s*"com\.parsleyj:(vektor-[\w-]+):""")
private val friendFlag = Regex(""""(-X?friend-(?:paths|modules))[="]""")
private val associateCall = Regex("""\bassociateWith\(""")
private val compilationName = Regex(""""(compile\w*)"""")
private val projectReference = Regex("""project\(\s*":([\w-]+)"\s*\)""")
private val blockLabel = Regex("""([\w.]+)\s*(\([^()]*\))?\s*$""")
private val upperCase = Regex("[A-Z]")

private val qualifiedRoots: List<String> =
    listOf("com.", "org.", "android.", "androidx.", "java.", "javax.", "kotlinx.", "platform.")
private val qualifiedName = Regex("""^[a-z]\w*(?:\.[A-Za-z_]\w*)+""")

// The role package plus the lowercase segment after it, which names one adapter.
private val rolePattern = Regex("""\.internal\.(domain|inbound|outbound)(\.[a-z][a-z0-9_]*)?(?=\.|$)""")

// Platform, UI, DI and I/O namespaces a domain package may not name.
private val platformPrefixes: List<String> =
    listOf(
        "android.",
        "androidx.",
        "org.jetbrains.compose.",
        "org.koin.",
        "org.jetbrains.skia.",
        "org.jetbrains.skiko.",
        "java.io.",
        "java.nio.",
        "java.net.",
        "javax.",
        "kotlinx.browser.",
        "platform.",
    )

internal enum class EdgeAccess(
    internal val label: String,
) {
    MODULE("module"),
    FRIEND("friend-grant"),
    INTERNAL("internal"),
    STRING("string"),
}

internal data class Edge(
    internal val consumer: String,
    internal val provider: String,
    internal val sourceSet: String,
    internal val variant: String,
    internal val signature: String,
    internal val access: EdgeAccess,
) {
    internal val key: String
        get() = listOf(consumer, provider, sourceSet, variant, signature, access.label).joinToString("\t")
}

internal data class ManifestRow(
    internal val edge: Edge,
    internal val owner: String,
    internal val reason: String,
)

internal data class FriendPair(
    internal val consumer: String,
    internal val provider: String,
)

private enum class Role {
    DOMAIN,
    INBOUND,
    OUTBOUND,
}

private data class RolePackage(
    val prefix: String,
    val role: Role,
)

private data class Reference(
    val element: PsiElement,
    val name: String,
)

private data class Declaration(
    val module: String,
    val fqName: String,
    val name: String,
    val packageName: String,
    val isTopLevel: Boolean,
    val isInternal: Boolean,
    val isMarkedInternal: Boolean,
    val ownerName: String?,
)

internal fun moduleOf(path: String): String = path.substringBefore("/src/")

internal fun sourceSetOf(path: String): String = path.substringAfter("/src/", "").substringBefore('/')

internal fun parseEdgeManifest(lines: List<String>): List<ManifestRow> {
    require(lines.firstOrNull() == EDGE_MANIFEST_HEADER) { "$EDGE_MANIFEST_PATH must start with the header line: $EDGE_MANIFEST_HEADER" }
    val rows = lines.drop(1).mapIndexed { index, line -> parseManifestRow(index + 2, line) }
    val keys = rows.map { it.edge.key }
    require(keys == keys.sorted() && keys.toSet().size == keys.size) { "$EDGE_MANIFEST_PATH rows must be sorted with no duplicate keys" }
    return rows
}

internal fun manifestMismatches(
    access: EdgeAccess,
    detected: Set<Edge>,
    manifest: List<ManifestRow>,
): List<String> {
    val declared = manifest.map { it.edge }.filter { it.access == access }.toSet()
    val found = detected.filter { it.access == access }.toSet()
    val added = (found - declared).map { "New undeclared edge: ${it.key}" }.sorted()
    val stale = (declared - found).map { "Remove stale edge: ${it.key}" }.sorted()
    return added + stale
}

/** Module and friend-grant edges declared in one Gradle build script, read as text. */
internal fun scriptEdges(
    module: String,
    script: String,
): Set<Edge> {
    val text = script.replace(blockComment, "").replace(lineComment, "$1")
    val accessorEdges =
        listOf(accessorDependency, namedAccessorDependency).flatMap { pattern ->
            pattern.findAll(text).mapNotNull { match -> moduleEdge(module, text, match, kebabCase(match.groupValues[2])) }.toList()
        }
    val pathEdges =
        listOf(pathDependency, coordinateDependency).flatMap { pattern ->
            pattern.findAll(text).mapNotNull { match -> moduleEdge(module, text, match, match.groupValues[2]) }.toList()
        }
    val friendProvider =
        projectReference
            .findAll(text)
            .map { it.groupValues[1] }
            .toSet()
            .singleOrNull() ?: UNKNOWN
    val flags =
        friendFlag.findAll(text).map { match ->
            Edge(
                module,
                friendProvider,
                NOT_APPLICABLE,
                compilationBefore(text, match.range.first),
                match.groupValues[1],
                EdgeAccess.FRIEND,
            )
        }
    val associations =
        associateCall.findAll(text).map { match ->
            Edge(module, friendProvider, NOT_APPLICABLE, compilationBefore(text, match.range.first), ASSOCIATE_WITH, EdgeAccess.FRIEND)
        }
    return (accessorEdges + pathEdges + flags + associations).toSet()
}

internal fun friendPairs(edges: Set<Edge>): Set<FriendPair> =
    edges.filter { it.access == EdgeAccess.FRIEND }.map { FriendPair(it.consumer, it.provider) }.toSet()

/**
 * Uses of another module's internals: declarations in an `internal` package, and, where a
 * friend grant opens the provider, declarations carrying the `internal` modifier.
 */
internal fun internalUses(
    consumers: List<Source>,
    providers: List<Source>,
    friends: Set<FriendPair>,
): Set<Edge> {
    val declarations = providers.filterNot { it.isTestSource }.flatMap(::declarations)
    val byName = declarations.groupBy { it.fqName }
    val members = declarations.filterNot { it.isTopLevel }.groupBy { it.name }
    val openNames =
        declarations
            .filterNot { it.isInternal }
            .groupBy { it.module }
            .mapValues { entry -> entry.value.map { it.name }.toSet() }
    return consumers
        .flatMap { source ->
            val module = moduleOf(source.path)
            val sourceSet = sourceSetOf(source.path)
            // Friend grants open main compilations only.
            val opened =
                if (source.isTestSource) {
                    emptySet()
                } else {
                    friends
                }
            val names = simpleNames(source)
            // ponytail: members match by name when the file also names their class; type resolution would remove the guess.
            val reachable =
                referencedNames(source).flatMap { byName[it].orEmpty() }.filter { reachesInternals(module, it, opened) } +
                    names
                        .flatMap { members[it].orEmpty() }
                        .filter { member ->
                            member.module != module && member.isMarkedInternal && FriendPair(module, member.module) in opened &&
                                member.ownerName in names && member.name !in openNames[member.module].orEmpty()
                        }
            reachable.map { Edge(module, it.module, sourceSet, NOT_APPLICABLE, it.fqName, EdgeAccess.INTERNAL) }
        }.toSet()
}

/** Manual string edges that still hold: the consumer spells the literal and the provider declares it. */
internal fun stringEdges(
    manifest: List<ManifestRow>,
    sources: List<Source>,
): Set<Edge> {
    val main = sources.filterNot { it.isTestSource }
    val literals =
        main
            .groupBy { "${moduleOf(it.path)}\t${sourceSetOf(it.path)}" }
            .mapValues { entry ->
                entry.value
                    .flatMap { source ->
                        source.psi.collectDescendantsOfType<KtStringTemplateExpression>().map { it.text }
                    }.toSet()
            }
    val declared = main.flatMap(::declarations).map { "${it.module}\t${it.fqName}" }.toSet()
    return manifest
        .map { it.edge }
        .filter { edge ->
            edge.access == EdgeAccess.STRING && "\"${edge.signature}\"" in literals["${edge.consumer}\t${edge.sourceSet}"].orEmpty() &&
                "${edge.provider}\t${edge.signature}" in declared
        }.toSet()
}

/** Role packages depend inward: domain names no adapter or platform type; adapters name no peer adapter. */
internal fun rolePackageImports(source: Source): List<Finding> {
    val own = rolePackage(source.psi.packageFqName.asString()) ?: return emptyList()
    return packageReferences(source).mapNotNull { reference ->
        val target = rolePackage(reference.name)
        val reason =
            when (own.role) {
                Role.DOMAIN -> {
                    if (target != null && target.role != Role.DOMAIN) {
                        "domain-imports-adapter"
                    } else if (platformPrefixes.any { reference.name.startsWith(it) }) {
                        "domain-imports-platform"
                    } else {
                        null
                    }
                }

                Role.INBOUND,
                Role.OUTBOUND,
                -> {
                    if (target != null && target.role != Role.DOMAIN && target.prefix != own.prefix) {
                        "adapter-imports-adapter"
                    } else {
                        null
                    }
                }
            }
        reason?.let { Finding(reference.element, it, reference.name) }
    }
}

private fun parseManifestRow(
    lineNumber: Int,
    line: String,
): ManifestRow {
    val fields = line.split('\t')
    require(fields.size == manifestColumns && fields.all { it.isNotBlank() }) {
        "$EDGE_MANIFEST_PATH line $lineNumber needs $manifestColumns non-empty tab-separated fields: $line"
    }
    val access =
        requireNotNull(
            EdgeAccess.entries.firstOrNull {
                it.label == fields[5]
            },
        ) { "$EDGE_MANIFEST_PATH line $lineNumber has an unknown access kind: ${fields[5]}" }
    require(ownerPattern.matches(fields[6])) {
        "$EDGE_MANIFEST_PATH line $lineNumber needs an owner id from verification/ownership-map.md: ${fields[6]}"
    }
    return ManifestRow(Edge(fields[0], fields[1], fields[2], fields[3], fields[4], access), owner = fields[6], reason = fields[7])
}

private fun moduleEdge(
    module: String,
    text: String,
    match: MatchResult,
    provider: String,
): Edge? {
    val block = enclosingLabels(text, match.range.first).lastOrNull { it == DEPENDENCIES_BLOCK || it.endsWith(".$DEPENDENCIES_BLOCK") }
    val sourceSet =
        when (block) {
            null -> return null
            DEPENDENCIES_BLOCK -> MAIN_SOURCE_SET
            else -> block.removeSuffix(".$DEPENDENCIES_BLOCK")
        }
    return Edge(module, provider, sourceSet, match.groupValues[1], NOT_APPLICABLE, EdgeAccess.MODULE)
}

// Labels of the blocks open at offset, outermost first: `commonMain.dependencies`, `kotlin`, ...
private fun enclosingLabels(
    text: String,
    offset: Int,
): List<String> {
    val labels = ArrayDeque<String>()
    var statementStart = 0
    for (index in 0 until offset) {
        when (text[index]) {
            '{' -> {
                labels.addLast(
                    blockLabel
                        .find(text.substring(statementStart, index))
                        ?.groupValues
                        ?.get(1)
                        .orEmpty(),
                )
                statementStart = index + 1
            }

            '}' -> {
                labels.removeLastOrNull()
                statementStart = index + 1
            }

            '\n', ';' -> {
                statementStart = index + 1
            }
        }
    }
    return labels.toList()
}

private fun compilationBefore(
    text: String,
    offset: Int,
): String =
    compilationName
        .findAll(text.substring(0, offset))
        .lastOrNull()
        ?.groupValues
        ?.get(1) ?: UNKNOWN

private fun kebabCase(accessor: String): String = accessor.replace(upperCase) { "-${it.value.lowercase()}" }

private fun reachesInternals(
    module: String,
    declaration: Declaration,
    friends: Set<FriendPair>,
): Boolean =
    declaration.module != module &&
        (isInternalPackage(declaration.packageName) || (declaration.isInternal && FriendPair(module, declaration.module) in friends))

private fun isInternalPackage(name: String): Boolean = "internal" in name.split('.')

private fun declarations(source: Source): List<Declaration> {
    val packageName = source.psi.packageFqName.asString()
    return source.psi.collectDescendantsOfType<KtNamedDeclaration>(::isReachableDeclaration).mapNotNull { declaration ->
        val fqName = declaration.fqName?.asString() ?: return@mapNotNull null
        val name = declaration.name ?: return@mapNotNull null
        Declaration(
            module = moduleOf(source.path),
            fqName = fqName.replace(COMPANION_SEGMENT, "."),
            name = name,
            packageName = packageName,
            isTopLevel = declaration.parent is KtFile,
            // An internal constructor does not hide the properties it declares; an internal class hides its members.
            isInternal =
                isMarkedInternal(declaration) || declaration.parentsWithSelf.filterIsInstance<KtClassOrObject>().any(::isMarkedInternal),
            isMarkedInternal = isMarkedInternal(declaration),
            ownerName =
                declaration.parentsWithSelf
                    .drop(1)
                    .filterIsInstance<KtClassOrObject>()
                    .firstOrNull { !(it is KtObjectDeclaration && it.isCompanion()) }
                    ?.name,
        )
    }
}

private fun isMarkedInternal(owner: KtModifierListOwner): Boolean = owner.hasModifier(KtTokens.INTERNAL_KEYWORD)

private fun isReachableDeclaration(declaration: KtNamedDeclaration): Boolean {
    val owner = declaration.parent
    val isPlaced =
        owner is KtFile || owner is KtClassBody ||
            (declaration is KtParameter && declaration.hasValOrVar() && owner?.parent is KtPrimaryConstructor)
    return isPlaced && declaration !is KtEnumEntry && declaration.parentsWithSelf.none { it is KtBlockExpression } &&
        !declaration.hasModifier(KtTokens.PRIVATE_KEYWORD) &&
        declaration.parentsWithSelf.filterIsInstance<KtClassOrObject>().none { it.hasModifier(KtTokens.PRIVATE_KEYWORD) }
}

// Fully qualified names a file can reach without a receiver: imports, star-imported and
// same-package top-level names, and qualified expressions or types spelled in full.
private fun referencedNames(source: Source): Set<String> {
    val imports = source.psi.importDirectives
    val starPackages = imports.filter { it.isAllUnder }.map(::importPath) + source.psi.packageFqName.asString()
    val explicit = imports.filterNot { it.isAllUnder }.map(::importPath)
    val names = simpleNames(source)
    val qualified = qualifiedReferences(source).flatMap { reference -> prefixes(reference.name) }
    return (explicit + qualified + starPackages.flatMap { pkg -> names.map { "$pkg.$it" } }).toSet()
}

private fun simpleNames(source: Source): Set<String> =
    source.psi
        .collectDescendantsOfType<KtSimpleNameExpression> { name ->
            !name.isInsideImport() && name.parentsWithSelf.none { it is KtPackageDirective }
        }.map { it.getReferencedName() }
        .toSet()

private fun prefixes(name: String): List<String> {
    val segments = name.split('.')
    return (2..segments.size).map { segments.take(it).joinToString(".") }
}

private fun packageReferences(source: Source): List<Reference> =
    source.psi.importDirectives.map { Reference(it, importPath(it)) } + qualifiedReferences(source)

private fun qualifiedReferences(source: Source): List<Reference> {
    val expressions =
        source.psi.collectDescendantsOfType<KtDotQualifiedExpression> { expression ->
            val parent = expression.parent
            !expression.isInsideImport() && expression.parentsWithSelf.none { it is KtPackageDirective } &&
                !(parent is KtDotQualifiedExpression && parent.receiverExpression == expression)
        }
    val types = source.psi.collectDescendantsOfType<KtUserType> { type -> !type.isInsideImport() && type.parent !is KtUserType }
    return (expressions + types).mapNotNull { element ->
        val name = qualifiedName.find(element.text.filterNot(Char::isWhitespace))?.value
        if (name != null && qualifiedRoots.any { name.startsWith(it) }) {
            Reference(element, name)
        } else {
            null
        }
    }
}

private fun rolePackage(name: String): RolePackage? {
    val match = rolePattern.find(name) ?: return null
    val role =
        when (match.groupValues[1]) {
            "domain" -> Role.DOMAIN
            "inbound" -> Role.INBOUND
            else -> Role.OUTBOUND
        }
    return RolePackage(name.substring(0, match.range.last + 1), role)
}
