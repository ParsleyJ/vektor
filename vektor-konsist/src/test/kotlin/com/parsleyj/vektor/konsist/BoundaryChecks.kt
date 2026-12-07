package com.parsleyj.vektor.konsist

import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtCatchClause
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

private val broadCatchBoundaries: Set<String> =
    setOf(
        // Platform image decoder converts third-party decoding failures to a nullable result.
        "vektor-render/src/skikoMain/kotlin/com/parsleyj/vektor/render/ImageDecoding.skiko.kt",
    )

internal fun exceptionHandlers(source: Source): List<Finding> =
    source.psi.collectDescendantsOfType<KtCatchClause>().flatMap { clause ->
        val type =
            clause.catchParameter
                ?.typeReference
                ?.text
                .orEmpty()
        val body = clause.catchBody as? KtBlockExpression
        val isBroad = importedName(source, type).substringAfterLast('.') in setOf("Exception", "Throwable")
        listOfNotNull(
            if (body != null && body.statements.isEmpty()) Finding(clause, "empty-catch", type) else null,
            if (source.path !in broadCatchBoundaries && isBroad) {
                Finding(clause, "broad-catch", type)
            } else {
                null
            },
        )
    }

private val coroutineNames: Set<String> = setOf("GlobalScope", "runBlocking", "Dispatchers")

internal fun coroutineGlobals(source: Source): List<Finding> =
    forbiddenReferences(source) { name ->
        name.substringAfterLast('.') in coroutineNames || name.startsWith("kotlinx.coroutines.Dispatchers.")
    }

private val ambientSources: Set<String> =
    setOf(
        "Clock.System",
        "Random.Default",
        "Random.Companion",
        "UUID.randomUUID",
        "Uuid.random",
        "currentTimeMillis",
        "System.nanoTime",
        "TimeSource.Monotonic",
        "Instant.now",
        "Math.random",
    )
private val ambientRandomMethod: Regex = Regex("(?:.*\\.)?Random(?:\\.(?:Default|Companion))?\\.next\\w*")
private val defaultRandomExtensions: Set<String> = setOf("shuffled", "random")

internal fun nondeterministicGlobals(source: Source): List<Finding> =
    forbiddenReferences(source, forbiddenCall = ::usesDefaultRandomExtension, forbidden = ::usesAmbientSource)

private fun usesAmbientSource(name: String): Boolean =
    ambientSources.any { name == it || name.endsWith(".$it") } || ambientRandomMethod.matches(name)

private fun usesDefaultRandomExtension(
    name: String,
    call: KtCallExpression,
): Boolean = name.substringAfterLast('.') in defaultRandomExtensions && call.valueArguments.isEmpty() && call.lambdaArguments.isEmpty()

private fun forbiddenReferences(
    source: Source,
    forbiddenCall: (String, KtCallExpression) -> Boolean = { _, _ -> false },
    forbidden: (String) -> Boolean,
): List<Finding> {
    val imports =
        source.psi.importDirectives
            .filter { forbidden(importPath(it)) }
            .map { Finding(it, "global-import") }
    val names =
        source.psi.collectDescendantsOfType<KtNameReferenceExpression> { !it.isInsideImport() }.mapNotNull { reference ->
            val name = importedName(source, reference.getReferencedName())
            val qualified = reference.parent as? KtQualifiedExpression
            val receiver = qualified?.receiverExpression?.text.orEmpty()
            val qualifiedName =
                if (receiver.isNotEmpty() && qualified?.selectorExpression == reference) {
                    "${importedName(source, receiver)}.$name"
                } else {
                    null
                }
            // Qualified calls have the reference inside the selector's call expression.
            val call = (reference.parent as? KtCallExpression)?.takeIf { it.calleeExpression == reference }
            val callSite = call?.parent as? KtQualifiedExpression
            val receiverName = callSite?.takeIf { it.selectorExpression == call }?.receiverExpression?.text
            val qualifiedCall = receiverName?.let { "${importedName(source, it)}.$name" }
            val callable = reference.parent as? KtCallableReferenceExpression
            val callableName =
                callable
                    ?.takeIf { it.callableReference == reference }
                    ?.receiverExpression
                    ?.text
                    ?.let { "${importedName(source, it)}.$name" }
            val matchedName =
                listOfNotNull(qualifiedName, qualifiedCall, callableName, name).firstOrNull(forbidden)
                    ?: name.takeIf { call != null && forbiddenCall(it, call) }
            if (matchedName != null) {
                Finding(reference, "global-reference", matchedName)
            } else {
                null
            }
        }
    return imports + names
}
