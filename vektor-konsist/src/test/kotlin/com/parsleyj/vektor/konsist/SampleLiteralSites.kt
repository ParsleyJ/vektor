package com.parsleyj.vektor.konsist

import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtLambdaArgument
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtPrefixExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import org.jetbrains.kotlin.psi.psiUtil.parentsWithSelf

internal const val SAMPLE_PATH: String = "vektor-samples/src/commonMain/kotlin/com/parsleyj/vektor/samples"
internal const val SLOTS_DEMO_PATH: String = "$SAMPLE_PATH/slots"
internal const val DESKTOP_LAUNCHER_PATH: String = "desktopApp/src/main/kotlin/com/parsleyj/vektor/main.kt"

private val svgRoot = Regex(pattern = "^<svg(?=\\s|>)")
private val artworkCalls =
    setOf(
        "Rect",
        "Point",
        "Length",
        "rect",
        "ellipse",
        "circle",
        "line",
        "arcTo",
        "moveTo",
        "lineTo",
        "cubicTo",
        "image",
        "text",
        "use",
        "solid",
        "stroked",
    )

internal fun isInlineSampleContent(
    path: String,
    literal: KtExpression,
): Boolean {
    val directory = path.substringBeforeLast(delimiter = '/')
    if (directory == SLOTS_DEMO_PATH && !path.endsWith(suffix = "Svgs.kt")) {
        // The Slots demos are all sample content: UI copy, template ids, artwork and layout numbers.
        return literal is KtStringTemplateExpression || literal is KtConstantExpression
    }
    if (directory != SAMPLE_PATH && directory != SLOTS_DEMO_PATH && path != DESKTOP_LAUNCHER_PATH) {
        return false
    }
    val function = literal.getStrictParentOfType<KtNamedFunction>()?.name
    return when (literal) {
        is KtStringTemplateExpression -> isSampleCopy(path = path, function = function, literal = literal)
        is KtConstantExpression -> isSampleArtworkNumber(path = path, function = function, literal = literal)
        else -> false
    }
}

private fun isSampleCopy(
    path: String,
    function: String?,
    literal: KtStringTemplateExpression,
): Boolean {
    if (path.endsWith(suffix = "Svgs.kt")) {
        return isSampleMarkup(literal = literal)
    }
    if (literal.getStrictParentOfType<KtStringTemplateExpression>() != null) {
        return false
    }
    if (path == "$SAMPLE_PATH/DemoDocument.kt" && function == "buildInitialDocument" && isSvgText(literal = literal)) {
        return true
    }
    if (path == "$SAMPLE_PATH/InteractiveDemos.kt" && isScaleOptionLabel(literal = literal)) {
        return true
    }
    val argument = stringArgument(message = literal, includeIfBranches = true) ?: return false
    val call = argument.getStrictParentOfType<KtCallExpression>() ?: return false
    val name = call.calleeExpression?.text
    return when (path) {
        "$SAMPLE_PATH/Catalog.kt" -> {
            if (literal.getStrictParentOfType<KtProperty>()?.name != "groups") {
                return false
            }
            when (name) {
                "ExampleGroup" -> argument.isArgument(call = call, name = "name", index = 0)

                "SvgExample", "CustomExample" ->
                    argument.isArgument(call = call, name = "title", index = 0) ||
                        argument.isArgument(call = call, name = "description", index = 1)

                else -> false
            }
        }

        "$SAMPLE_PATH/CatalogScreen.kt" -> {
            function == "ExampleRow" && name == "Text" && argument.isArgument(call = call, name = "text", index = 0)
        }

        "$SAMPLE_PATH/DetailScreen.kt" -> {
            function in setOf("DetailTopBar", "SourceSection") && name == "Text" &&
                argument.isArgument(call = call, name = "text", index = 0)
        }

        "$SAMPLE_PATH/InteractiveDemos.kt" -> {
            when (function) {
                "PainterApiDemo" -> {
                    name == "Image" && argument.isArgument(call = call, name = "contentDescription", index = 1)
                }

                "SlotDispatchDemo", "ReactiveMutationDemo", "SlotDemoButton" -> {
                    name in setOf("Text", "BasicText") && argument.isArgument(call = call, name = "text", index = 0)
                }

                else -> {
                    false
                }
            }
        }

        "$SAMPLE_PATH/DemoDocument.kt" -> {
            function == "buildInitialDocument" && name == "title" &&
                argument.isArgument(call = call, name = "text", index = 0) &&
                call.isInArtworkDocument()
        }

        DESKTOP_LAUNCHER_PATH -> {
            function == "main" && name == "Window" && argument.getArgumentName()?.asName?.asString() == "title"
        }

        else -> {
            false
        }
    }
}

private fun isSampleMarkup(literal: KtStringTemplateExpression): Boolean {
    val trim = literal.parent as? KtDotQualifiedExpression ?: return false
    val property = trim.parent as? KtProperty ?: return false
    val call = trim.selectorExpression as? KtCallExpression ?: return false
    if (!property.isTopLevel || property.name?.endsWith(suffix = "_SVG") != true || property.initializer != trim ||
        trim.receiverExpression != literal || call.text != "trimIndent()" || literal.hasInterpolation() ||
        !literal.text.startsWith(prefix = "\"\"\"")
    ) {
        return false
    }
    val markup = literal.text.removeSurrounding(delimiter = "\"\"\"").trim()
    return svgRoot.containsMatchIn(input = markup) && markup.endsWith(suffix = "</svg>")
}

private fun isScaleOptionLabel(literal: KtStringTemplateExpression): Boolean {
    val row = literal.parent as? KtBinaryExpression ?: return false
    return row.left == literal && row.operationReference.text == "to" &&
        row.right?.text?.startsWith(prefix = "ContentScale.") == true &&
        row.getStrictParentOfType<KtProperty>()?.name == "CONTENT_SCALE_OPTIONS"
}

private fun isSvgText(literal: KtStringTemplateExpression): Boolean {
    val prefix = literal.parent as? KtPrefixExpression ?: return false
    val call = prefix.getStrictParentOfType<KtLambdaArgument>()?.parent as? KtCallExpression ?: return false
    return prefix.operationToken == KtTokens.PLUS && call.calleeExpression?.text in setOf("text", "tspan") &&
        call.isInArtworkDocument()
}

private fun isSampleArtworkNumber(
    path: String,
    function: String?,
    literal: KtConstantExpression,
): Boolean {
    val isInitialScene = path == "$SAMPLE_PATH/DemoDocument.kt" && function == "buildInitialDocument"
    val isDashScene = path == "$SAMPLE_PATH/DashRevealSample.kt" && function == "buildDashRevealDocument"
    if (!isInitialScene && !isDashScene) {
        return false
    }
    val prefix = literal.parent as? KtPrefixExpression
    val value =
        if (prefix?.operationToken == KtTokens.MINUS) {
            prefix
        } else {
            literal
        }
    val argument = value.parent as? KtValueArgument ?: return false
    val call = argument.getStrictParentOfType<KtCallExpression>() ?: return false
    val name = call.calleeExpression?.text
    val receiver = qualifiedSite(selector = call)?.receiverExpression?.text
    if (isDashScene) {
        val property = literal.getStrictParentOfType<KtProperty>()?.name
        return when (property) {
            "strokeColor" -> receiver == "Color" && name == "Resolved"
            "baseStyle" -> name == "Style" && argument.getArgumentName()?.asName?.asString() == "strokeWidth"
            else -> name in setOf("Rect", "moveTo", "cubicTo", "lineTo") && call.isInArtworkDocument()
        }
    }
    if (!call.isInArtworkDocument()) {
        return false
    }
    return when (receiver) {
        "Affine" -> {
            name in setOf("rotate", "translate")
        }

        "Color" -> {
            name == "Resolved"
        }

        null -> {
            name in artworkCalls ||
                (name == "Style" && argument.getArgumentName()?.asName?.asString() in setOf("fontSize", "opacity")) ||
                (
                    name == "persistentListOf" &&
                        (call.parent as? KtValueArgument)?.getArgumentName()?.asName?.asString() == "dash" &&
                        call.getStrictParentOfType<KtCallExpression>()?.calleeExpression?.text == "stroked"
                )
        }

        else -> {
            false
        }
    }
}

private fun KtCallExpression.isInArtworkDocument(): Boolean =
    parentsWithSelf.filterIsInstance<KtLambdaArgument>().any {
        val call = it.parent as? KtCallExpression
        call?.calleeExpression?.text == "document" &&
            qualifiedSite(selector = call)?.receiverExpression?.text == "Build"
    }
