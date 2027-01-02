package knotary.buildlogic.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS

/** K-02: no `as`, which throws when the type is another. Detekt's `UnsafeCast` finds only casts that always fail. */
class UnsafeAs(
    config: Config,
) : Rule(config = config, description = "`as` throws when the value has another type.") {
    override fun visitBinaryWithTypeRHSExpression(expression: KtBinaryExpressionWithTypeRHS) {
        super.visitBinaryWithTypeRHSExpression(expression)
        if (expression.operationReference.getReferencedNameElementType() == KtTokens.AS_KEYWORD) {
            report(
                finding =
                    Finding(
                        entity = Entity.from(element = expression),
                        message = "Unsafe cast: ${expression.text}",
                    ),
            )
        }
    }
}
