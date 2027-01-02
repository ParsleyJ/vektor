package knotary.buildlogic.detekt

import com.intellij.psi.PsiElement
import dev.detekt.api.AutoCorrectable
import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.modifiedText
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.resolution.singleFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.symbols.KaFunctionSymbol
import org.jetbrains.kotlin.lexer.KotlinLexer
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtCallElement
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtConstructorDelegationCall
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtLambdaArgument
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry
import org.jetbrains.kotlin.psi.KtValueArgument

/**
 * K-03: every argument of every call has its name. Left out are vararg arguments, and calls that can't take names in
 * Kotlin: Java's, those of a function value, and a parameter that two supertypes name differently. A trailing lambda
 * isn't written as an argument, so it has none either.
 *
 * With auto-correct the names are put in front of the arguments and nothing else in the file changes.
 */
class NamedCallArguments(
    config: Config,
) : Rule(config = config, description = "Every argument of a call has its name."),
    RequiresAnalysisApi,
    AutoCorrectable {
    private val names = sortedMapOf<Int, String>()

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        check(call = expression)
    }

    override fun visitSuperTypeCallEntry(call: KtSuperTypeCallEntry) {
        super.visitSuperTypeCallEntry(call)
        check(call = call)
    }

    override fun visitConstructorDelegationCall(call: KtConstructorDelegationCall) {
        super.visitConstructorDelegationCall(call)
        check(call = call)
    }

    override fun postVisit(root: KtFile) {
        if (names.isNotEmpty()) {
            val text = StringBuilder(root.text)
            names.entries.reversed().forEach { (offset, name) -> text.insert(offset, "$name = ") }
            root.modifiedText = text.toString()
        }
    }

    private fun check(call: KtCallElement) {
        val unnamed =
            call.valueArguments
                .filterIsInstance<KtValueArgument>()
                .filter { !it.isNamed() && it !is KtLambdaArgument }
        if (unnamed.isEmpty()) {
            return
        }
        val missing = parameterNames(call = call, unnamed = unnamed)
        val unknown = missing.filterValues { it == null }.keys
        if (unknown.isNotEmpty()) {
            val texts = unknown.joinToString { it.text }
            report(at = call, message = "Can't tell the names of these arguments, so they need yours: $texts")
        } else if (missing.isNotEmpty() && !autoCorrect) {
            report(at = call, message = "Arguments without their names: ${missing.values.joinToString()}")
        }
        if (autoCorrect) {
            missing.forEach { (argument, name) -> name?.let { names[argument.textRange.startOffset] = it } }
        }
    }

    /** The arguments that need a name, each with its name, or with null where the call can't be understood. */
    private fun parameterNames(
        call: KtCallElement,
        unnamed: List<KtValueArgument>,
    ): Map<KtValueArgument, String?> =
        analyze(useSiteElement = call) {
            val function = call.resolveToCall()?.singleFunctionCallOrNull()
            if (function == null) {
                unnamed.associateWith { null }
            } else if (!function.symbol.hasStableParameterNames) {
                emptyMap()
            } else {
                val parameters = function.symbol.valueParameters
                val inherited = function.symbol.intersectionOverriddenSymbols.filterIsInstance<KaFunctionSymbol>()
                unnamed
                    .associateWith { argument ->
                        // the mapping leaves out some, such as `x !in y`; those go by their place
                        function.valueArgumentMapping[argument.getArgumentExpression()]?.symbol
                            ?: parameters.take(n = call.valueArguments.indexOf(element = argument) + 1).let { upTo ->
                                upTo.firstOrNull { it.isVararg } ?: upTo.lastOrNull()
                            }
                    }.filterValues { it?.isVararg != true }
                    .filterValues { parameter ->
                        val place = parameters.indexOf(element = parameter)
                        inherited.map { it.valueParameters[place].name }.distinct().size <= 1
                    }.mapValues { (_, parameter) -> parameter?.name?.asString()?.let(block = ::quoted) }
            }
        }

    private fun report(
        at: PsiElement,
        message: String,
    ) = report(finding = Finding(entity = Entity.from(element = at), message = message))
}

/** Backticks around a name that Kotlin would otherwise read as a keyword or not as a name at all. */
private fun quoted(name: String): String {
    val lexer = KotlinLexer().apply { start(name) }
    val plain = lexer.tokenType == KtTokens.IDENTIFIER || lexer.tokenType in KtTokens.SOFT_KEYWORDS.types
    return if (plain && lexer.tokenEnd == name.length) {
        name
    } else {
        "`$name`"
    }
}
