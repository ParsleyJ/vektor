package com.parsleyj.vektor.konsist

import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallElement
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtLiteralStringTemplateEntry
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.KtWhenConditionWithExpression
import org.jetbrains.kotlin.psi.KtWhenEntry
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType

internal const val PARSER_INTERNAL_PATH: String =
    "shared-parse/domain/src/commonMain/kotlin/com/parsleyj/vektor/shared/parse/domain"

/** The parser's domain directory; the flat domain package holds every parser source. */
internal const val PARSER_DOMAIN_PATH: String =
    "shared-parse/domain/src/commonMain/kotlin/com/parsleyj/vektor/shared/parse/domain"

private val attributeReaders: Set<String> =
    setOf("readAttr", "readCoordAttr", "readCoordListAttr", "readLengthAttr", "readListAttr", "warnIfNegative")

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
    setOf(
        "styleProp",
        "fontRelativeProp",
        "paintProp",
        "markerShorthandProp",
        "urlRefProp",
        "clipPathProp",
        "maskProp",
        "filterProp",
    )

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
        "CssCascade/matchesPseudoClass" to setOf(element = "first-child"),
        "CssFilterFunctions/desugarFilterFunction" to
            setOf("blur", "hue-rotate", "drop-shadow"),
        "CssNodeLevelProperties/coerceGeometryUpdate" to setOf("rx", "ry"),
        "FilterColorHandlers/parseFeColorMatrix" to setOf(element = "matrix"),
        "FilterColorHandlers/parseFeComponentTransfer" to setOf("feFuncR", "feFuncG", "feFuncB", "feFuncA"),
        "FilterColorHandlers/parseTransferFunction" to
            setOf("identity", "table", "discrete", "linear", "gamma"),
        "FilterLightingHandlers/parseLightSource" to setOf("feDistantLight", "fePointLight", "feSpotLight"),
        "FontCoercion/parseSvgFontSize" to
            setOf("xx-small", "x-small", "small", "medium", "large", "x-large", "xx-large", "larger", "smaller"),
        "FontCoercion/parseSvgFontWeight" to setOf("normal", "bold", "bolder", "lighter"),
        "FontCoercion/parseSvgFontStyle" to setOf(element = "oblique"),
        "MaskMarkerCoercion/parseSvgOrient" to setOf("auto", "auto-start-reverse"),
        "RenderingCoercion/parseSvgVisibility" to setOf(element = "collapse"),
        "RenderingCoercion/parseSvgImageRendering" to
            setOf("auto", "optimizequality", "high-quality", "optimizespeed", "crisp-edges"),
        "RenderingCoercion/parseSvgShapeRendering" to setOf("auto", "optimizespeed"),
        "TextCoercion/parseSvgBaselineShift" to setOf("baseline", "sub", "super"),
        "TextCoercion/parseSvgWritingMode" to setOf("lr", "lr-tb", "rl", "rl-tb", "tb", "tb-rl"),
        "TextCoercion/parseSvgDominantBaseline" to setOf("text-top", "text-bottom"),
        "TextCoercion/parseSvgAlignmentBaseline" to setOf("text-top", "text-bottom"),
        "TransformOriginParser/classifyToken" to setOf("left", "right", "top", "bottom", "center"),
        "TransformParser/argumentValue" to setOf("translate", "rotate", "skewX", "skewY"),
        "TransformParser/transformFunction" to
            setOf("matrix", "translate", "scale", "rotate", "skewX", "skewY"),
    )

internal fun isParserInlineSpelling(
    source: Source,
    literal: KtStringTemplateExpression,
): Boolean {
    val file = source.parserFile() ?: return false
    val plain = literal.entries.singleOrNull() as? KtLiteralStringTemplateEntry
    val spelling = plain?.text
    if (spelling != null && markupName.matches(input = spelling) &&
        isParserNameArgument(file = file, literal = literal)
    ) {
        return true
    }
    val condition = literal.parent as? KtWhenConditionWithExpression
    val entry = condition?.parent as? KtWhenEntry
    if (entry != null && spelling != null) {
        val function = literal.getStrictParentOfType<KtNamedFunction>()?.name
        val expression = entry.expression?.text?.replace(regex = Regex(pattern = "\\s+"), replacement = " ")
        val modelName =
            if (expression != null && expression.matches(regex = modelMapping)) {
                expression.substringAfter(delimiter = '.').substringBefore(delimiter = '(')
            } else {
                null
            }
        if (file in decodingFiles && modelName != null &&
            spelling
                .replace(
                    oldValue = "-",
                    newValue = "",
                ).equals(other = modelName.replace(oldValue = "_", newValue = ""), ignoreCase = true)
        ) {
            return true
        }
        if (branchSpellings["$file/$function"]?.contains(element = spelling) == true) {
            return true
        }
    }
    return isParserDataRow(file = file, literal = literal)
}

private val modelMapping: Regex = Regex(pattern = "[A-Z][A-Za-z0-9]*\\.[A-Z][A-Za-z0-9_]*(?:\\([^\n]*\\))?")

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
    if (elementNameParameter != null &&
        (
            argument.isArgument(call = call, name = elementNameParameter, index = elementNameIndex) ||
                (callee == "parseContainer" && argument.isArgument(call = call, name = "name", index = 0))
        )
    ) {
        return true
    }
    if (file in attributeFiles) {
        if (receiver == "ctx" && callee in attributeReaders &&
            argument.isArgument(call = call, name = "name", index = 0)
        ) {
            return true
        }
        if (callee == "attribute" && argument.isArgument(call = call, name = "name", index = 0) &&
            (receiver in setOf("ctx.pull", "pull") || (file == "StyleAttributeReader" && receiver == null))
        ) {
            return true
        }
        if (file == "FilterHandlers" && receiver == null && callee == "nonBlankAttribute" &&
            argument.isArgument(call = call, name = "name", index = 1)
        ) {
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
        call = call,
        name =
            if (file == "StyleHandlerTable") {
                "cssName"
            } else {
                "name"
            },
        index = 0,
    ) &&
        when (file) {
            "ElementHandlers" -> {
                property.isTopLevel && property.name == "elementHandlersList" && callee == "ElementHandler"
            }

            "FilterHandlers" -> {
                property.isTopLevel && property.name == "filterPrimitiveHandlersList" &&
                    callee == "FilterPrimitiveHandler"
            }

            "StyleHandlerTable" -> {
                property.isTopLevel && property.name == "styleHandlers" && callee in styleRows
            }

            else -> {
                false
            }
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
                branchSpellings["BasicShapeCoercion/parseSvgBasicShapeClip"]?.contains(element = spelling) ==
                true
        }

        "XmlPull/NAMED_ENTITIES" -> {
            pair?.operationReference?.text == "to" && table.calleeExpression?.text == "mapOf"
        }

        "CssNodeLevelProperties/NUMERIC_GEOMETRY_UPDATES" -> {
            table.calleeExpression?.text == "mapOf" &&
                pair?.left == literal && pair.operationReference.text == "to" &&
                pair.right?.text?.startsWith(prefix = "NumericGeometry(") == true
        }

        "CssNodeLevelProperties/NODE_LEVEL_CSS_PROPERTIES" -> {
            pair == null && table.calleeExpression?.text == "setOf" &&
                spelling in setOf("x", "y", "width", "height", "rx", "ry", "cx", "cy", "r", "x1", "y1", "x2", "y2")
        }

        "NumberCoercion/LENGTH_UNITS" -> {
            table.calleeExpression?.text == "mapOf" && pair?.left == literal &&
                pair.operationReference.text == "to" && pair.right?.text?.startsWith(prefix = "LengthUnit.") == true
        }

        "ConditionalProcessing/SUPPORTED_SVG_FEATURES" -> {
            pair == null && table.calleeExpression?.text == "setOf" &&
                spelling?.let(block = svgFeatureName::matches) == true
        }

        else -> {
            false
        }
    }
}

private val svgFeatureName: Regex =
    Regex(pattern = "http://www\\.w3\\.org/TR/SVG(?:11)?/feature#[\\w-]+|org\\.w3c\\.(?:dom\\.)?svg(?:\\.static)?")

internal fun isCssFilterMatrixCoefficient(
    source: Source,
    literal: KtConstantExpression,
): Boolean {
    // The returned rows reproduce the spec formula; other numeric arguments and thresholds are checked.
    if (source.parserFile() != "CssFilterFunctions" || !literal.text.endsWith(char = 'f')) {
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
        return entry?.expression == literal &&
            entry.conditions.singleOrNull()?.text in setOf("XmlEvent.TEXT", "XmlEvent.EOF")
    }
    if (file == "SvgParser" && function == "finalize" &&
        literal.text == "\" (line \${it.line}, column \${it.column})\""
    ) {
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
            ) && argument.isArgument(call = call, name = "message", index = 1)
        }

        "warn" -> {
            receiver == null && file in
                setOf(
                    "CssCascade",
                    "CssFilterFunctions",
                    "MediaConditions",
                    "StyleAttributeReader",
                ) &&
                argument.isArgument(call = call, name = "message", index = 0)
        }

        "onError" -> {
            receiver == null && file == "XmlPull" && argument.isArgument(call = call, name = "message", index = 0)
        }

        else -> {
            false
        }
    }
}

/**
 * The rows' key for a parser source: its path under [PARSER_INTERNAL_PATH] without `.kt`, such as
 * `XmlPull` or `SvgParser`.
 */
private fun Source.parserFile(): String? {
    if (!path.endsWith(suffix = ".kt") || !path.startsWith(prefix = "$PARSER_INTERNAL_PATH/")) {
        return null
    }
    return path.removePrefix(prefix = "$PARSER_INTERNAL_PATH/").removeSuffix(suffix = ".kt")
}

/** The source path a row key's file part names: the inverse of [parserFile], with `.kt`. */
internal fun parserKeyPath(fileKey: String): String = "$PARSER_DOMAIN_PATH/$fileKey.kt"

/**
 * Every row key written in [rows] (this file's PSI): the file sets, the [branchSpellings] keys and lookups,
 * and the literals compared with a parser file key. Each must start with an existing file's key, or its row
 * never applies.
 */
internal fun parserRowKeys(rows: KtFile): List<String> =
    rows
        .collectDescendantsOfType<KtStringTemplateExpression> { literal ->
            !literal.hasInterpolation() && isParserRowKey(literal = literal)
        }.map { it.entries.joinToString(separator = "") { entry -> entry.text } }

private val rowKeySets: Set<String> = setOf("attributeFiles", "decodingFiles")
private val parserFileExpressions: Set<String> = setOf("file", "source.parserFile()")

private fun isParserRowKey(literal: KtStringTemplateExpression): Boolean {
    val property = literal.getStrictParentOfType<KtProperty>()
    val pair = literal.parent as? KtBinaryExpression
    val comparison =
        if (pair?.operationReference?.text in setOf("==", "!=")) {
            pair
        } else {
            null
        }
    val whenSubject =
        literal
            .getStrictParentOfType<KtWhenConditionWithExpression>()
            ?.getStrictParentOfType<KtWhenExpression>()
            ?.subjectExpression
            ?.text
    val membership = literal.getStrictParentOfType<KtCallExpression>()?.parent as? KtBinaryExpression
    val index = literal.getStrictParentOfType<KtArrayAccessExpression>()
    return (property?.name in rowKeySets && property?.isTopLevel == true) ||
        (property?.name == "branchSpellings" && pair?.left == literal && pair.operationReference.text == "to") ||
        index?.arrayExpression?.text == "branchSpellings" ||
        (
            comparison != null &&
                setOf(
                    comparison.left?.text,
                    comparison.right?.text,
                ).any { it in parserFileExpressions }
        ) ||
        (whenSubject != null && whenSubject.contains(other = "file")) ||
        (membership?.operationReference?.text == "in" && membership.left?.text == "file")
}
