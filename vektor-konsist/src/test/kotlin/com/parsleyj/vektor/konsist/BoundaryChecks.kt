package com.parsleyj.vektor.konsist

import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtCatchClause
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtTryExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType

private val broadCatchBoundaries: Set<String> =
    setOf(
        // Platform image decoder converts third-party decoding failures to a nullable result.
        element = "infra-draw/src/skikoMain/kotlin/com/parsleyj/vektor/infra/draw/assembly/PlatformImageDecoding.skiko.kt",
    )

internal fun exceptionHandlers(source: Source): List<Finding> =
    source.psi.collectDescendantsOfType<KtCatchClause>().flatMap { clause ->
        val type =
            clause.catchParameter
                ?.typeReference
                ?.text
                .orEmpty()
        val body = clause.catchBody as? KtBlockExpression
        val isBroad =
            importedName(source = source, name = type).substringAfterLast(delimiter = '.') in
                setOf("Exception", "Throwable")
        listOfNotNull(
            if (body != null && body.statements.isEmpty()) {
                Finding(element = clause, reason = "empty-catch", identity = type)
            } else {
                null
            },
            if (isBroad &&
                source.path !in broadCatchBoundaries &&
                !isNestedSvgParseBoundary(source = source, clause = clause, type = type) &&
                !isResolverReadBoundary(source = source, clause = clause, type = type) &&
                !isAssetFailureBoundary(source = source, clause = clause, type = type)
            ) {
                Finding(element = clause, reason = "broad-catch", identity = type)
            } else {
                null
            },
        )
    }

private fun isNestedSvgParseBoundary(
    source: Source,
    clause: KtCatchClause,
    type: String,
): Boolean {
    // The nested-SVG parse binding maps parser failures to an unparseable result (an unresolved image).
    val path =
        "feature-rasterize/out-render/src/commonMain/kotlin/com/parsleyj/vektor/feature/rasterize/outbound/render/" +
            "NestedSvgBindings.kt"
    if (source.path != path || type != "Exception") {
        return false
    }
    val function = clause.getStrictParentOfType<KtNamedFunction>() ?: return false
    val attempt = clause.parent as? KtTryExpression ?: return false
    return function.fqName?.asString() ==
        "com.parsleyj.vektor.feature.rasterize.outbound.render.VektorNestedSvgParser.parse" &&
        function.valueParameters
            .singleOrNull()
            ?.typeReference
            ?.text == "String" &&
        attempt.tryBlock.statements
            .singleOrNull()
            ?.text in setOf("NestedParse.Parsed(parser(text))", "NestedParse.Parsed(doc = parser(text))") &&
        attempt.catchClauses.size == 1 &&
        attempt.finallyBlock == null &&
        (clause.catchBody as? KtBlockExpression)?.statements?.singleOrNull()?.text == "NestedParse.Unparseable"
}

// The JVM benchmark's monotonic-clock adapter: elapsed time is the measurement itself, and the
// harness receives this clock by injection. Only this exact declaration and body are exempt.
private const val MONOTONIC_CLOCK_ADAPTER = "com.parsleyj.vektor.perf.SystemMonotonicClock.nanos"
private const val MONOTONIC_CLOCK_BODY = "System.nanoTime()"
private const val NANO_TIME = "System.nanoTime"

private fun isResolverReadBoundary(
    source: Source,
    clause: KtCatchClause,
    type: String,
): Boolean {
    // The asset source binding rethrows the resolver's own cancellation first, then reports any
    // other resolver exception as a failed read carrying that exception.
    val path = "shared-render/out-assets/src/commonMain/kotlin/com/parsleyj/vektor/shared/render/outbound/assets/AssetBindings.kt"
    if (source.path != path || type != "Exception") {
        return false
    }
    val function = clause.getStrictParentOfType<KtNamedFunction>() ?: return false
    val attempt = clause.parent as? KtTryExpression ?: return false
    val catches = attempt.catchClauses
    val cancellation = catches.firstOrNull() ?: return false
    val cancellationBody = (cancellation.catchBody as? KtBlockExpression)?.statements.orEmpty()
    val body = (clause.catchBody as? KtBlockExpression)?.statements.orEmpty()
    return function.fqName?.asString() == "com.parsleyj.vektor.shared.render.outbound.assets.ResolverAssetSource.readOnce" &&
        attempt.tryBlock.statements
            .singleOrNull()
            ?.text in setOf(
                "resolver.resolve(href)?.let(AssetRead::Found) ?: AssetRead.Missing",
                "resolver.resolve(href = href)?.let(block = AssetRead::Found) ?: AssetRead.Missing",
            ) &&
        catches.size == 2 &&
        attempt.finallyBlock == null &&
        catches.last() === clause &&
        importedName(
            source = source,
            name =
                cancellation.catchParameter
                    ?.typeReference
                    ?.text
                    .orEmpty(),
        ).substringAfterLast(delimiter = '.') == "CancellationException" &&
        cancellationBody.singleOrNull()?.text == "throw ${cancellation.catchParameter?.name}" &&
        body.singleOrNull()?.text in setOf(
            "AssetRead.Failed(${clause.catchParameter?.name})",
            "AssetRead.Failed(reason = ${clause.catchParameter?.name})",
        )
}

internal const val ASSET_LOADING_PATH: String =
    "shared-render/out-assets/src/commonMain/kotlin/com/parsleyj/vektor/shared/render/outbound/assets/LoadImage.kt"

private fun isAssetFailureBoundary(
    source: Source,
    clause: KtCatchClause,
    type: String,
): Boolean {
    // An application's resolver or decoder can throw anything, a browser error (no Exception on JS) included, and
    // every failure is an unresolved image. Errors are rethrown first. The catch also takes a
    // CancellationException, so before anything else it must end with the caller when that is cancelled.
    // A warning sent inside the try would turn a failing onIssue into a failed image.
    if (source.path != ASSET_LOADING_PATH || type != "Throwable") {
        return false
    }
    val function = clause.getStrictParentOfType<KtNamedFunction>() ?: return false
    val attempt = clause.parent as? KtTryExpression ?: return false
    val firstCatch = attempt.catchClauses.first().text
    val firstStatement = (clause.catchBody as? KtBlockExpression)?.statements?.firstOrNull()
    return function.fqName?.asString() == "com.parsleyj.vektor.shared.render.outbound.assets.loadImage" &&
        firstCatch.replace(
            regex = Regex(pattern = "\\s+"),
            replacement = " ",
        ) == "catch (error: Error) { throw error }" &&
        importedName(source = source, name = "Error") == "Error" &&
        listOf("warn(", "onIssue(").none { it in attempt.tryBlock.text } &&
        firstStatement?.text == "currentCoroutineContext().ensureActive()"
}

internal fun coroutineGlobals(source: Source): List<Finding> =
    forbiddenReferences(source = source) { name ->
        val simpleName = name.substringAfterLast(delimiter = '.')
        simpleName == "GlobalScope" || simpleName == "Dispatchers" ||
            name.startsWith(prefix = "kotlinx.coroutines.Dispatchers.") ||
            (simpleName == "runBlocking" && !source.isTestSource)
    }

private const val SECURE_RANDOM = "SecureRandom"
private const val THREAD_LOCAL_RANDOM = "ThreadLocalRandom"
private const val SHUFFLE = "shuffle"
private const val RANDOM = "Random"

private val ambientSources: Set<String> =
    setOf(
        "Clock.System",
        "Random.Default",
        "Random.Companion",
        "UUID.randomUUID",
        "Uuid.random",
        "currentTimeMillis",
        NANO_TIME,
        "TimeSource.Monotonic",
        "Instant.now",
        "Math.random",
        SECURE_RANDOM,
        THREAD_LOCAL_RANDOM,
    )
private val ambientRandomMethod: Regex = Regex(pattern = "(?:.*\\.)?Random(?:\\.(?:Default|Companion))?\\.next\\w*")
private val defaultRandomExtensions: Set<String> = setOf("shuffled", "random", SHUFFLE)

internal fun nondeterministicGlobals(source: Source): List<Finding> =
    forbiddenReferences(source = source, forbiddenCall = ::usesAmbientRandomCall, forbidden = ::usesAmbientSource)
        .filterNot(predicate = ::isMonotonicClockAdapter)

private fun isMonotonicClockAdapter(finding: Finding): Boolean {
    val function = finding.element.getStrictParentOfType<KtNamedFunction>() ?: return false
    return (finding.identity == NANO_TIME || finding.identity.endsWith(suffix = ".$NANO_TIME")) &&
        function.fqName?.asString() == MONOTONIC_CLOCK_ADAPTER &&
        function.bodyExpression?.text == MONOTONIC_CLOCK_BODY
}

private fun usesAmbientSource(name: String): Boolean =
    ambientSources.any { name == it || name.endsWith(suffix = ".$it") } || ambientRandomMethod.matches(input = name)

private fun usesAmbientRandomCall(
    name: String,
    call: KtCallExpression,
): Boolean =
    usesDefaultRandomExtension(name = name, call = call) || usesUnseededRandomConstructor(name = name, call = call)

private fun usesDefaultRandomExtension(
    name: String,
    call: KtCallExpression,
): Boolean =
    name.substringAfterLast(delimiter = '.') in defaultRandomExtensions && call.valueArguments.isEmpty() &&
        call.lambdaArguments.isEmpty()

// A zero-argument Random() constructor draws its seed from an ambient source; Random(seed) stays injected.
private fun usesUnseededRandomConstructor(
    name: String,
    call: KtCallExpression,
): Boolean =
    name.substringAfterLast(delimiter = '.') == RANDOM && call.valueArguments.isEmpty() &&
        call.lambdaArguments.isEmpty()

private fun forbiddenReferences(
    source: Source,
    forbiddenCall: (String, KtCallExpression) -> Boolean = { _, _ -> false },
    forbidden: (String) -> Boolean,
): List<Finding> {
    val imports =
        source.psi.importDirectives
            .filter { forbidden(importPath(element = it)) }
            .map { Finding(element = it, reason = "global-import") }
    val names =
        source.psi.collectDescendantsOfType<KtNameReferenceExpression> { !it.isInsideImport() }.mapNotNull { reference ->
            val name = importedName(source = source, name = reference.getReferencedName())
            val qualified = qualifiedSite(selector = reference)
            val receiver = qualified?.receiverExpression?.text.orEmpty()
            val qualifiedName =
                if (receiver.isNotEmpty()) {
                    "${importedName(source = source, name = receiver)}.$name"
                } else {
                    null
                }
            // Qualified calls have the reference inside the selector's call expression.
            val parentCall = reference.parent as? KtCallExpression
            val call =
                if (parentCall?.calleeExpression == reference) {
                    parentCall
                } else {
                    null
                }
            val receiverName = call?.let(block = ::qualifiedSite)?.receiverExpression?.text
            val qualifiedCall = receiverName?.let { "${importedName(source = source, name = it)}.$name" }
            val callable = reference.parent as? KtCallableReferenceExpression
            val callableName =
                if (callable?.callableReference == reference) {
                    callable.receiverExpression?.text?.let { "${importedName(source = source, name = it)}.$name" }
                } else {
                    null
                }
            val matchedName =
                listOfNotNull(qualifiedName, qualifiedCall, callableName, name).firstOrNull(predicate = forbidden)
                    ?: if (
                        call != null && forbiddenCall(name, call)
                    ) {
                        name
                    } else {
                        null
                    }
            if (matchedName != null) {
                Finding(element = reference, reason = "global-reference", identity = matchedName)
            } else {
                null
            }
        }
    return imports + names
}

internal fun qualifiedSite(selector: PsiElement): KtQualifiedExpression? {
    val site = selector.parent as? KtQualifiedExpression ?: return null
    return if (site.selectorExpression == selector) {
        site
    } else {
        null
    }
}
