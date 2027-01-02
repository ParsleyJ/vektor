package knotary.buildlogic.detekt

import com.intellij.psi.PsiElement
import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.valueOrNull
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.psi.KtAnonymousInitializer
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtDeclarationWithBody
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtEnumEntry
import org.jetbrains.kotlin.psi.KtFunction
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtPrefixExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPropertyAccessor
import org.jetbrains.kotlin.psi.KtPropertyDelegate
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtValueArgument

/**
 * K-07: Detekt's `MagicNumber` passes every number in the value of a property (`ignorePropertyDeclaration`), so that a
 * named table names its numbers. A number in a getter, a lambda, a function or an `init` block of that value is code,
 * not a table: this rule finds it, in a local variable's value too, which `MagicNumber` passes under
 * `ignoreLocalVariableDeclaration` (`val fees = items.map { it * 37 }`). It passes what `MagicNumber` passes under
 * Knotary's settings: the numbers of `MagicNumber`'s `ignoreNumbers`, read from the same settings, a named argument, an
 * enum entry, the receiver of a call (`4.dp`), a parameter's default value, a number in `hashCode()`, a number that is
 * all that a getter or a function gives, and a `return` alone in its block. It also passes a number that is all that
 * the property's own lambda gives (`val week = { 7 }`, `by lazy { 7 }`, not `List(size = 8) { 7 }`): there the
 * property's name names it. With a minus it passes a little more than `MagicNumber` does: `step: Int = -37`,
 * `fun low(): Int = -37` and a lone `return -37`, which `MagicNumber` finds in a function.
 */
class MagicNumberInProperty(
    config: Config,
) : Rule(config = config, description = "A number in code inside a property's value needs a name.") {
    /** `style` > `MagicNumber` > `ignoreNumbers` in the settings that this rule's own come from. */
    private val free: Set<Double> by lazy {
        val settings = generateSequence(seed = config) { it.parent }.last()
        val numbers =
            settings
                .subConfig(key = "style")
                .subConfig(key = "MagicNumber")
                .valueOrNull<List<*>>(key = "ignoreNumbers")
        checkNotNull(value = numbers) { "K-07: MagicNumberInProperty reads style > MagicNumber > ignoreNumbers" }
            .filterNotNull()
            .mapNotNull { valueOf(text = it.toString()) }
            .toSet()
    }

    override fun visitConstantExpression(expression: KtConstantExpression) {
        super.visitConstantExpression(expression)
        val type = expression.node.elementType
        if (type != KtNodeTypes.INTEGER_CONSTANT && type != KtNodeTypes.FLOAT_CONSTANT) {
            return
        }
        val number: PsiElement = expression.parent as? KtPrefixExpression ?: expression
        if (valueOf(text = number.text) in free || isPassed(number = number)) {
            return
        }
        if (standsInCode(number = number)) {
            report(
                finding =
                    Finding(
                        entity = Entity.from(element = expression),
                        message = "K-07: ${number.text} stands in code inside a property's value: name it.",
                    ),
            )
        }
    }

    /** Whether a getter, a lambda or a function stands between [number] and the property that it ends up in. */
    private fun standsInCode(number: PsiElement): Boolean {
        var crossed = false
        for (element in generateSequence(seed = number.parent) { it.parent }) {
            when (element) {
                is KtProperty -> return crossed
                is KtFunction, is KtPropertyAccessor, is KtAnonymousInitializer -> crossed = true
                else -> Unit
            }
        }
        return false
    }

    private fun isPassed(number: PsiElement): Boolean {
        val parent = number.parent
        val argument = generateSequence(seed = parent) { it.parent }.firstOrNull { it is KtValueArgument }
        return (argument as? KtValueArgument)?.isNamed() == true ||
            generateSequence(seed = parent) { it.parent }.any { it is KtEnumEntry } ||
            (parent is KtDotQualifiedExpression && parent.receiverExpression == number) ||
            parent is KtParameter ||
            isInHashCode(number = number) ||
            isWholeBody(number = number)
    }

    private fun isInHashCode(number: PsiElement): Boolean {
        val function =
            generateSequence(seed = number.parent) { it.parent }.filterIsInstance<KtNamedFunction>().firstOrNull()
        return function?.name == "hashCode" && function.valueParameters.isEmpty()
    }

    private fun isWholeBody(number: PsiElement): Boolean {
        val parent = number.parent
        return when {
            parent is KtDeclarationWithBody -> parent.bodyExpression == number
            parent is KtReturnExpression -> parent.parent.children.size == 1
            parent !is KtBlockExpression || parent.statements.size != 1 -> false
            else -> isOwnLambda(literal = parent.parent)
        }
    }

    /** Whether [literal] is the lambda that a property holds, or that the call of its delegate takes (`by lazy`). */
    private fun isOwnLambda(literal: PsiElement): Boolean {
        val holder = (literal as? KtFunctionLiteral)?.parent?.parent
        return holder is KtProperty || holder?.parent?.parent is KtPropertyDelegate
    }

    /** The value of a number as Kotlin or `ignoreNumbers` writes it, with its minus. */
    private fun valueOf(text: String): Double? {
        val plain =
            text
                .removePrefix(prefix = "-")
                .replace(oldValue = "_", newValue = "")
                .lowercase()
                .trimEnd('l', 'u')
        val size =
            when {
                plain.startsWith(prefix = "0x") -> plain.drop(n = 2).toLongOrNull(radix = 16)?.toDouble()
                plain.startsWith(prefix = "0b") -> plain.drop(n = 2).toLongOrNull(radix = 2)?.toDouble()
                else -> plain.trimEnd('f').toDoubleOrNull()
            }
        return if (text.startsWith(prefix = "-")) {
            size?.unaryMinus()
        } else {
            size
        }
    }
}
