package knotary.buildlogic.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.resolution.singleFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.psi.KtCallExpression

/** CT-05: `random()` and `shuffled()` without an argument draw from `Random.Default`, whatever they draw from. */
class UnseededRandom(
    config: Config,
) : Rule(config = config, description = "Without its `Random` this call gives something else each time."),
    RequiresAnalysisApi {
    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (expression.calleeExpression?.text !in drawing || expression.valueArguments.isNotEmpty()) {
            return
        }
        val called =
            analyze(useSiteElement = expression) {
                expression
                    .resolveToCall()
                    ?.singleFunctionCallOrNull()
                    ?.symbol
                    ?.callableId
            } ?: return
        if (called.classId == null && called.packageName.startsWith(segment = Name.identifier("kotlin"))) {
            report(
                finding =
                    Finding(
                        entity = Entity.from(element = expression),
                        message = "CT-05: Inject Random and pass it: ${expression.text}",
                    ),
            )
        }
    }

    private companion object {
        val drawing = setOf("random", "randomOrNull", "shuffle", "shuffled")
    }
}
