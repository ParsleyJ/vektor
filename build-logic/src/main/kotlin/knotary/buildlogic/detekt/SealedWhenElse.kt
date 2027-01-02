package knotary.buildlogic.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbolModality
import org.jetbrains.kotlin.analysis.api.types.KaIntersectionType
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtWhenExpression

/**
 * GL-01: with an `else`, a new subtype of a sealed type falls through and the compiler says nothing. Left out are
 * sealed types with a subtype that can't be named here (private, or internal in another module): there Kotlin demands
 * the `else`.
 */
class SealedWhenElse(
    config: Config,
) : Rule(config = config, description = "A `when` over a sealed type names every subtype."),
    RequiresAnalysisApi {
    override fun visitWhenExpression(expression: KtWhenExpression) {
        super.visitWhenExpression(expression)
        val otherwise = expression.entries.firstOrNull { it.isElse } ?: return
        val subject = expression.subjectVariable?.initializer ?: expression.subjectExpression
        val sealedType = subject?.let { sealedTypeOf(subject = it) } ?: return
        report(
            finding =
                Finding(
                    entity = Entity.from(element = otherwise),
                    message = "`else` hides the subtypes of the sealed type $sealedType: name each one.",
                ),
        )
    }

    @OptIn(KaExperimentalApi::class)
    private fun sealedTypeOf(subject: KtExpression): String? =
        analyze(useSiteElement = subject) {
            val type = subject.smartCastInfo?.smartCastType ?: subject.expressionType
            // smart-cast from an interface that has nothing to do with it: `Named & Shape`
            val types = (type as? KaIntersectionType)?.conjuncts ?: listOfNotNull(element = type)
            val names =
                createUseSiteVisibilityChecker(useSiteFile = subject.containingKtFile.symbol, position = subject)
            types
                .mapNotNull { it.expandedSymbol as? KaNamedClassSymbol }
                .firstOrNull {
                    it.modality == KaSymbolModality.SEALED &&
                        it.sealedClassInheritors.all(predicate = names::isVisible)
                }?.name
                ?.asString()
        }
}
