package knotary.architecture

import com.lemonappdev.konsist.api.KoModifier
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoFunctionDeclaration
import com.lemonappdev.konsist.api.declaration.KoObjectDeclaration
import com.lemonappdev.konsist.api.declaration.combined.KoClassAndObjectDeclaration
import com.lemonappdev.konsist.api.provider.KoConstructorProvider
import knotary.buildlogic.rules.IMMUTABLE_COLLECTIONS_IMPORT_PREFIX
import knotary.buildlogic.rules.immutableCollectionsEnabled
import kotlin.test.Test
import kotlin.test.assertTrue

internal object LayerPlacementChecks {
    private val domainAllowedPrefix = listOf("kotlin.", "arrow.core.", "kotlinx.coroutines.flow.")
    private val forbiddenCoreScheduling =
        listOf(
            "kotlinx.coroutines.CoroutineScope",
            "kotlinx.coroutines.Dispatchers",
            "kotlinx.coroutines.GlobalScope",
            "kotlinx.coroutines.launch",
            "kotlinx.coroutines.async",
            "kotlinx.coroutines.delay",
            "kotlinx.coroutines.runBlocking",
        )
    private val rawMutableArrays =
        listOf(
            "ByteArray",
            "IntArray",
            "FloatArray",
            "DoubleArray",
            "ShortArray",
            "LongArray",
            "CharArray",
            "BooleanArray",
            "Array<",
        )
    private val typeName = Regex(pattern = """[A-Za-z_][\w.]*""")
    private const val KOIN_PREFIX = "org.koin."
    private const val DAGGER_PREFIX = "dagger."
    private val diPrefixes =
        listOf(
            KOIN_PREFIX,
            "me.tatarka.inject.",
            "dev.zacsweers.metro.",
            DAGGER_PREFIX,
            "javax.inject.",
            "jakarta.inject.",
            "org.kodein.",
        )

    /**
     * A DI name written in full in the code, such as `org.koin.compose.koinInject`. Of Dagger only one that reaches a
     * type, `dagger.Module`: a value may be called `dagger` too (`dagger.length`).
     */
    private val diName =
        Regex(
            pattern =
                diPrefixes.joinToString(separator = "|", prefix = """(?<![\w.])(?:""", postfix = """)[\w.]*""") {
                    when (it) {
                        DAGGER_PREFIX -> """dagger\.(?=(?:[a-z]\w*\.)*[A-Z])"""
                        else -> Regex.escape(literal = it)
                    }
                },
        )

    /** The one DI import of a feature's presentation module: its Destination gets its ViewModel with it
     * (cookbook: AndroidX ViewModels and Destinations).
     */
    private const val DESTINATION_DI_IMPORT = "org.koin.compose.viewmodel.koinViewModel"
    private const val PARAMETERS_OF_IMPORT = "org.koin.core.parameter.parametersOf"
    private val koinViewModelWord = Regex(pattern = """\bkoinViewModel\b""")
    private val parametersOfWord = Regex(pattern = """\bparametersOf\b""")
    private val destinationName = Regex(pattern = """[A-Z]\w*Destination""")
    private val thirdPartyFacadeBlacklist =
        listOf(
            "android.",
            "platform.",
            "kotlinx.serialization.",
            "org.koin.",
            "io.ktor.",
        )

    private fun allowedPrefixes(immutableCollections: Boolean): List<String> =
        if (immutableCollections) {
            domainAllowedPrefix + IMMUTABLE_COLLECTIONS_IMPORT_PREFIX
        } else {
            domainAllowedPrefix
        }

    /** Core (LP-03, LP-04) + kmp pack (KM-01). */
    public fun checkDomainAndCorePurity(
        files: List<KoFileDeclaration>,
        immutableCollections: Boolean = immutableCollectionsEnabled(),
    ): List<Offence> =
        files.flatMap { file ->
            val info = ScopeHelpers.classifyFile(file = file) ?: return@flatMap emptyList()
            if (info.zone != Zone.DOMAIN && info.tier != Tier.CORE) {
                return@flatMap emptyList()
            }
            val rel = ScopeHelpers.relPath(file = file)
            val ownPrefix = info.canonicalPackage
            val prefixes = allowedPrefixes(immutableCollections = immutableCollections)
            val offences = mutableListOf<Offence>()
            for (imp in file.imports) {
                val name = imp.name
                val ok =
                    name.startsWith(prefix = ownPrefix) ||
                        info.corePackages.any { name.startsWith(prefix = "$it.") } ||
                        prefixes.any { name.startsWith(prefix = it) }
                if (!ok) {
                    val code =
                        if (info.tier == Tier.CORE) {
                            "LP-04"
                        } else {
                            "LP-03"
                        }
                    offences += Offence(path = rel, what = "$code forbidden import '$name'")
                }
                if (info.tier == Tier.CORE && forbiddenCoreScheduling.any { name.startsWith(prefix = it) }) {
                    offences +=
                        Offence(path = rel, what = "LP-04 coroutine scheduling import '$name' forbidden in core-*")
                }
            }
            val hasExpectActual =
                file
                    .classes(
                        includeNested = true,
                    ).any { it.hasModifier(modifier = KoModifier.EXPECT, KoModifier.ACTUAL) } ||
                    file
                        .functions(
                            includeNested = true,
                        ).any { it.hasModifier(modifier = KoModifier.EXPECT, KoModifier.ACTUAL) }
            if (hasExpectActual) {
                offences += Offence(path = rel, what = "KM-01 expect/actual forbidden in domain and core-*")
            }
            offences
        }

    /** Core (LP-02): use cases live in `:domain`, and none takes another. */
    public fun checkUseCasePlacement(files: List<KoFileDeclaration>): List<Offence> {
        val known =
            files.filter {
                val module = ScopeHelpers.classifyFile(file = it)
                module != null && module.tier != Tier.SAMPLE
            }
        val contracts =
            known
                .flatMap { it.interfaces(includeNested = true) }
                .filter { type -> type.functions(includeNested = false).any { isCall(function = it) } }
                .associate { it.fullyQualifiedName.orEmpty() to zoneOf(file = it.containingFile) }
        val (inside, outside) =
            known
                .flatMap { it.classesAndObjects(includeNested = true) }
                .filter { isUseCase(declaration = it, contracts = contracts) }
                .partition { zoneOf(file = it.containingFile) == Zone.DOMAIN }
        val useCases = inside.mapNotNull { it.fullyQualifiedName }.toSet()
        return outside.map { cls ->
            Offence(
                path = ScopeHelpers.relPath(file = cls.containingFile),
                what = "use-case invoke class '${cls.name}' outside :domain",
            )
        } + inside.flatMap { takenUseCases(useCase = it, useCases = useCases) }
    }

    /** Kotlin takes `operator` over from the interface. An adapter may implement what others call like a function. */
    private fun isUseCase(
        declaration: KoClassAndObjectDeclaration,
        contracts: Map<String, Zone?>,
    ): Boolean {
        val names = TypeNames(file = declaration.containingFile, declared = contracts.keys)
        val zones =
            declaration
                .parents()
                .map { names.resolve(word = it.name.substringBefore(delimiter = '<')) }
                .filter { it in contracts }
                .map { contracts[it] }
        val isAdapter =
            zoneOf(file = declaration.containingFile) == Zone.OUTBOUND &&
                zones.any { it == Zone.DOMAIN || it == Zone.IN_FACADE }
        val isFactory = (declaration as? KoObjectDeclaration)?.hasCompanionModifier == true
        return !isAdapter && !isFactory &&
            declaration.functions(includeNested = false).any {
                isCall(function = it) || (it.name == "invoke" && it.hasOverrideModifier && zones.isNotEmpty())
            }
    }

    private fun isCall(function: KoFunctionDeclaration): Boolean =
        function.name == "invoke" && function.hasOperatorModifier

    private fun zoneOf(file: KoFileDeclaration): Zone? = ScopeHelpers.classifyFile(file = file)?.zone

    private fun takenUseCases(
        useCase: KoClassAndObjectDeclaration,
        useCases: Set<String>,
    ): List<Offence> {
        val names = TypeNames(file = useCase.containingFile, declared = useCases)
        return (useCase as? KoConstructorProvider)
            ?.constructors
            .orEmpty()
            .flatMap { it.parameters }
            .filter { taken ->
                typeName.findAll(input = taken.type.text).any { names.resolve(word = it.value) in useCases }
            }.map {
                Offence(
                    path = ScopeHelpers.relPath(file = useCase.containingFile),
                    what = "use case '${useCase.name}' takes '${it.name}: ${it.type.text}'",
                )
            }
    }

    /** Core (LP-06): DI outside the assembly and the shape of an adapter's `di` package, under one ledger. */
    public fun checkDi(files: List<KoFileDeclaration>): List<Offence> {
        val placed = files.filterNot { ScopeHelpers.classifyFile(file = it)?.tier == Tier.SAMPLE }
        return checkDiConfinement(files = placed) + DiPackageShapeChecks.check(files = placed)
    }

    /** Core (LP-06): DI imports, and DI names written in full, outside the assembly. */
    public fun checkDiConfinement(files: List<KoFileDeclaration>): List<Offence> =
        files.flatMap { file ->
            val info = ScopeHelpers.classifyFile(file = file) ?: return@flatMap emptyList()
            val rel = ScopeHelpers.relPath(file = file)
            val code = codeOf(file = file)
            if (info.zone == Zone.ROOT_ASSEMBLY || info.tier == Tier.APP) {
                return@flatMap koinViewModelOutsideDestinations(file = file, info = info, code = code) +
                    parametersOfOutsideKoinViewModel(file = file, info = info, code = code)
            }
            val imports = file.imports.map { imp -> imp.alias?.let { "${imp.name} as ${it.name}" } ?: imp.name }
            val written = diName.findAll(input = code).map { it.value }.toList()
            imports
                .filterNot { mayName(name = it, file = file, info = info) }
                .map { Offence(path = rel, what = "DI import '$it' outside assembly") } +
                written
                    .filterNot { mayName(name = it, file = file, info = info) }
                    .map { Offence(path = rel, what = "DI name '$it' outside assembly") } +
                koinViewModelOutsideDestinations(file = file, info = info, code = code) +
                parametersOfOutsideKoinViewModel(file = file, info = info, code = code)
        }

    /** No DI, Koin in an adapter's `di` package, or the `koinViewModel` of a feature's presentation, not renamed. */
    private fun mayName(
        name: String,
        file: KoFileDeclaration,
        info: SourceModuleInfo,
    ): Boolean =
        diPrefixes.none { name.startsWith(prefix = it) } ||
            (
                name.startsWith(prefix = KOIN_PREFIX) && info.zone in ScopeHelpers.adapterZones &&
                    file.packagee?.name == "${info.canonicalPackage}.${ScopeHelpers.DI_PACKAGE}"
            ) ||
            (name == DESTINATION_DI_IMPORT && isFeaturePresentation(info = info)) ||
            (
                name == PARAMETERS_OF_IMPORT &&
                    isFeaturePresentation(info = info) &&
                    file.functions().any { isDestination(function = it) }
            )

    private fun isFeaturePresentation(info: SourceModuleInfo): Boolean =
        info.tier == Tier.FEATURE && info.zone == Zone.IN_PRESENTATION

    /** Without comments, strings, the package line and the imports. */
    private fun codeOf(file: KoFileDeclaration): String =
        Blank
            .strip(source = file.text)
            .lineSequence()
            .filterNot { line -> listOf("package ", "import ").any { line.trimStart().startsWith(prefix = it) } }
            .joinToString(separator = "\n")

    /** In a feature's `:in-presentation`, `koinViewModel` belongs only in a `@Composable` Destination body. */
    private fun koinViewModelOutsideDestinations(
        file: KoFileDeclaration,
        info: SourceModuleInfo,
        code: String,
    ): List<Offence> {
        if (info.tier != Tier.FEATURE || info.zone !in setOf(Zone.IN_PRESENTATION, Zone.ROOT_ASSEMBLY)) {
            return emptyList()
        }
        val inDestinations =
            file
                .functions()
                .filter { isDestination(function = it) }
                .sumOf { destinationCalls(function = it) }
        val outside = koinViewModelWord.findAll(input = code).count() - inDestinations
        return List(size = outside) {
            Offence(path = ScopeHelpers.relPath(file = file), what = "koinViewModel outside a Destination")
        }
    }

    private fun destinationCalls(function: KoFunctionDeclaration): Int =
        koinViewModelWord.findAll(input = Blank.strip(source = function.body.orEmpty())).count() -
            function.localFunctions.sumOf { koinViewModelWord.findAll(input = Blank.strip(source = it.text)).count() }

    private fun isDestination(function: KoFunctionDeclaration): Boolean =
        destinationName.matches(input = function.name) &&
            function.annotations.any { it.name.substringAfterLast(delimiter = '.') == "Composable" }

    /** In a Destination's `:in-presentation`, `parametersOf` belongs only inside the lambda of `koinViewModel`. */
    private fun parametersOfOutsideKoinViewModel(
        file: KoFileDeclaration,
        info: SourceModuleInfo,
        code: String,
    ): List<Offence> {
        val destinationFile =
            isFeaturePresentation(info = info) && file.functions().any { isDestination(function = it) }
        val assembly = info.tier == Tier.FEATURE && info.zone == Zone.ROOT_ASSEMBLY
        if (!destinationFile && !assembly) {
            return emptyList()
        }
        val lambdas =
            if (destinationFile) {
                koinViewModelLambdaRanges(code = code)
            } else {
                emptyList()
            }
        val outside =
            parametersOfWord.findAll(input = code).count { match -> lambdas.none { match.range.first in it } }
        return List(size = outside) {
            Offence(path = ScopeHelpers.relPath(file = file), what = "parametersOf outside a koinViewModel lambda")
        }
    }

    /** The `{ ... }` lambdas that are arguments of a `koinViewModel` call: trailing or inside its parentheses. */
    private fun koinViewModelLambdaRanges(code: String): List<IntRange> =
        koinViewModelWord
            .findAll(input = code)
            .flatMap { match -> lambdaRangesOfCall(code = code, after = match.range.last + 1) }
            .toList()

    private fun lambdaRangesOfCall(
        code: String,
        after: Int,
    ): List<IntRange> {
        var index = skipBlanks(code = code, from = after)
        if (index < code.length && code[index] == '<') {
            index = skipBalanced(code = code, from = index, open = '<', close = '>')
            index = skipBlanks(code = code, from = index)
        }
        val ranges = mutableListOf<IntRange>()
        if (index < code.length && code[index] == '(') {
            val end = skipBalanced(code = code, from = index, open = '(', close = ')')
            ranges += braceRangesIn(code = code, from = index + 1, to = end - 1)
            index = skipBlanks(code = code, from = end)
        }
        if (index < code.length && code[index] == '{') {
            val end = skipBalanced(code = code, from = index, open = '{', close = '}')
            ranges += index until end
        }
        return ranges
    }

    private fun braceRangesIn(
        code: String,
        from: Int,
        to: Int,
    ): List<IntRange> {
        val ranges = mutableListOf<IntRange>()
        var index = from
        while (index < to && index < code.length) {
            if (code[index] == '{') {
                val end = skipBalanced(code = code, from = index, open = '{', close = '}')
                ranges += index until end
                index = end
            } else {
                index += 1
            }
        }
        return ranges
    }

    private fun skipBalanced(
        code: String,
        from: Int,
        open: Char,
        close: Char,
    ): Int {
        var depth = 0
        var index = from
        while (index < code.length) {
            if (code[index] == open) {
                depth += 1
            } else if (code[index] == close) {
                depth -= 1
                if (depth == 0) {
                    return index + 1
                }
            }
            index += 1
        }
        return code.length
    }

    private fun skipBlanks(
        code: String,
        from: Int,
    ): Int {
        var index = from
        while (index < code.length && code[index].isWhitespace()) {
            index += 1
        }
        return index
    }

    /** Core (BP-01, BP-02, BP-04). */
    public fun checkFacadeBoundaries(
        files: List<KoFileDeclaration>,
        immutableCollections: Boolean = immutableCollectionsEnabled(),
    ): List<Offence> =
        files.flatMap { file ->
            val info = ScopeHelpers.classifyFile(file = file) ?: return@flatMap emptyList()
            val rel = ScopeHelpers.relPath(file = file)
            val offences = mutableListOf<Offence>()
            if (info.zone == Zone.IN_FACADE || info.zone == Zone.ROOT_ASSEMBLY) {
                for (cls in file.classes(includeNested = false)) {
                    if (cls.name.startsWith(prefix = "Default") && cls.name.endsWith(suffix = "Facade") &&
                        !cls.hasInternalModifier
                    ) {
                        offences += Offence(path = rel, what = "BP-04 '${cls.name}' must be internal")
                    }
                }
            }
            val isDi = file.packagee?.name == "${info.canonicalPackage}.${ScopeHelpers.DI_PACKAGE}"
            if (info.zone == Zone.IN_FACADE && !isDi) {
                offences +=
                    checkFacadeContracts(file = file, rel = rel, immutableCollections = immutableCollections)
            }
            offences
        }

    private fun checkFacadeContracts(
        file: KoFileDeclaration,
        rel: String,
        immutableCollections: Boolean,
    ): List<Offence> {
        val offences = mutableListOf<Offence>()
        for (iface in file.interfaces(includeNested = false)) {
            for (fn in iface.functions(includeNested = false)) {
                val ret = fn.returnType?.text.orEmpty()
                if (rawMutableArrays.any { it in ret }) {
                    offences +=
                        Offence(
                            path = rel,
                            what = "BP-02 raw mutable array '$ret' returned by '${iface.name}.${fn.name}'",
                        )
                }
                for (param in fn.parameters) {
                    val pType = param.type.text
                    if (rawMutableArrays.any { it in pType }) {
                        val msg =
                            "BP-02 raw mutable array '$pType' param '${param.name}' " +
                                "on '${iface.name}.${fn.name}'"
                        offences += Offence(path = rel, what = msg)
                    }
                }
            }
        }
        val blacklist =
            if (immutableCollections) {
                thirdPartyFacadeBlacklist
            } else {
                thirdPartyFacadeBlacklist + IMMUTABLE_COLLECTIONS_IMPORT_PREFIX
            }
        for (imp in file.imports) {
            if (blacklist.any { imp.name.startsWith(prefix = it) }) {
                offences += Offence(path = rel, what = "BP-01 third-party import '${imp.name}' leaked in :in-facade")
            }
        }
        return offences
    }
}

class LayerPlacementTest {
    private val prodFiles: List<KoFileDeclaration> = ScopeHelpers.productionFiles()

    @Test
    fun `FV-04 production file scope is non-empty`() {
        assertTrue(actual = prodFiles.isNotEmpty(), message = "FV-04: Expected non-empty production Kotlin file scope")
    }

    @Test
    fun `LP-02 stateless invoke use cases live only in domain and take no other`() {
        assertNone(
            rule = "LP-02: operator fun invoke use cases live only in :domain, and none takes another",
            offences = LayerPlacementChecks.checkUseCasePlacement(files = prodFiles),
            where = ".claude/rules/02-layer-placement.md",
        )
    }

    @Test
    fun `LP-03 and LP-04 domain and core imports stay pure and expect-actual free`() {
        assertNone(
            rule = "LP-03: Domain and core-* must obey the strict pure import allowlist (LP-03, LP-04, KM-01)",
            offences = LayerPlacementChecks.checkDomainAndCorePurity(files = prodFiles),
            where = ".claude/rules/02-layer-placement.md",
        )
    }

    @Test
    fun `LP-06 DI stays in the assembly, an adapter's di package and a feature's Destinations`() {
        assertNone(
            rule =
                "LP-06: DI only in supermodule roots and :app; Koin in an adapter's di package, which declares " +
                    "only top-level module { } values and qualifiers, and koinViewModel in a feature's Destination",
            offences = LayerPlacementChecks.checkDi(files = prodFiles),
            where = ".claude/rules/02-layer-placement.md",
        )
    }

    @Test
    fun `BP-01 facade boundaries stay clean`() {
        assertNone(
            rule = "BP-01: Public :in-facade must hide Default*Facade and avoid raw arrays/3p types",
            offences = LayerPlacementChecks.checkFacadeBoundaries(files = prodFiles),
            where = ".claude/rules/kotlin-contracts.md",
        )
    }

    @Test
    fun `LP-08 adapters apply no domain limits, build no domain entities and build no commands`() {
        val adapters =
            prodFiles.filter { file ->
                ScopeHelpers.classifyFile(file = file)?.zone in ScopeHelpers.adapterZones
            }
        val domainTypeFiles =
            prodFiles.filter { file ->
                val module = ScopeHelpers.classifyFile(file = file)
                module?.zone == Zone.DOMAIN || module?.tier == Tier.CORE
            }
        assertTrue(
            actual = adapters.isNotEmpty(),
            message = "FV-04: Expected non-empty adapter file scope",
        )
        assertTrue(
            actual = domainTypeFiles.isNotEmpty(),
            message = "FV-04: Expected non-empty domain type file scope",
        )
        assertNone(
            rule = "LP-08: Adapters apply no domain limits, build no domain entities and build no commands",
            offences = DomainLogicChecks.check(files = prodFiles),
            where = ".claude/rules/02-layer-placement.md",
        )
    }
}
