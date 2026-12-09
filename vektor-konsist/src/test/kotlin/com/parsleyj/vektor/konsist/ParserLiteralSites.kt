package com.parsleyj.vektor.konsist

import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallElement
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtLiteralStringTemplateEntry
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.KtWhenConditionWithExpression
import org.jetbrains.kotlin.psi.KtWhenEntry
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType

internal const val PARSER_INTERNAL_PATH: String =
    "vektor-parser/src/commonMain/kotlin/com/parsleyj/vektor/parser/internal"

private val attributeReaders: Set<String> = setOf("readAttr", "readCoordAttr", "readLengthAttr", "warnIfNegative")

// Inline the wire name at direct XML reads; defaults, values and computed names are still checked.
private val attributeFiles: Set<String> =
    setOf(
        "ContainerHandlers",
        "DefinitionalHandlers",
        "FilterColorHandlers",
        "FilterCompositingHandlers",
        "FilterConvolveHandlers",
        "FilterHandlers",
        "FilterLightingHandlers",
        "FilterSourceHandlers",
        "FilterSpatialHandlers",
        "GradientPatternHandlers",
        "MetadataHandlers",
        "ParseContext",
        "ReferenceHandlers",
        "ShapeHandlers",
        "StyleAttributeReader",
        "TextHandlers",
        "ViewportAttrs",
    )
private val styleRows: Set<String> =
    setOf("styleProp", "paintProp", "markerShorthandProp", "urlRefProp", "clipPathProp", "maskProp", "filterProp")

private val decodingFiles: Set<String> =
    setOf(
        "BasicShapeCoercion",
        "ClipCoercion",
        "CssStyleSheet",
        "FilterColorHandlers",
        "FilterCompositingHandlers",
        "FilterConvolveHandlers",
        "FilterHandlers",
        "FilterSpatialHandlers",
        "FontCoercion",
        "GeometryCoercion",
        "GradientPatternHandlers",
        "MaskMarkerCoercion",
        "NumberCoercion",
        "PaintCoercion",
        "RenderingCoercion",
        "StrokeCoercion",
        "TextCoercion",
        "TextHandlers",
    )

// Branches with logic (rather than a direct enum mapping) have an explicit dispatch site and vocabulary.
private val branchSpellings: Map<String, Set<String>> =
    mapOf(
        "BasicShapeCoercion/parseSvgBasicShapeClip" to setOf("circle", "ellipse", "inset", "polygon", "path"),
        "BasicShapeCoercion/parseShapeRadius" to setOf("closest-side", "farthest-side"),
        "CssCascade/matchesPseudoClass" to setOf("first-child"),
        "CssFilterFunctions/desugarFilterFunction" to
            setOf("blur", "hue-rotate", "drop-shadow"),
        "CssNodeLevelProperties/coerceGeometryUpdate" to setOf("rx", "ry"),
        "FilterColorHandlers/parseFeColorMatrix" to setOf("matrix"),
        "FilterColorHandlers/parseFeComponentTransfer" to setOf("feFuncR", "feFuncG", "feFuncB", "feFuncA"),
        "FilterColorHandlers/parseTransferFunction" to setOf("identity", "table", "discrete", "linear", "gamma"),
        "FilterLightingHandlers/parseLightSource" to setOf("feDistantLight", "fePointLight", "feSpotLight"),
        "FontCoercion/parseSvgFontSize" to setOf("xx-small", "x-small", "small", "medium", "large", "x-large", "xx-large"),
        "FontCoercion/parseSvgFontWeight" to setOf("normal", "bold", "bolder", "lighter"),
        "FontCoercion/parseSvgFontStyle" to setOf("oblique"),
        "MaskMarkerCoercion/parseSvgOrient" to setOf("auto", "auto-start-reverse"),
        "RenderingCoercion/parseSvgVisibility" to setOf("collapse"),
        "RenderingCoercion/parseSvgImageRendering" to setOf("auto", "optimizequality", "high-quality", "optimizespeed", "crisp-edges"),
        "RenderingCoercion/parseSvgShapeRendering" to setOf("auto", "optimizespeed"),
        "TextCoercion/parseSvgBaselineShift" to setOf("baseline", "sub", "super"),
        "TextCoercion/parseSvgWritingMode" to setOf("lr", "lr-tb", "rl", "rl-tb", "tb", "tb-rl"),
        "TextCoercion/parseSvgDominantBaseline" to setOf("text-top", "text-bottom"),
        "TextCoercion/parseSvgAlignmentBaseline" to setOf("text-top", "text-bottom"),
        "TransformOriginParser/classifyToken" to setOf("left", "right", "top", "bottom", "center"),
        "TransformParser/transformFunction" to setOf("matrix", "translate", "scale", "rotate", "skewX", "skewY"),
    )

internal fun isParserInlineSpelling(
    source: Source,
    literal: KtStringTemplateExpression,
): Boolean {
    val file = source.parserFile() ?: return false
    val plain = literal.entries.singleOrNull() as? KtLiteralStringTemplateEntry
    val spelling = plain?.text
    if (spelling != null && markupName.matches(spelling) && isParserNameArgument(file, literal)) {
        return true
    }
    val condition = literal.parent as? KtWhenConditionWithExpression
    val entry = condition?.parent as? KtWhenEntry
    if (entry != null && spelling != null) {
        val function = literal.getStrictParentOfType<KtNamedFunction>()?.name
        val expression = entry.expression?.text
        val modelName =
            if (expression != null && expression.matches(modelMapping)) {
                expression.substringAfter('.').substringBefore('(')
            } else {
                null
            }
        if (file in decodingFiles && modelName != null && spelling.replace("-", "").equals(modelName.replace("_", ""), ignoreCase = true)) {
            return true
        }
        if (branchSpellings["$file/$function"]?.contains(spelling) == true) {
            return true
        }
    }
    return isParserDataRow(file, literal)
}

private val modelMapping: Regex = Regex("[A-Z][A-Za-z0-9]*\\.[A-Z][A-Za-z0-9_]*(?:\\([^\n]*\\))?")

private fun isParserNameArgument(
    file: String,
    literal: KtStringTemplateExpression,
): Boolean {
    val argument = literal.parent as? KtValueArgument ?: return false
    val call = argument.getStrictParentOfType<KtCallExpression>() ?: return false
    val callee = call.calleeExpression?.text
    val receiver = (call.parent as? KtDotQualifiedExpression)?.receiverExpression?.text
    val elementNameParameter =
        when (file) {
            "ContainerHandlers", "DefinitionalHandlers" -> {
                if (receiver == "ctx" && callee == "parseContainer") {
                    "parentName"
                } else {
                    null
                }
            }

            "GradientPatternHandlers" -> {
                when {
                    receiver == "ctx" && callee == "parseContainerChildren" -> "parentName"
                    receiver == null && callee == "parseGradientStops" -> "parentName"
                    else -> null
                }
            }

            "MetadataHandlers" -> {
                if (receiver == null && callee == "parseTextContent") {
                    "startName"
                } else {
                    null
                }
            }

            else -> {
                null
            }
        }
    val elementNameIndex =
        if (receiver == null) {
            1
        } else {
            0
        }
    if (elementNameParameter != null && argument.isArgument(call, elementNameParameter, elementNameIndex)) {
        return true
    }
    if (file in attributeFiles) {
        if (file == "ParseContext" && receiver == null && callee == "readConditionalTokens" && argument.isArgument(call, "name", 0)) {
            return true
        }
        if (receiver == "ctx" && callee in attributeReaders && argument.isArgument(call, "name", 0)) {
            return true
        }
        if (callee == "attribute" && argument.isArgument(call, "name", 0) &&
            (receiver in setOf("ctx.pull", "pull") || (file == "StyleAttributeReader" && receiver == null))
        ) {
            return true
        }
        if (file == "FilterHandlers" && receiver == null && callee == "nonBlankAttribute" && argument.isArgument(call, "name", 1)) {
            return true
        }
    }
    if (receiver != null) {
        return false
    }
    val row = call.parent as? KtValueArgument ?: return false
    val table = row.parent.parent as? KtCallExpression ?: return false
    val property = table.parent as? KtProperty ?: return false
    if (table != property.initializer || table.calleeExpression?.text != "listOf") {
        return false
    }
    return argument.isArgument(
        call,
        if (file == "StyleAttributeReader") {
            "cssName"
        } else {
            "name"
        },
        0,
    ) &&
        when (file) {
            "ElementHandlers" -> property.isTopLevel && property.name == "elementHandlersList" && callee == "ElementHandler"
            "FilterHandlers" -> property.isTopLevel && property.name == "filterPrimitiveHandlersList" && callee == "FilterPrimitiveHandler"
            "StyleAttributeReader" -> !property.isLocal && property.name == "styleHandlers" && callee in styleRows
            else -> false
        }
}

private fun isParserDataRow(
    file: String,
    literal: KtStringTemplateExpression,
): Boolean {
    if (literal.hasInterpolation()) {
        return false
    }
    val property = literal.getStrictParentOfType<KtProperty>() ?: return false
    if (!property.isTopLevel) {
        return false
    }
    val table = property.initializer as? KtCallExpression ?: return false
    val pair = literal.parent as? KtBinaryExpression
    val row = (pair ?: literal).parent as? KtValueArgument ?: return false
    if (row !in table.valueArguments) {
        return false
    }
    val spelling = literal.entries.singleOrNull()?.text
    return when ("$file/${property.name}") {
        "BasicShapeCoercion/BASIC_SHAPE_CLIP_FUNCTIONS" -> {
            pair == null && table.calleeExpression?.text == "listOf" &&
                branchSpellings["BasicShapeCoercion/parseSvgBasicShapeClip"]?.contains(spelling) == true
        }

        "XmlPull/NAMED_ENTITIES" -> {
            pair?.operationReference?.text == "to" && table.calleeExpression?.text == "mapOf"
        }

        "CssNodeLevelProperties/NUMERIC_GEOMETRY_UPDATES" -> {
            table.calleeExpression?.text == "mapOf" &&
                pair?.left == literal && pair.operationReference.text == "to" && pair.right?.text?.startsWith("GeometryUpdate::") == true
        }

        "CssNodeLevelProperties/NODE_LEVEL_CSS_PROPERTIES" -> {
            pair == null && table.calleeExpression?.text == "setOf" &&
                spelling in setOf("x", "y", "width", "height", "rx", "ry", "cx", "cy", "r", "x1", "y1", "x2", "y2")
        }

        "NumberCoercion/LENGTH_UNITS" -> {
            table.calleeExpression?.text == "listOf" && pair?.left == literal &&
                pair.operationReference.text == "to" && pair.right?.text?.startsWith("LengthUnit.") == true
        }

        "ConditionalProcessing/SUPPORTED_SVG_FEATURES" -> {
            pair == null && table.calleeExpression?.text == "setOf" &&
                spelling?.let(svgFeatureName::matches) == true
        }

        else -> {
            false
        }
    }
}

private val svgFeatureName: Regex = Regex("http://www\\.w3\\.org/TR/SVG(?:11)?/feature#[\\w-]+|org\\.w3c\\.(?:dom\\.)?svg(?:\\.static)?")

internal fun isCssFilterMatrixCoefficient(
    source: Source,
    literal: KtConstantExpression,
): Boolean {
    // The returned rows reproduce the spec formula; other numeric arguments and thresholds are checked.
    if (source.parserFile() != "CssFilterFunctions" || !literal.text.endsWith('f')) {
        return false
    }
    val call = literal.getStrictParentOfType<KtCallExpression>() ?: return false
    val function = call.getStrictParentOfType<KtNamedFunction>()
    return function?.name in setOf("grayscaleMatrix", "sepiaMatrix") &&
        call.calleeExpression?.text == "persistentListOf" && call.parent is KtReturnExpression
}

internal fun isParserInlineDiagnostic(
    source: Source,
    literal: KtStringTemplateExpression,
    argument: KtValueArgument?,
    call: KtCallElement?,
): Boolean {
    val file = source.parserFile() ?: return false
    val function = literal.getStrictParentOfType<KtNamedFunction>()?.name
    if (file == "ParseContext" && function == "describeCurrent") {
        val entry = literal.parent as? KtWhenEntry
        return entry?.expression == literal && entry.conditions.singleOrNull()?.text in setOf("XmlEvent.TEXT", "XmlEvent.EOF")
    }
    if (file == "SvgParser" && function == "finalize" && literal.text == "\" (line \${it.line}, column \${it.column})\"") {
        return literal.getStrictParentOfType<KtCallExpression>()?.calleeExpression?.text == "let"
    }
    if (argument == null || call == null) {
        return false
    }
    val receiver = (call.parent as? KtDotQualifiedExpression)?.receiverExpression?.text
    return when (call.calleeExpression?.text) {
        "recordIssue" -> {
            (
                (receiver == "ctx" && (file in attributeFiles || file == "SvgParser")) ||
                    (receiver == null && file == "ParseContext")
            ) && argument.isArgument(call, "message", 1)
        }

        "warn" -> {
            receiver == null && file in setOf("CssCascade", "CssFilterFunctions", "StyleAttributeReader") &&
                argument.isArgument(call, "message", 0)
        }

        else -> {
            false
        }
    }
}

private fun Source.parserFile(): String? {
    if (!path.startsWith("$PARSER_INTERNAL_PATH/") || !path.endsWith(".kt")) {
        return null
    }
    val file = path.removePrefix("$PARSER_INTERNAL_PATH/").removeSuffix(".kt")
    return if ('/' !in file) {
        file
    } else {
        null
    }
}
