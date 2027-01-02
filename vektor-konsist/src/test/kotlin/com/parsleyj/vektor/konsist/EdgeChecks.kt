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
private val ownerPattern = Regex(pattern = "O\\d+")

private val lineComment = Regex(pattern = "(^|\\s)//.*$", option = RegexOption.MULTILINE)
private val blockComment = Regex(pattern = "/\\*.*?\\*/", option = RegexOption.DOT_MATCHES_ALL)

private const val ADD_CALL = "add"
private const val PROJECT_CALL = "project"
private const val PROJECTS_ACCESSOR = "projects"
private const val PATH_ARGUMENT = "path"
private const val NOTATION_ARGUMENT = "dependencyNotation"
private const val CONFIGURATION_ARGUMENT = "configurationName"
private val notationWrappers: Set<String> = setOf("testFixtures", "platform", "enforcedPlatform")
private val coordinatePrefix = Regex(pattern = """^com\.parsleyj:(vektor-[\w-]+):""")
private val coordinateWhole = Regex(pattern = """^com\.parsleyj:(vektor-[\w-]+)$""")
private val friendFlag = Regex(pattern = """"(-X?friend-(?:paths|modules))[="]""")
private val associateCall = Regex(pattern = """\bassociateWith\(""")
private val compilationName = Regex(pattern = """"(compile\w*)"""")
private val upperCase = Regex(pattern = "[A-Z]")
private const val INTERNAL_SEGMENT = "internal"
private val roleSegments: Set<String> = setOf("domain", "inbound", "outbound", "di")
private const val KOIN_ROOT = "org.koin"

private val qualifiedRoots: List<String> =
    listOf("com.", "org.", "android.", "androidx.", "java.", "javax.", "kotlinx.", "platform.")
private val qualifiedName = Regex(pattern = """^[a-z]\w*(?:\.[A-Za-z_]\w*)+""")

// The role package plus the lowercase segment after it, which names one adapter.
private val rolePattern = Regex(pattern = """\.(?:internal\.)?(domain|inbound|outbound|di)(\.[a-z][a-z0-9_]*)?(?=\.|$)""")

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
    MODULE(label = "module"),
    FRIEND(label = "friend-grant"),
    INTERNAL(label = "internal"),
    STRING(label = "string"),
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
        get() = listOf(consumer, provider, sourceSet, variant, signature, access.label).joinToString(separator = "\t")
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
    val supermodule: String,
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

internal fun moduleOf(path: String): String = path.substringBefore(delimiter = "/src/")

internal fun sourceSetOf(path: String): String =
    path.substringAfter(delimiter = "/src/", missingDelimiterValue = "").substringBefore(delimiter = '/')

internal fun parseEdgeManifest(lines: List<String>): List<ManifestRow> {
    require(value = lines.firstOrNull() == EDGE_MANIFEST_HEADER) {
        "$EDGE_MANIFEST_PATH must start with the header line: $EDGE_MANIFEST_HEADER"
    }
    val rows = lines.drop(n = 1).mapIndexed { index, line -> parseManifestRow(lineNumber = index + 2, line = line) }
    val keys = rows.map { it.edge.key }
    require(value = keys == keys.sorted() && keys.toSet().size == keys.size) {
        "$EDGE_MANIFEST_PATH rows must be sorted with no duplicate keys"
    }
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
    val text =
        script.text
            .replace(
                regex = blockComment,
                replacement = "",
            ).replace(regex = lineComment, replacement = "$1")
    val calls = script.collectDescendantsOfType<KtCallExpression>()
    val moduleEdges = calls.flatMap { call -> callEdges(module = module, call = call) }
    val friendProvider = calls.mapNotNull(transform = ::projectPath).toSet().singleOrNull() ?: UNKNOWN
    val flags =
        friendFlag.findAll(input = text).map { match ->
            Edge(
                consumer = module,
                provider = friendProvider,
                sourceSet = NOT_APPLICABLE,
                variant = compilationBefore(text = text, offset = match.range.first),
                signature = match.groupValues[1],
                access = EdgeAccess.FRIEND,
            )
        }
    val associations =
        associateCall.findAll(input = text).map { match ->
            Edge(
                consumer = module,
                provider = friendProvider,
                sourceSet = NOT_APPLICABLE,
                variant = compilationBefore(text = text, offset = match.range.first),
                signature = ASSOCIATE_WITH,
                access = EdgeAccess.FRIEND,
            )
        }
    return (moduleEdges + flags + associations).toSet()
}

internal fun friendPairs(edges: Set<Edge>): Set<FriendPair> =
    edges
        .filter {
            it.access == EdgeAccess.FRIEND
        }.map { FriendPair(consumer = it.consumer, provider = it.provider) }
        .toSet()

/**
 * Uses of another module's internals: declarations in an `internal` package, and, where a
 * friend grant opens the provider, declarations carrying the `internal` modifier.
 */
internal fun internalUses(
    consumers: List<Source>,
    providers: List<Source>,
    friends: Set<FriendPair>,
): Set<Edge> {
    val declarations = providers.filterNot { it.isTestSource }.flatMap(transform = ::declarations)
    val byName = declarations.groupBy { it.fqName }
    val members = declarations.filterNot { it.isTopLevel }.groupBy { it.name }
    val openNames =
        declarations
            .filterNot { it.isInternal }
            .groupBy { it.module }
            .mapValues { entry -> entry.value.map { it.name }.toSet() }
    return consumers
        .flatMap { source ->
            val module = moduleOf(path = source.path)
            val sourceSet = sourceSetOf(path = source.path)
            // Friend grants open main compilations only.
            val opened =
                if (source.isTestSource) {
                    emptySet()
                } else {
                    friends
                }
            val names = simpleNames(source = source)
            // An import alias names one qualified class; plain names match any class of that name.
            val aliases = importAliases(source = source)
            val plainNames = names - aliases.keys
            val aliasTargets = names.mapNotNull { aliases[it] }.toSet()
            // ponytail: members match by name when the file also names their class; type resolution would remove the guess.
            val reachable =
                referencedNames(source = source)
                    .flatMap {
                        byName[it].orEmpty()
                    }.filter { reachesInternals(module = module, declaration = it, friends = opened) } +
                    names
                        .flatMap { members[it].orEmpty() }
                        .filter { member ->
                            member.module != module && member.isMarkedInternal &&
                                FriendPair(consumer = module, provider = member.module) in opened &&
                                (
                                    member.ownerName in plainNames ||
                                        member.fqName.removeSuffix(suffix = ".${member.name}") in aliasTargets
                                ) &&
                                member.name !in openNames[member.module].orEmpty()
                        }
            reachable.map {
                Edge(
                    consumer = module,
                    provider = it.module,
                    sourceSet = sourceSet,
                    variant = NOT_APPLICABLE,
                    signature = it.fqName,
                    access = EdgeAccess.INTERNAL,
                )
            }
        }.toSet()
}

/** String edges: a main source spells, as a plain literal, the qualified name of another module's main declaration. */
internal fun stringEdges(sources: List<Source>): Set<Edge> {
    val main = sources.filterNot { it.isTestSource }
    val providers =
        main.flatMap(transform = ::declarations).groupBy(keySelector = {
            it.fqName
        }, valueTransform = { it.module })
    return main
        .flatMap { source ->
            val module = moduleOf(path = source.path)
            source.psi
                .collectDescendantsOfType<KtStringTemplateExpression>()
                .mapNotNull(transform = ::literalText)
                .flatMap { name ->
                    providers[name].orEmpty().filter { it != module }.map { provider ->
                        Edge(
                            consumer = module,
                            provider = provider,
                            sourceSet = sourceSetOf(path = source.path),
                            variant = NOT_APPLICABLE,
                            signature = name,
                            access = EdgeAccess.STRING,
                        )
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
    val packageName = source.psi.packageFqName.asString()
    if (source.isTestSource && !isInternalPackage(name = packageName)) {
        return emptyList()
    }
    val own = rolePackage(name = packageName) ?: return emptyList()
    return packageReferences(source = source).mapNotNull { reference ->
        val target = rolePackage(name = reference.name)
        val reason =
            when (own.role) {
                Role.DOMAIN -> {
                    if (target?.role == Role.DI) {
                        "role-imports-di"
                    } else if (target != null && target.role != Role.DOMAIN) {
                        "domain-imports-adapter"
                    } else if (platformPrefixes.any { reference.name.startsWith(prefix = it) }) {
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
                    } else if (target != null && target.role != Role.DOMAIN && target.prefix != own.prefix &&
                        !(target.role == Role.INBOUND && target.prefix.endsWith(suffix = ".inbound.facade") &&
                            target.supermodule != own.supermodule)
                    ) {
                        "adapter-imports-adapter"
                    } else {
                        null
                    }
                }

                Role.DI -> {
                    null
                }
            }
        reason?.let { Finding(element = reference.element, reason = it, identity = reference.name) }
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
    val ownRole = rolePackage(name = own)?.role
    if (source.isTestSource || ownRole == Role.DI) {
        return emptyList()
    }
    return packageReferences(source = source).mapNotNull { reference ->
        val reason =
            if (reference.name == KOIN_ROOT || reference.name.startsWith(prefix = "$KOIN_ROOT.")) {
                "koin-outside-di"
            } else if (ownRole == null && isInternalPackage(name = own) &&
                rolePackage(name = reference.name)?.role == Role.DI
            ) {
                "internal-imports-di"
            } else {
                null
            }
        reason?.let { Finding(element = reference.element, reason = it, identity = reference.name) }
    }
}

/**
 * True when [packageName] has an `internal` segment not followed by `domain`, `inbound`, `outbound` or `di`.
 * Deeper subpackages of a role package are inside the roles.
 */
internal fun isOutsideRolePackages(packageName: String): Boolean {
    val segments = packageName.split('.')
    return segments.indices.any { index ->
        segments[index] == INTERNAL_SEGMENT && segments.getOrNull(index = index + 1) !in roleSegments
    }
}

/** Module paths of [sources] that ship an API dump under [root]: the library areas ADR-0035 governs. */
internal fun apiDumpModules(
    sources: List<Source>,
    root: File,
): Set<String> =
    sources
        .map { moduleOf(path = it.path) }
        .toSet()
        .filterTo(destination = mutableSetOf()) { module -> root.resolve(relative = "$module/api").isDirectory }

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
        .filter { module ->
            module.resolve(relative = "api").isDirectory &&
                module.resolve(relative = "build.gradle.kts").isFile
        }.map { it.name }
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
        .filter { moduleOf(path = it.path) in libraryModules }
        .map { it.psi.packageFqName.asString() }
        .filter(predicate = ::isOutsideRolePackages)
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
        .filter { moduleOf(path = it.path) in libraryModules }
        .filterNot { source -> isInternalPackage(name = source.psi.packageFqName.asString()) }
        .flatMap(transform = ::internalTopLevelDeclarations)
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
        if (name != null && isMarkedInternal(owner = declaration)) {
            InternalDeclaration(
                path = source.path,
                line = lineOf(file = source.psi, offset = declaration.textOffset),
                name = name,
            )
        } else {
            null
        }
    }

private fun lineOf(
    file: KtFile,
    offset: Int,
): Int = file.text.take(n = offset).count { it == '\n' } + 1

private fun parseManifestRow(
    lineNumber: Int,
    line: String,
): ManifestRow {
    val fields = line.split('\t')
    require(value = fields.size == manifestColumns && fields.all { it.isNotBlank() }) {
        "$EDGE_MANIFEST_PATH line $lineNumber needs $manifestColumns non-empty tab-separated fields: $line"
    }
    val access =
        requireNotNull(
            value =
                EdgeAccess.entries.firstOrNull {
                    it.label == fields[5]
                },
        ) { "$EDGE_MANIFEST_PATH line $lineNumber has an unknown access kind: ${fields[5]}" }
    require(value = ownerPattern.matches(input = fields[6])) {
        "$EDGE_MANIFEST_PATH line $lineNumber needs an owner id from docs/talkative-code.md: ${fields[6]}"
    }
    return ManifestRow(
        edge =
            Edge(
                consumer = fields[0],
                provider = fields[1],
                sourceSet = fields[2],
                variant = fields[3],
                signature = fields[4],
                access = access,
            ),
        owner = fields[6],
        reason = fields[7],
    )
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
    val name = calleeName(call = call)
    if (name == null || name == PROJECT_CALL || name in notationWrappers) {
        return emptyList()
    }
    val providers =
        call.valueArguments
            .filter { argument -> argumentName(argument = argument).let { it == null || it == NOTATION_ARGUMENT } }
            .mapNotNull { argument -> argument.getArgumentExpression()?.let(block = ::notationProvider) }
    if (providers.isEmpty()) {
        return emptyList()
    }
    val placement = placement(call = call, name = name) ?: return emptyList()
    return providers.map { provider ->
        Edge(
            consumer = module,
            provider = provider,
            sourceSet = placement.sourceSet,
            variant = placement.configuration,
            signature = NOT_APPLICABLE,
            access = EdgeAccess.MODULE,
        )
    }
}

// `dependencies.add(...)`, with or without a receiver, reaches the project dependencies from any
// block; every other call counts only inside a `dependencies {}` block.
private fun placement(
    call: KtCallExpression,
    name: String,
): Placement? {
    if (name != ADD_CALL) {
        return dependenciesBlockSourceSet(call = call)?.let { Placement(configuration = name, sourceSet = it) }
    }
    val configuration = addConfiguration(call = call)
    return if (receiverSelectorName(call = call) == DEPENDENCIES_BLOCK) {
        Placement(configuration = configuration, sourceSet = MAIN_SOURCE_SET)
    } else {
        dependenciesBlockSourceSet(call = call)?.let { Placement(configuration = configuration, sourceSet = it) }
    }
}

// The innermost enclosing `dependencies {}` block: `commonMain.dependencies` names its source set.
private fun dependenciesBlockSourceSet(call: KtCallExpression): String? {
    val block =
        call.parents.filterIsInstance<KtCallExpression>().firstOrNull {
            calleeName(call = it) == DEPENDENCIES_BLOCK && it.lambdaArguments.isNotEmpty()
        } ?: return null
    return receiverOf(call = block) ?: MAIN_SOURCE_SET
}

private fun addConfiguration(call: KtCallExpression): String {
    val argument =
        call.valueArguments.firstOrNull { argumentName(argument = it) == CONFIGURATION_ARGUMENT }
            ?: call.valueArguments.firstOrNull { argumentName(argument = it) == null }
    val expression = argument?.getArgumentExpression()
    return if (expression is KtStringTemplateExpression) {
        literalText(literal = expression) ?: UNKNOWN
    } else {
        UNKNOWN
    }
}

private fun notationProvider(expression: KtExpression): String? =
    when (expression) {
        is KtDotQualifiedExpression -> {
            accessorPath(expression = expression)
        }

        is KtCallExpression -> {
            if (calleeName(call = expression) in notationWrappers) {
                expression.valueArguments
                    .singleOrNull()
                    ?.getArgumentExpression()
                    ?.let(block = ::notationProvider)
            } else {
                projectPath(call = expression)
            }
        }

        is KtStringTemplateExpression -> {
            coordinateArtifact(literal = expression)
        }

        else -> {
            null
        }
    }

// `projects.vektorCore` names `vektor-core`; nested accessors name nested project paths.
private fun accessorPath(expression: KtDotQualifiedExpression): String? {
    val segments = nameChain(expression = expression)
    return if (segments != null && segments.size > 1 && segments.first() == PROJECTS_ACCESSOR) {
        segments.drop(n = 1).joinToString(separator = "/", transform = ::kebabCase)
    } else {
        null
    }
}

// `project(":path")` with a literal path; a computed path names no project the scanner can trust.
private fun projectPath(call: KtCallExpression): String? {
    if (calleeName(call = call) != PROJECT_CALL) {
        return null
    }
    val argument =
        call.valueArguments.firstOrNull { argumentName(argument = it) == PATH_ARGUMENT }
            ?: call.valueArguments.firstOrNull { argumentName(argument = it) == null }
    val expression = argument?.getArgumentExpression()
    val path =
        if (expression is KtStringTemplateExpression) {
            literalText(literal = expression)
        } else {
            null
        }
    return if (path != null && path.startsWith(char = ':')) {
        path.removePrefix(prefix = ":").replace(oldChar = ':', newChar = '/')
    } else {
        null
    }
}

// A coordinate whose leading `group:artifact` is literal; the version may be interpolated.
private fun coordinateArtifact(literal: KtStringTemplateExpression): String? {
    val prefix =
        literal.entries.takeWhile { it is KtLiteralStringTemplateEntry }.joinToString(
            separator = "",
        ) { it.text }
    val match =
        coordinatePrefix.find(input = prefix) ?: if (literal.hasInterpolation()) {
            null
        } else {
            coordinateWhole.find(input = prefix)
        }
    return match?.groupValues?.get(index = 1)
}

private fun calleeName(call: KtCallExpression): String? =
    when (val callee = call.calleeExpression) {
        is KtNameReferenceExpression -> callee.getReferencedName()
        is KtStringTemplateExpression -> literalText(literal = callee)
        else -> null
    }

private fun receiverOf(call: KtCallExpression): String? {
    val parent = call.parent
    return if (parent is KtDotQualifiedExpression && parent.selectorExpression == call) {
        nameChain(expression = parent.receiverExpression)?.joinToString(separator = ".")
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
            listOf(element = expression.getReferencedName())
        }

        is KtDotQualifiedExpression -> {
            val selector = expression.selectorExpression
            if (selector is KtNameReferenceExpression) {
                nameChain(expression = expression.receiverExpression)?.plus(element = selector.getReferencedName())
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
        literal.entries.joinToString(separator = "") { it.text }
    }

private fun importAliases(source: Source): Map<String, String> =
    source.psi.importDirectives
        .mapNotNull { directive -> directive.aliasName?.let { alias -> alias to importPath(element = directive) } }
        .toMap()

private fun compilationBefore(
    text: String,
    offset: Int,
): String =
    compilationName
        .findAll(input = text.substring(startIndex = 0, endIndex = offset))
        .lastOrNull()
        ?.groupValues
        ?.get(index = 1) ?: UNKNOWN

private fun kebabCase(accessor: String): String = accessor.replace(regex = upperCase) { "-${it.value.lowercase()}" }

private fun reachesInternals(
    module: String,
    declaration: Declaration,
    friends: Set<FriendPair>,
): Boolean =
    declaration.module != module &&
        (
            isInternalPackage(name = declaration.packageName) ||
                (declaration.isInternal && FriendPair(consumer = module, provider = declaration.module) in friends)
        )

private fun isInternalPackage(name: String): Boolean = "internal" in name.split('.')

private fun declarations(source: Source): List<Declaration> {
    val packageName = source.psi.packageFqName.asString()
    return source.psi.collectDescendantsOfType<KtNamedDeclaration>(predicate = ::isReachableDeclaration).mapNotNull { declaration ->
        val fqName = declaration.fqName?.asString() ?: return@mapNotNull null
        val name = declaration.name ?: return@mapNotNull null
        Declaration(
            module = moduleOf(path = source.path),
            fqName = fqName.replace(oldValue = COMPANION_SEGMENT, newValue = "."),
            name = name,
            packageName = packageName,
            isTopLevel = declaration.parent is KtFile,
            // An internal constructor does not hide the properties it declares; an internal class hides its members.
            isInternal =
                isMarkedInternal(owner = declaration) ||
                    declaration.parentsWithSelf.filterIsInstance<KtClassOrObject>().any(predicate = ::isMarkedInternal),
            isMarkedInternal = isMarkedInternal(owner = declaration),
            ownerName =
                declaration.parentsWithSelf
                    .drop(n = 1)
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
        declaration.parentsWithSelf.filterIsInstance<KtClassOrObject>().none {
            it.hasModifier(
                KtTokens.PRIVATE_KEYWORD,
            )
        }
}

// Fully qualified names a file can reach without a receiver: imports, star-imported and
// same-package top-level names, and qualified expressions or types spelled in full.
private fun referencedNames(source: Source): Set<String> {
    val imports = source.psi.importDirectives
    val starPackages =
        imports.filter { it.isAllUnder }.map(transform = ::importPath) + source.psi.packageFqName.asString()
    val explicit = imports.filterNot { it.isAllUnder }.map(transform = ::importPath)
    val names = simpleNames(source = source)
    val qualified = qualifiedReferences(source = source).flatMap { reference -> prefixes(name = reference.name) }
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
    return (2..segments.size).map { segments.take(n = it).joinToString(separator = ".") }
}

private fun packageReferences(source: Source): List<Reference> =
    source.psi.importDirectives.map { Reference(element = it, name = importPath(element = it)) } +
        qualifiedReferences(source = source)

private fun qualifiedReferences(source: Source): List<Reference> {
    val expressions =
        source.psi.collectDescendantsOfType<KtDotQualifiedExpression> { expression ->
            val parent = expression.parent
            !expression.isInsideImport() && expression.parentsWithSelf.none { it is KtPackageDirective } &&
                !(parent is KtDotQualifiedExpression && parent.receiverExpression == expression)
        }
    val types =
        source.psi.collectDescendantsOfType<KtUserType> { type ->
            !type.isInsideImport() &&
                type.parent !is KtUserType
        }
    return (expressions + types).mapNotNull { element ->
        val name = qualifiedName.find(input = element.text.filterNot(predicate = Char::isWhitespace))?.value
        if (name != null && qualifiedRoots.any { name.startsWith(prefix = it) }) {
            Reference(element = element, name = name)
        } else {
            null
        }
    }
}

private fun rolePackage(name: String): RolePackage? {
    val match = rolePattern.find(input = name) ?: return null
    val role =
        when (match.groupValues[1]) {
            "domain" -> Role.DOMAIN
            "inbound" -> Role.INBOUND
            "di" -> Role.DI
            else -> Role.OUTBOUND
        }
    return RolePackage(
        prefix = name.substring(startIndex = 0, endIndex = match.range.last + 1),
        role = role,
        supermodule = name.substring(startIndex = 0, endIndex = match.range.first).removeSuffix(suffix = ".internal"),
    )
}
