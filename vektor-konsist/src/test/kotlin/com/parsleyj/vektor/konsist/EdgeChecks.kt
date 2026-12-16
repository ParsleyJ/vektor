package com.parsleyj.vektor.konsist

import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClassBody
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtEnumEntry
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtLiteralStringTemplateEntry
import org.jetbrains.kotlin.psi.KtModifierListOwner
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtPackageDirective
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtPrimaryConstructor
import org.jetbrains.kotlin.psi.KtSimpleNameExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtUserType
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.parents
import org.jetbrains.kotlin.psi.psiUtil.parentsWithSelf
import java.io.File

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

private const val ADD_CALL = "add"
private const val PROJECT_CALL = "project"
private const val PROJECTS_ACCESSOR = "projects"
private const val PATH_ARGUMENT = "path"
private const val NOTATION_ARGUMENT = "dependencyNotation"
private const val CONFIGURATION_ARGUMENT = "configurationName"
private val notationWrappers: Set<String> = setOf("testFixtures", "platform", "enforcedPlatform")
private val coordinatePrefix = Regex("""^com\.parsleyj:(vektor-[\w-]+):""")
private val coordinateWhole = Regex("""^com\.parsleyj:(vektor-[\w-]+)$""")
private val friendFlag = Regex(""""(-X?friend-(?:paths|modules))[="]""")
private val associateCall = Regex("""\bassociateWith\(""")
private val compilationName = Regex(""""(compile\w*)"""")
private val upperCase = Regex("[A-Z]")
private const val INTERNAL_SEGMENT = "internal"
private val roleSegments: Set<String> = setOf("domain", "inbound", "outbound", "di")
private const val KOIN_ROOT = "org.koin"

private val qualifiedRoots: List<String> =
    listOf("com.", "org.", "android.", "androidx.", "java.", "javax.", "kotlinx.", "platform.")
private val qualifiedName = Regex("""^[a-z]\w*(?:\.[A-Za-z_]\w*)+""")

// The role package plus the lowercase segment after it, which names one adapter.
private val rolePattern = Regex("""\.internal\.(domain|inbound|outbound|di)(\.[a-z][a-z0-9_]*)?(?=\.|$)""")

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
    DI,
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

/**
 * Module and friend-grant edges declared in one parsed Gradle build script. A module edge is a
 * call argument that is a project accessor, a literal `project(":path")` or a literal coordinate;
 * friend grants are read from the script text.
 */
internal fun scriptEdges(
    module: String,
    script: KtFile,
): Set<Edge> {
    val text = script.text.replace(blockComment, "").replace(lineComment, "$1")
    val calls = script.collectDescendantsOfType<KtCallExpression>()
    val moduleEdges = calls.flatMap { call -> callEdges(module, call) }
    val friendProvider = calls.mapNotNull(::projectPath).toSet().singleOrNull() ?: UNKNOWN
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
    return (moduleEdges + flags + associations).toSet()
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
            // An import alias names one qualified class; plain names match any class of that name.
            val aliases = importAliases(source)
            val plainNames = names - aliases.keys
            val aliasTargets = names.mapNotNull { aliases[it] }.toSet()
            // ponytail: members match by name when the file also names their class; type resolution would remove the guess.
            val reachable =
                referencedNames(source).flatMap { byName[it].orEmpty() }.filter { reachesInternals(module, it, opened) } +
                    names
                        .flatMap { members[it].orEmpty() }
                        .filter { member ->
                            member.module != module && member.isMarkedInternal && FriendPair(module, member.module) in opened &&
                                (member.ownerName in plainNames || member.fqName.removeSuffix(".${member.name}") in aliasTargets) &&
                                member.name !in openNames[member.module].orEmpty()
                        }
            reachable.map { Edge(module, it.module, sourceSet, NOT_APPLICABLE, it.fqName, EdgeAccess.INTERNAL) }
        }.toSet()
}

/** String edges: a main source spells, as a plain literal, the qualified name of another module's main declaration. */
internal fun stringEdges(sources: List<Source>): Set<Edge> {
    val main = sources.filterNot { it.isTestSource }
    val providers = main.flatMap(::declarations).groupBy({ it.fqName }, { it.module })
    return main
        .flatMap { source ->
            val module = moduleOf(source.path)
            source.psi
                .collectDescendantsOfType<KtStringTemplateExpression>()
                .mapNotNull(::literalText)
                .flatMap { name ->
                    providers[name].orEmpty().filter { it != module }.map { provider ->
                        Edge(module, provider, sourceSetOf(source.path), NOT_APPLICABLE, name, EdgeAccess.STRING)
                    }
                }
        }.toSet()
}

/**
 * Role packages depend inward: domain names no adapter or platform type; adapters name no peer adapter;
 * no domain, inbound or outbound package names a `di` package. `di` is the outermost layer and may name
 * anything.
 */
internal fun rolePackageImports(source: Source): List<Finding> {
    val own = rolePackage(source.psi.packageFqName.asString()) ?: return emptyList()
    return packageReferences(source).mapNotNull { reference ->
        val target = rolePackage(reference.name)
        val reason =
            when (own.role) {
                Role.DOMAIN -> {
                    if (target?.role == Role.DI) {
                        "role-imports-di"
                    } else if (target != null && target.role != Role.DOMAIN) {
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
                    if (target?.role == Role.DI) {
                        "role-imports-di"
                    } else if (target != null && target.role != Role.DOMAIN && target.prefix != own.prefix) {
                        "adapter-imports-adapter"
                    } else {
                        null
                    }
                }

                Role.DI -> {
                    null
                }
            }
        reason?.let { Finding(reference.element, it, reference.name) }
    }
}

/**
 * Koin stays in the wiring: main code names `org.koin.` only from a `di` package, and names a `di`
 * package only from a `di` package or a facade (a package without an `internal` segment). Role
 * packages naming `di` are [rolePackageImports]' findings; cross-module `di` references are internal
 * edges. Test sources are exempt.
 */
internal fun diImports(source: Source): List<Finding> {
    val own = source.psi.packageFqName.asString()
    val ownRole = rolePackage(own)?.role
    if (source.isTestSource || ownRole == Role.DI) {
        return emptyList()
    }
    return packageReferences(source).mapNotNull { reference ->
        val reason =
            if (reference.name == KOIN_ROOT || reference.name.startsWith("$KOIN_ROOT.")) {
                "koin-outside-di"
            } else if (ownRole == null && isInternalPackage(own) && rolePackage(reference.name)?.role == Role.DI) {
                "internal-imports-di"
            } else {
                null
            }
        reason?.let { Finding(reference.element, it, reference.name) }
    }
}

/**
 * True when [packageName] has an `internal` segment not followed by `domain`, `inbound`, `outbound` or `di`.
 * Deeper subpackages of a role package are inside the roles.
 */
internal fun isOutsideRolePackages(packageName: String): Boolean {
    val segments = packageName.split('.')
    return segments.indices.any { index ->
        segments[index] == INTERNAL_SEGMENT && segments.getOrNull(index + 1) !in roleSegments
    }
}

/** Module paths of [sources] that ship an API dump under [root]: the library areas ADR-0035 governs. */
internal fun apiDumpModules(
    sources: List<Source>,
    root: File,
): Set<String> =
    sources
        .map { moduleOf(it.path) }
        .toSet()
        .filterTo(mutableSetOf()) { module -> root.resolve("$module/api").isDirectory }

/**
 * Sorted top-level directories under [root] that ship an API dump and a build script but are absent
 * from [scannedModules]: the libraries that would escape every Konsist check.
 */
internal fun unscannedLibraryModules(
    root: File,
    scannedModules: List<String>,
): List<String> =
    root
        .listFiles()
        .orEmpty()
        .filter { it.isDirectory && it.name !in scannedModules }
        .filter { module -> module.resolve("api").isDirectory && module.resolve("build.gradle.kts").isFile }
        .map { it.name }
        .sorted()

/**
 * Sorted distinct packages of main [sources] in [libraryModules] that hold code under `internal`
 * outside the four role packages. Packages with an `internal` segment are this check's;
 * [internalDeclarationsOutsideRoles] owns the packages without one.
 */
internal fun internalPackagesOutsideRoles(
    sources: List<Source>,
    libraryModules: Set<String>,
): List<String> =
    sources
        .filterNot { it.isTestSource }
        .filter { moduleOf(it.path) in libraryModules }
        .map { it.psi.packageFqName.asString() }
        .filter(::isOutsideRolePackages)
        .distinct()
        .sorted()

/**
 * Sorted main-source top-level declarations marked `internal`, as `<repo-relative path>:<line> <name>`,
 * in [libraryModules] packages without an `internal` segment. Packages with an `internal` segment
 * belong to [internalPackagesOutsideRoles], so they are not reported twice.
 */
internal fun internalDeclarationsOutsideRoles(
    sources: List<Source>,
    libraryModules: Set<String>,
): List<String> =
    sources
        .filterNot { it.isTestSource }
        .filter { moduleOf(it.path) in libraryModules }
        .filterNot { source -> isInternalPackage(source.psi.packageFqName.asString()) }
        .flatMap(::internalTopLevelDeclarations)
        .map { declaration -> "${declaration.path}:${declaration.line} ${declaration.name}" }
        .sorted()

private data class InternalDeclaration(
    val path: String,
    val line: Int,
    val name: String,
)

private fun internalTopLevelDeclarations(source: Source): List<InternalDeclaration> =
    source.psi.declarations.filterIsInstance<KtNamedDeclaration>().mapNotNull { declaration ->
        val name = declaration.name
        if (name != null && isMarkedInternal(declaration)) {
            InternalDeclaration(source.path, lineOf(source.psi, declaration.textOffset), name)
        } else {
            null
        }
    }

private fun lineOf(
    file: KtFile,
    offset: Int,
): Int = file.text.take(offset).count { it == '\n' } + 1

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

private data class Placement(
    val configuration: String,
    val sourceSet: String,
)

// Edges for the dependency notations passed to one configuration call: `api(notation)`,
// `"api"(notation)`, `add("api", notation)`, `dependencies.add("api", notation)`.
private fun callEdges(
    module: String,
    call: KtCallExpression,
): List<Edge> {
    val name = calleeName(call)
    if (name == null || name == PROJECT_CALL || name in notationWrappers) {
        return emptyList()
    }
    val providers =
        call.valueArguments
            .filter { argument -> argumentName(argument).let { it == null || it == NOTATION_ARGUMENT } }
            .mapNotNull { argument -> argument.getArgumentExpression()?.let(::notationProvider) }
    if (providers.isEmpty()) {
        return emptyList()
    }
    val placement = placement(call, name) ?: return emptyList()
    return providers.map { provider ->
        Edge(module, provider, placement.sourceSet, placement.configuration, NOT_APPLICABLE, EdgeAccess.MODULE)
    }
}

// `dependencies.add(...)`, with or without a receiver, reaches the project dependencies from any
// block; every other call counts only inside a `dependencies {}` block.
private fun placement(
    call: KtCallExpression,
    name: String,
): Placement? {
    if (name != ADD_CALL) {
        return dependenciesBlockSourceSet(call)?.let { Placement(name, it) }
    }
    val configuration = addConfiguration(call)
    return if (receiverSelectorName(call) == DEPENDENCIES_BLOCK) {
        Placement(configuration, MAIN_SOURCE_SET)
    } else {
        dependenciesBlockSourceSet(call)?.let { Placement(configuration, it) }
    }
}

// The innermost enclosing `dependencies {}` block: `commonMain.dependencies` names its source set.
private fun dependenciesBlockSourceSet(call: KtCallExpression): String? {
    val block =
        call.parents.filterIsInstance<KtCallExpression>().firstOrNull {
            calleeName(it) == DEPENDENCIES_BLOCK && it.lambdaArguments.isNotEmpty()
        } ?: return null
    return receiverOf(block) ?: MAIN_SOURCE_SET
}

private fun addConfiguration(call: KtCallExpression): String {
    val argument =
        call.valueArguments.firstOrNull { argumentName(it) == CONFIGURATION_ARGUMENT }
            ?: call.valueArguments.firstOrNull { argumentName(it) == null }
    val expression = argument?.getArgumentExpression()
    return if (expression is KtStringTemplateExpression) {
        literalText(expression) ?: UNKNOWN
    } else {
        UNKNOWN
    }
}

private fun notationProvider(expression: KtExpression): String? =
    when (expression) {
        is KtDotQualifiedExpression -> {
            accessorPath(expression)
        }

        is KtCallExpression -> {
            if (calleeName(expression) in notationWrappers) {
                expression.valueArguments
                    .singleOrNull()
                    ?.getArgumentExpression()
                    ?.let(::notationProvider)
            } else {
                projectPath(expression)
            }
        }

        is KtStringTemplateExpression -> {
            coordinateArtifact(expression)
        }

        else -> {
            null
        }
    }

// `projects.vektorCore` names `vektor-core`; nested accessors name nested project paths.
private fun accessorPath(expression: KtDotQualifiedExpression): String? {
    val segments = nameChain(expression)
    return if (segments != null && segments.size > 1 && segments.first() == PROJECTS_ACCESSOR) {
        segments.drop(1).joinToString("/", transform = ::kebabCase)
    } else {
        null
    }
}

// `project(":path")` with a literal path; a computed path names no project the scanner can trust.
private fun projectPath(call: KtCallExpression): String? {
    if (calleeName(call) != PROJECT_CALL) {
        return null
    }
    val argument =
        call.valueArguments.firstOrNull { argumentName(it) == PATH_ARGUMENT }
            ?: call.valueArguments.firstOrNull { argumentName(it) == null }
    val expression = argument?.getArgumentExpression()
    val path =
        if (expression is KtStringTemplateExpression) {
            literalText(expression)
        } else {
            null
        }
    return if (path != null && path.startsWith(':')) {
        path.removePrefix(":").replace(':', '/')
    } else {
        null
    }
}

// A coordinate whose leading `group:artifact` is literal; the version may be interpolated.
private fun coordinateArtifact(literal: KtStringTemplateExpression): String? {
    val prefix = literal.entries.takeWhile { it is KtLiteralStringTemplateEntry }.joinToString("") { it.text }
    val match =
        coordinatePrefix.find(prefix) ?: if (literal.hasInterpolation()) {
            null
        } else {
            coordinateWhole.find(prefix)
        }
    return match?.groupValues?.get(1)
}

private fun calleeName(call: KtCallExpression): String? =
    when (val callee = call.calleeExpression) {
        is KtNameReferenceExpression -> callee.getReferencedName()
        is KtStringTemplateExpression -> literalText(callee)
        else -> null
    }

private fun receiverOf(call: KtCallExpression): String? {
    val parent = call.parent
    return if (parent is KtDotQualifiedExpression && parent.selectorExpression == call) {
        nameChain(parent.receiverExpression)?.joinToString(".")
    } else {
        null
    }
}

// The last name of the receiver, whatever qualifies it: `dependencies`, `(project).dependencies`, `this.dependencies`.
private fun receiverSelectorName(call: KtCallExpression): String? {
    val parent = call.parent
    val receiver =
        if (parent is KtDotQualifiedExpression && parent.selectorExpression == call) {
            parent.receiverExpression
        } else {
            null
        }
    val name =
        if (receiver is KtDotQualifiedExpression) {
            receiver.selectorExpression
        } else {
            receiver
        }
    return if (name is KtNameReferenceExpression) {
        name.getReferencedName()
    } else {
        null
    }
}

// The names of a plain `a.b.c` chain, read from the tree so comments and spacing never leak in;
// null when any link is a call or another expression.
private fun nameChain(expression: KtExpression?): List<String>? =
    when (expression) {
        is KtNameReferenceExpression -> {
            listOf(expression.getReferencedName())
        }

        is KtDotQualifiedExpression -> {
            val selector = expression.selectorExpression
            if (selector is KtNameReferenceExpression) {
                nameChain(expression.receiverExpression)?.plus(selector.getReferencedName())
            } else {
                null
            }
        }

        else -> {
            null
        }
    }

private fun argumentName(argument: KtValueArgument): String? = argument.getArgumentName()?.asName?.asString()

private fun literalText(literal: KtStringTemplateExpression): String? =
    if (literal.hasInterpolation()) {
        null
    } else {
        literal.entries.joinToString("") { it.text }
    }

private fun importAliases(source: Source): Map<String, String> =
    source.psi.importDirectives
        .mapNotNull { directive -> directive.aliasName?.let { alias -> alias to importPath(directive) } }
        .toMap()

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
            "di" -> Role.DI
            else -> Role.OUTBOUND
        }
    return RolePackage(name.substring(0, match.range.last + 1), role)
}
