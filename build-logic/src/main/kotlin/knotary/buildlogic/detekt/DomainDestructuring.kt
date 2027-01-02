package knotary.buildlogic.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.analysis.api.types.KaFunctionType
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.analysis.api.types.KaTypeArgumentWithVariance
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtForExpression
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtParameterList

/**
 * K-08: no destructuring declarations in `:domain`, except a `for` loop or a lambda whose destructured value is a
 * `Map.Entry`. `config/detekt/detekt.yml` limits the rule to the production files of `:domain`.
 */
class DomainDestructuring(
    config: Config,
) : Rule(
        config = config,
        description = "No destructuring declarations in :domain except a map entry in a for loop or a lambda.",
    ),
    RequiresAnalysisApi {
    override fun visitDestructuringDeclaration(declaration: KtDestructuringDeclaration) {
        super.visitDestructuringDeclaration(declaration)
        val parameter = declaration.parent as? KtParameter
        if (parameter != null && isMapEntryParameter(parameter = parameter)) {
            return
        }
        report(
            finding =
                Finding(
                    entity = Entity.from(element = declaration),
                    message = "K-08: no destructuring in :domain: ${declaration.text.oneLine()}",
                ),
        )
    }

    /** A `for` loop's parameter or a lambda's parameter, over a `Map.Entry`. */
    private fun isMapEntryParameter(parameter: KtParameter): Boolean =
        when (val owner = parameter.parent) {
            is KtForExpression -> {
                isMapEntryLoop(loop = owner)
            }

            is KtParameterList -> {
                val lambda = owner.parent as? KtFunctionLiteral
                lambda != null && isMapEntryLambda(lambda = lambda, parameter = parameter)
            }

            else -> {
                false
            }
        }

    /** `for ((k, v) in map)`: what the loop goes through is a Map or a collection of Map.Entry. */
    private fun isMapEntryLoop(loop: KtForExpression): Boolean {
        val range = loop.loopRange ?: return false
        return analyze(useSiteElement = range) {
            val type = range.expressionType ?: return@analyze false
            isMapEntryIteration(type = type)
        }
    }

    /** `map.forEach { (k, v) -> }`: the lambda parameter's type is Map.Entry. */
    private fun isMapEntryLambda(
        lambda: KtFunctionLiteral,
        parameter: KtParameter,
    ): Boolean {
        val lambdaExpression = lambda.parent as? KtLambdaExpression ?: return false
        val index = lambda.valueParameters.indexOf(element = parameter)
        if (index < 0) {
            return false
        }
        return analyze(useSiteElement = lambdaExpression) {
            val type = lambdaExpression.expressionType as? KaFunctionType ?: return@analyze false
            val parameterType = type.parameterTypes.getOrNull(index = index) ?: return@analyze false
            parameterType.isSubtypeOf(classId = MAP_ENTRY)
        }
    }

    private fun KaSession.isMapEntryIteration(type: KaType): Boolean {
        if (type.isSubtypeOf(classId = MAP)) {
            return true
        }
        val argument =
            (type as? KaClassType)?.typeArguments?.firstOrNull() as? KaTypeArgumentWithVariance ?: return false
        return argument.type.isSubtypeOf(classId = MAP_ENTRY)
    }

    private fun String.oneLine(): String = trim().replace(regex = SPACES, replacement = " ")

    private companion object {
        val SPACES: Regex = Regex(pattern = """\s+""")
    }
}

private val MAP: ClassId = ClassId.fromString(string = "kotlin/collections/Map")
private val MAP_ENTRY: ClassId = ClassId.fromString(string = "kotlin/collections/Map.Entry")
