package com.parsleyj.vektor.konsist

import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.psi.PsiComment
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnnotated
import org.jetbrains.kotlin.psi.KtAnnotationEntry
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallElement
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableDeclaration
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtEnumEntry
import org.jetbrains.kotlin.psi.KtEscapeStringTemplateEntry
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtForExpression
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtLiteralStringTemplateEntry
import org.jetbrains.kotlin.psi.KtLoopExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtPrefixExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtStringTemplateEntry
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.KtWhenEntry
import org.jetbrains.kotlin.psi.KtWhileExpressionBase
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import org.jetbrains.kotlin.psi.psiUtil.parentsWithSelf

private const val CORE_PATH: String = "vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core"
private const val PROJECT_DOMAIN_PATH: String =
    "shared-project/domain/src/commonMain/kotlin/com/parsleyj/vektor/shared/project/domain"
private const val DOCUMENT_PATH: String = "core-document/src/commonMain/kotlin/com/parsleyj/vektor/document"
private const val SCENE_PATH: String = "core-scene/src/commonMain/kotlin/com/parsleyj/vektor/scene"
internal const val TEST_SUPPORT_PATH: String = "vektor-test-support/src/commonMain/kotlin/com/parsleyj/vektor/testsupport"
internal const val CORE_STYLE_PROPS_PATH: String = "$DOCUMENT_PATH/style/internal/domain/PresentationProps.kt"
internal const val CORE_WRITER_PATH: String = "feature-write/domain/src/commonMain/kotlin/com/parsleyj/vektor/feature/write/domain"

private val writerMarkupFiles: Set<String> =
    setOf(
        "BlendingFilterWriting.kt",
        "CompoundFilterWriting.kt",
        "DefsWriting.kt",
        "FilterAttributes.kt",
        "FilterWriting.kt",
        "NestedSvgWriting.kt",
        "NodeWriting.kt",
        "PaintServerWriting.kt",
        "ReferenceWriting.kt",
        "ShapeWriting.kt",
        "StyleWriting.kt",
        "TextWriting.kt",
    ).mapTo(destination = mutableSetOf()) { "$CORE_WRITER_PATH/$it" }
private val styleReportFiles: Set<String> =
    setOf("$CORE_WRITER_PATH/ReferenceWriting.kt", "$CORE_WRITER_PATH/StyleWriting.kt")
internal val markupName: Regex = Regex(pattern = "[A-Za-z_][A-Za-z0-9_.-]*(?::[A-Za-z_][A-Za-z0-9_.-]*)?")
private val cssPropertyName: Regex = Regex(pattern = "[a-z]+(?:-[a-z]+)*")
private val xmlEntity: Regex = Regex(pattern = "&(?:amp|lt|gt|quot|#(?:9|10|13));")

private val geometryFiles: Set<String> =
    setOf(
        "$DOCUMENT_PATH/path/ArcGeometry.kt", // SVG endpoint-to-center arc formulas.
        "$DOCUMENT_PATH/path/ArcToCubic.kt", // Trigonometric arc-to-Bézier conversion.
        "$DOCUMENT_PATH/path/internal/domain/ShapeGeometry.kt", // Parametric geometry of primitive shapes.
    )

private val dataTableFiles: Set<String> =
    setOf(
        "$DOCUMENT_PATH/paint/internal/inbound/CssNamedColors.kt", // CSS named-color keywords and channel values.
        "$PROJECT_DOMAIN_PATH/FilterTransferTables.kt", // Spec-formula coefficients for transfer functions.
        "$CORE_WRITER_PATH/FilterFunctionMatrices.kt", // Spec coefficients of the filter functions that are matrices.
    )

internal const val BUILD_TWINS_PROCESSOR_PATH: String =
    "build-logic/build-twins-ksp/src/main/kotlin/com/parsleyj/vektor/buildksp/BuildTwinsProcessor.kt"

private val codeGenerationFunctions: Set<String> = setOf("append", "appendLine", "buildString")
private val codeGenerationInitializers: Set<String> =
    setOf("process/scopeImports", "process/twinImports", "detachedSignature/block", "detachedForm/args")
private val structuralNumbers: Set<Double> = setOf(0.0, 1.0, -1.0, 2.0, 0.5)

internal fun magicLiterals(source: Source): List<Finding> {
    if (source.isTestSource || source.path in dataTableFiles) {
        return emptyList()
    }
    return source.psi.collectDescendantsOfType<KtExpression>().mapNotNull { literal ->
        val magic =
            when (literal) {
                is KtStringTemplateExpression -> {
                    !isFormattingString(literal = literal) && !isExemptStringUsage(source = source, literal = literal)
                }

                is KtConstantExpression -> {
                    source.path !in geometryFiles && isMagicNumber(literal = literal) &&
                        !isCssFilterMatrixCoefficient(source = source, literal = literal)
                }

                else -> {
                    false
                }
            }
        if (!magic || literal.parentsWithSelf.any(predicate = ::literalExemption) ||
            isExemptInlineData(source = source, literal = literal) ||
            isInlineSampleContent(path = source.path, literal = literal)
        ) {
            null
        } else {
            Finding(element = literal, reason = "unnamed-literal")
        }
    }
}

private val diagnosticFunctions: Set<String> = setOf("error", "require", "check", "requireNotNull", "checkNotNull")
private val exceptionName: Regex = Regex(pattern = "(?:[A-Z].*)?(?:Exception|Error|Throwable)")

private fun isFormattingString(literal: KtStringTemplateExpression): Boolean {
    val fixedText =
        literal.entries.joinToString(separator = "") { entry ->
            when (entry) {
                is KtLiteralStringTemplateEntry -> entry.text
                is KtEscapeStringTemplateEntry -> entry.unescapedValue
                else -> ""
            }
        }
    if (literal.hasInterpolation()) {
        return fixedText.all { it.isWhitespace() || it in "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~" }
    }
    if (fixedText.all(predicate = Char::isWhitespace)) {
        return true
    }
    val argument = literal.parent as? KtValueArgument ?: return false
    val call = argument.getStrictParentOfType<KtCallElement>() ?: return false
    return when (call.calleeExpression?.text) {
        "joinToString", "joinTo" -> {
            argument.isArgument(
                call = call,
                name = "separator",
                index =
                    if (call.calleeExpression?.text == "joinTo") {
                        1
                    } else {
                        0
                    },
            ) &&
                fixedText.all { it.isWhitespace() || it in ",:;|./-" }
        }

        "removeSurrounding" -> {
            fixedText == "\"" || fixedText == "'"
        }

        else -> {
            false
        }
    }
}

private fun isExemptStringUsage(
    source: Source,
    literal: KtStringTemplateExpression,
): Boolean {
    if (
        (
            source.path.startsWith(prefix = "$CORE_PATH/") ||
                source.path.startsWith(prefix = "$DOCUMENT_PATH/") ||
                source.path.startsWith(prefix = "$SCENE_PATH/") ||
                source.path.startsWith(prefix = "$PROJECT_DOMAIN_PATH/") ||
                source.path.startsWith(prefix = "$CORE_WRITER_PATH/")
        ) &&
        (
            isInlineVocabulary(source = source, literal = literal) ||
                isCoreInlineDiagnostic(source = source, literal = literal)
        )
    ) {
        return true
    }
    val argument = stringArgument(message = literal)
    val call = argument?.getStrictParentOfType<KtCallElement>()
    if (isParserInlineSpelling(source = source, literal = literal) ||
        isParserInlineDiagnostic(source = source, literal = literal, argument = argument, call = call)
    ) {
        return true
    }
    if (argument != null && call != null && isDiagnosticArgument(source = source, call = call, argument = argument)) {
        return true
    }
    if (source.path != BUILD_TWINS_PROCESSOR_PATH) {
        return false
    }
    val function = literal.getStrictParentOfType<KtNamedFunction>()?.name
    val property = literal.getStrictParentOfType<KtProperty>()?.name
    if ("$function/$property" in codeGenerationInitializers &&
        literal.getStrictParentOfType<KtStringTemplateExpression>() == null
    ) {
        return true
    }
    val generationArgument = stringArgument(message = literal, includeIfBranches = true) ?: return false
    val generationCall = generationArgument.getStrictParentOfType<KtCallElement>() ?: return false
    val name = generationCall.calleeExpression?.text
    return name in codeGenerationFunctions ||
        (name == "write" && generationArgument.isArgument(call = generationCall, name = "header", index = 3)) ||
        (
            function == "paramText" && name == "Regex" &&
                generationArgument.isArgument(call = generationCall, name = "pattern", index = 0)
        ) ||
        (name == "info" && (generationCall.parent as? KtQualifiedExpression)?.receiverExpression?.text == "logger") ||
        (name == "location" && generationArgument.isArgument(call = generationCall, name = "what", index = 1))
}

// These sites are spelling tables: an extra declaration would just repeat the wire name.
private fun isInlineVocabulary(
    source: Source,
    literal: KtStringTemplateExpression,
): Boolean {
    if (source.path == "$CORE_WRITER_PATH/Xml.kt" &&
        (isXmlEscapeEntry(literal = literal) || isXmlPunctuation(literal = literal))
    ) {
        return true
    }
    if (literal.entries.singleOrNull() !is KtLiteralStringTemplateEntry) {
        return false
    }
    val name = literal.entries.single().text
    val argument = literal.parent as? KtValueArgument
    val call = argument?.parent?.parent as? KtCallExpression
    val callee = call?.calleeExpression?.text
    if (source.path == CORE_STYLE_PROPS_PATH && callee == "StyleProp") {
        val row = call.parent as? KtProperty
        return row?.isTopLevel == true && row.name?.endsWith(suffix = "Prop") == true &&
            argument.isArgument(call = call, name = "cssName", index = 0) && cssPropertyName.matches(input = name)
    }
    if (source.path in writerMarkupFiles && argument != null && call != null && markupName.matches(input = name)) {
        val receiver = (call.parent as? KtDotQualifiedExpression)?.receiverExpression?.text
        val isXmlNameCall =
            when (callee) {
                "attr", "XmlAttribute", "element", "runElement" -> receiver == null
                "Element" -> receiver == "XmlNode"
                else -> false
            }
        if (isXmlNameCall && argument.isArgument(call = call, name = "name", index = 0)) {
            return true
        }
    }
    val function = literal.getStrictParentOfType<KtNamedFunction>()?.name
    val entry = literal.parent as? KtWhenEntry ?: return false
    if (entry.expression != literal) {
        return false
    }
    val modelName =
        entry.conditions
            .singleOrNull()
            ?.text
            ?.substringAfterLast(delimiter = '.') ?: return false
    return when (source.path) {
        "$CORE_WRITER_PATH/Formatting.kt" ->
            function in setOf("length", "preserveAspectRatio") &&
                name.echoes(modelName = modelName)

        "$CORE_WRITER_PATH/PaintServerWriting.kt" -> function == "spreadMethod" && name.echoes(modelName = modelName)

        "$CORE_WRITER_PATH/StyleWriting.kt" -> function == "shapeRendering" && name.echoes(modelName = modelName)

        else -> false
    }
}

private fun isXmlEscapeEntry(literal: KtStringTemplateExpression): Boolean {
    val function = literal.getStrictParentOfType<KtNamedFunction>()?.name
    val argument = literal.parent as? KtValueArgument ?: return false
    val call = argument.parent.parent as? KtCallExpression ?: return false
    return function in setOf("escapeText", "escapeAttribute") && call.calleeExpression?.text == "replace" &&
        (
            (
                argument.isArgument(call = call, name = "oldValue", index = 0) &&
                    literal.text in setOf("\"&\"", "\"<\"", "\">\"", "\"\\\"\"")
            ) ||
                (
                    argument.isArgument(call = call, name = "newValue", index = 1) && literal.entries
                        .singleOrNull()
                        ?.text
                        ?.let(block = xmlEntity::matches) == true
                )
        )
}

private fun isXmlPunctuation(literal: KtStringTemplateExpression): Boolean {
    // Keep complete XML delimiters in appendNode, including the multiline append chain.
    val argument = literal.parent as? KtValueArgument ?: return false
    val call = argument.getStrictParentOfType<KtCallExpression>() ?: return false
    val receiver = (call.parent as? KtDotQualifiedExpression)?.receiverExpression ?: return false
    val builder = generateSequence(seed = receiver) { (it as? KtDotQualifiedExpression)?.receiverExpression }.last()
    return literal.getStrictParentOfType<KtNamedFunction>()?.name == "appendNode" &&
        call.calleeExpression?.text == "append" && argument.isArgument(call = call, name = "value", index = 0) &&
        builder.text == "sb" &&
        literal.text in setOf("\"=\\\"\"", "\"/>\"", "\"</\"")
}

private fun String.echoes(modelName: String): Boolean =
    equals(other = modelName.replace(oldValue = "_", newValue = ""), ignoreCase = true)

private fun isCoreInlineDiagnostic(
    source: Source,
    literal: KtStringTemplateExpression,
): Boolean {
    val function = literal.getStrictParentOfType<KtNamedFunction>()
    if (source.path == "$DOCUMENT_PATH/model/SvgPages.kt" && function?.name == "unknownPage" &&
        function.bodyExpression == literal
    ) {
        return true
    }
    if (source.path == "$PROJECT_DOMAIN_PATH/ExpandUses.kt" &&
        isUseCycleSeparator(literal = literal)
    ) {
        return true
    }
    if (source.path == "$CORE_WRITER_PATH/Xml.kt" && function?.name == "writable") {
        val entry = literal.parent as? KtWhenEntry
        if (entry?.expression == literal && entry.getStrictParentOfType<KtProperty>()?.name == "problem") {
            return true
        }
    }
    val argument = stringArgument(message = literal) ?: return false
    val call = argument.getStrictParentOfType<KtCallExpression>() ?: return false
    val callee = call.calleeExpression?.text
    return when (source.path) {
        "$DOCUMENT_PATH/model/internal/domain/DocumentEdits.kt",
        "$DOCUMENT_PATH/model/internal/domain/DocumentRebuild.kt",
        "$DOCUMENT_PATH/model/SvgPages.kt",
        -> {
            when (callee) {
                "asContainerOrError", "asSvgOrError" -> argument.isArgument(call = call, name = "where", index = 0)
                "unknownPage" -> argument.isArgument(call = call, name = "what", index = 0)
                else -> false
            }
        }

        in writerMarkupFiles, "$CORE_WRITER_PATH/Xml.kt" -> {
            when (callee) {
                "unsupported" -> {
                    (call.parent as? KtDotQualifiedExpression)?.receiverExpression?.text == "scope" &&
                        argument.isArgument(call = call, name = "what", index = 2)
                }

                "report" -> {
                    source.path in styleReportFiles && argument.isArgument(call = call, name = "message", index = 0)
                }

                else -> {
                    false
                }
            }
        }

        else -> {
            false
        }
    }
}

private fun isUseCycleSeparator(literal: KtStringTemplateExpression): Boolean {
    val call = literal.getStrictParentOfType<KtCallExpression>() ?: return false
    val argument = literal.parent as? KtValueArgument ?: return false
    val template = literal.getStrictParentOfType<KtStringTemplateExpression>() ?: return false
    return literal.text == "\" -> \"" && call.calleeExpression?.text == "joinToString" &&
        argument.isArgument(call = call, name = "separator", index = 0) &&
        template.entries.firstOrNull()?.text == "use cycle: "
}

internal fun KtValueArgument.isArgument(
    call: KtCallElement,
    name: String,
    index: Int,
): Boolean =
    getArgumentName()?.asName?.asString()?.let { it == name } ?: (call.valueArguments.getOrNull(index = index) == this)

internal fun stringArgument(
    message: KtStringTemplateExpression,
    includeIfBranches: Boolean = false,
): KtValueArgument? {
    val argument =
        message.parentsWithSelf
            .zipWithNext()
            .takeWhile { link ->
                val child = link.first
                val parent = link.second
                when (parent) {
                    is KtBinaryExpression -> {
                        parent.operationToken == KtTokens.PLUS
                    }

                    is KtBlockExpression -> {
                        parent.statements.lastOrNull() == child &&
                            (
                                parent.parent is KtFunctionLiteral ||
                                    (includeIfBranches && isIfBranch(element = parent.parent))
                            )
                    }

                    is KtParenthesizedExpression, is KtLambdaExpression, is KtFunctionLiteral,
                    is KtStringTemplateEntry, is KtStringTemplateExpression,
                    -> {
                        true
                    }

                    is KtIfExpression -> {
                        includeIfBranches && isIfBranch(element = child)
                    }

                    else -> {
                        includeIfBranches && isIfBranch(element = parent)
                    }
                }
            }.lastOrNull()
            ?.second ?: message
    return argument.parent as? KtValueArgument
}

private fun isIfBranch(element: PsiElement): Boolean =
    element.node.elementType == KtNodeTypes.THEN || element.node.elementType == KtNodeTypes.ELSE

private fun isDiagnosticArgument(
    source: Source,
    call: KtCallElement,
    argument: KtValueArgument,
): Boolean {
    val site = qualifiedSite(selector = call)
    val name = importedName(source = source, name = call.calleeExpression?.text.orEmpty())
    val qualifiedName = site?.let { "${it.receiverExpression.text}.$name" } ?: name
    if (qualifiedName.removePrefix(prefix = "kotlin.") in diagnosticFunctions ||
        exceptionName.matches(input = qualifiedName.substringAfterLast(delimiter = '.'))
    ) {
        return true
    }
    val projectName =
        if ('.' in qualifiedName) {
            qualifiedName
        } else {
            source.psi.importDirectives
                .firstOrNull {
                    !it.isAllUnder && it.aliasName == null &&
                        importPath(element = it).substringAfterLast(delimiter = '.') == name
                }?.let(block = ::importPath) ?: "${source.psi.packageFqName.asString()}.$name"
        }
    return when (projectName) {
        "com.parsleyj.vektor.conformance.schemaError" -> argument.isArgument(call = call, name = "message", index = 0)
        "com.parsleyj.vektor.document.SvgIssue" -> argument.isArgument(call = call, name = "message", index = 1)
        else -> isTestSupportDiagnostic(path = source.path, name = projectName, call = call, argument = argument)
    }
}

private fun isTestSupportDiagnostic(
    path: String,
    name: String,
    call: KtCallElement,
    argument: KtValueArgument,
): Boolean =
    when (path) {
        "$TEST_SUPPORT_PATH/FloatAssertions.kt" -> {
            when (name) {
                "kotlin.test.fail" -> argument.isArgument(call = call, name = "message", index = 0)

                "com.parsleyj.vektor.testsupport.assertCloseTo" ->
                    argument.isArgument(
                        call = call,
                        name = "message",
                        index = 3,
                    )

                else -> false
            }
        }

        "$TEST_SUPPORT_PATH/IssueRecorder.kt" -> {
            when (name) {
                "kotlin.test.assertTrue" -> argument.isArgument(call = call, name = "message", index = 1)
                "kotlin.test.assertEquals" -> argument.isArgument(call = call, name = "message", index = 2)
                else -> false
            }
        }

        "$TEST_SUPPORT_PATH/NodeQueries.kt" -> {
            name in setOf("kotlin.test.assertNotNull", "kotlin.test.assertIs") &&
                argument.isArgument(call = call, name = "message", index = 1)
        }

        "$TEST_SUPPORT_PATH/RenderableAssertions.kt" -> {
            name == "kotlin.test.fail" && argument.isArgument(call = call, name = "message", index = 0)
        }

        else -> {
            false
        }
    }

private fun isExemptInlineData(
    source: Source,
    literal: KtExpression,
): Boolean {
    val function = literal.getStrictParentOfType<KtNamedFunction>()?.name
    return when (source.path) {
        "core-document/src/commonMain/kotlin/com/parsleyj/vektor/document/Build.kt" -> {
            // KSP copies these two default expressions verbatim into generated public functions.
            val parameter = literal.getStrictParentOfType<KtParameter>()
            function == "marker" && parameter?.name in setOf("markerWidth", "markerHeight") &&
                parameter?.defaultValue?.text in
                setOf(
                    "Length(3f, LengthUnit.USER)",
                    "Length(value = 3f, unit = LengthUnit.USER)",
                ) && literal.text == "3f"
        }

        "vektor-conformance/src/main/kotlin/com/parsleyj/vektor/conformance/CoverageScanner.kt" -> {
            when (function) {
                "isUnderTestSourceSet" -> literal.text == "\"src\""

                "findRepoRoot" -> literal.text == "\".\""

                else ->
                    literal.getStrictParentOfType<KtProperty>()?.name == "PRUNED_DIRS" &&
                        literal is KtStringTemplateExpression
            }
        }

        "infra-draw/src/commonMain/kotlin/com/parsleyj/vektor/infra/draw/assembly/ComposeInterop.kt" -> {
            function == "toComposeMatrix" &&
                literal.getStrictParentOfType<KtArrayAccessExpression>()?.indexExpressions?.contains(
                    element = literal,
                ) ==
                true
        }

        "infra-draw/src/commonMain/kotlin/com/parsleyj/vektor/infra/draw/assembly/TextLayoutVertical.kt" -> {
            function == "isUprightInVerticalText" && literal is KtConstantExpression &&
                (literal.parent as? KtBinaryExpression)?.operationToken == KtTokens.RANGE
        }

        "feature-display/in-presentation/src/commonMain/kotlin/com/parsleyj/vektor/compose/DebugOverlayDrawing.kt" -> {
            val property = literal.getStrictParentOfType<KtProperty>()
            literal is KtConstantExpression && property?.typeReference?.text == "Color" &&
                (property.initializer as? KtCallExpression)?.calleeExpression?.text == "Color"
        }

        else -> {
            false
        }
    }
}

private fun literalExemption(parent: PsiElement): Boolean =
    when {
        parent is KtAnnotationEntry || parent is KtEnumEntry -> true
        parent is KtProperty && parent.hasModifier(KtTokens.CONST_KEYWORD) -> true
        parent is KtAnnotated -> parent.annotationEntries.any { it.shortName?.asString() == "Preview" }
        else -> false
    }

private fun isMagicNumber(literal: KtConstantExpression): Boolean {
    val type = literal.node.elementType
    if (type != KtNodeTypes.INTEGER_CONSTANT && type != KtNodeTypes.FLOAT_CONSTANT) {
        return false
    }
    val prefix = literal.parent as? KtPrefixExpression
    val negative = prefix?.operationToken == KtTokens.MINUS
    val text =
        literal.text
            .replace(oldValue = "_", newValue = "")
            .lowercase()
            .trimEnd('u', 'l')
    val value =
        when {
            text.startsWith(prefix = "0x") -> text.drop(n = 2).toULongOrNull(radix = 16)?.toDouble()
            text.startsWith(prefix = "0b") -> text.drop(n = 2).toULongOrNull(radix = 2)?.toDouble()
            else -> text.trimEnd('f').toDoubleOrNull()
        } ?: return true
    return (
        if (negative) {
            -value
        } else {
            value
        }
    ) !in structuralNumbers
}

internal fun destructuring(source: Source): List<Finding> =
    source.psi
        .collectDescendantsOfType<KtDestructuringDeclaration>()
        .mapNotNull { decl -> destructuringFinding(source = source, decl = decl) }

private fun destructuringFinding(
    source: Source,
    decl: KtDestructuringDeclaration,
): Finding? {
    val loop = decl.parent as? KtForExpression
    val parameter = decl.parent as? KtParameter
    val lambda = parameter?.getStrictParentOfType<KtLambdaExpression>()
    val receiver = lambda?.getStrictParentOfType<KtCallExpression>()?.parent as? KtDotQualifiedExpression
    val expression = decl.initializer ?: loop?.loopRange ?: receiver?.receiverExpression
    val kind = decl.typeReference?.text ?: expressionKind(source = source, site = decl, expr = expression)
    val isMap = kind?.substringBefore(delimiter = '<')?.substringAfterLast(delimiter = '.') in mapTypes
    val isEntry =
        kind?.substringBefore(delimiter = '<')?.endsWith(suffix = "Map.Entry") == true ||
            kind?.substringBefore(delimiter = '<')?.endsWith(suffix = "MutableMap.MutableEntry") == true
    val directPair = kind?.substringBefore(delimiter = '<')?.substringAfterLast(delimiter = '.') == "Pair"
    val iteratedPair = (loop != null || parameter != null) && kind?.matches(regex = pairContainer) == true
    val pair = directPair || iteratedPair
    val local = decl.getStrictParentOfType<KtBlockExpression>() != null || parameter != null
    val isPrivatePair = pair && (decl.hasModifier(KtTokens.PRIVATE_KEYWORD) || local)
    val isMapIteration = isMap && (loop != null || parameter != null)
    return if (isEntry || isPrivatePair || isMapIteration) {
        null
    } else {
        Finding(element = decl, reason = "positional-destructuring")
    }
}

private val mapTypes: Set<String> =
    setOf("Map", "MutableMap", "HashMap", "LinkedHashMap", "PersistentMap", "ImmutableMap")
private val pairContainer: Regex =
    Regex(
        pattern = "(?:[\\w.]+\\.)?(?:List|Set|Iterable|Collection|Sequence|Array|ImmutableList|PersistentList)<\\s*(?:kotlin\\.)?Pair<.*>\\s*>",
    )

private fun expressionKind(
    source: Source,
    site: KtDestructuringDeclaration,
    expr: KtExpression?,
): String? =
    when (expr) {
        is KtParenthesizedExpression -> {
            expressionKind(source = source, site = site, expr = expr.expression)
        }

        is KtCallExpression -> {
            when (
                val name =
                    importedName(
                        source = source,
                        name = expr.calleeExpression?.text.orEmpty(),
                    ).substringAfterLast(delimiter = '.')
            ) {
                "mapOf", "mutableMapOf", "hashMapOf", "linkedMapOf", "emptyMap", "persistentMapOf" -> {
                    "Map"
                }

                "Pair" -> {
                    "Pair"
                }

                else -> {
                    source.psi
                        .collectDescendantsOfType<KtNamedFunction> { it.name == name }
                        .singleOrNull()
                        ?.typeReference
                        ?.text
                }
            }
        }

        is KtBinaryExpression -> {
            if (expr.operationReference.text == "to") {
                "Pair"
            } else {
                null
            }
        }

        is KtDotQualifiedExpression -> {
            val receiverType =
                expressionKind(
                    source = source,
                    site = site,
                    expr = expr.receiverExpression,
                )?.substringBefore(delimiter = '<')?.substringAfterLast(delimiter = '.')
            if (expr.selectorExpression?.text == "entries" && receiverType in mapTypes) {
                "Map.Entry"
            } else {
                null
            }
        }

        is KtNameReferenceExpression -> {
            val name = expr.getReferencedName()
            val binding =
                site.parentsWithSelf.firstNotNullOfOrNull { scope ->
                    when (scope) {
                        is KtBlockExpression -> {
                            scope.statements
                                .filterIsInstance<KtProperty>()
                                .lastOrNull { it.name == name && it.textOffset < site.textOffset }
                        }

                        is KtCallableDeclaration -> {
                            scope.valueParameters.firstOrNull { it.name == name }
                        }

                        is KtClassOrObject -> {
                            scope.declarations.filterIsInstance<KtProperty>().firstOrNull { it.name == name }
                                ?: scope.primaryConstructorParameters.firstOrNull { it.name == name }
                        }

                        is KtFile -> {
                            scope.declarations.filterIsInstance<KtProperty>().firstOrNull { it.name == name }
                        }

                        else -> {
                            null
                        }
                    }
                }
            binding?.typeReference?.text ?: when (val initializer = (binding as? KtProperty)?.initializer) {
                is KtCallExpression, is KtBinaryExpression ->
                    expressionKind(
                        source = source,
                        site = site,
                        expr = initializer,
                    )

                else -> null
            }
        }

        else -> {
            null
        }
    }

private val negativeBoolean: Regex = Regex(pattern = "(?:isNot|no)(?:[A-Z_].*|$)")
private val orderingComparisons =
    setOf(
        KtTokens.EQEQ,
        KtTokens.EXCLEQ,
        KtTokens.EQEQEQ,
        KtTokens.EXCLEQEQEQ,
        KtTokens.LT,
        KtTokens.GT,
        KtTokens.LTEQ,
        KtTokens.GTEQ,
        KtTokens.ANDAND,
        KtTokens.OROR,
        KtTokens.IN_KEYWORD,
        KtTokens.NOT_IN,
    )

internal fun positiveBooleans(source: Source): List<Finding> {
    val guards =
        source.psi
            .collectDescendantsOfType<KtNameReferenceExpression> {
                val name =
                    importedName(
                        source = source,
                        name = it.getReferencedName(),
                    ).substringAfterLast(delimiter = '.')
                !it.isInsideImport() && name in setOf("takeIf", "takeUnless")
            }.map { Finding(element = it, reason = "inverted-guard") }
    val names =
        source.psi
            .collectDescendantsOfType<KtCallableDeclaration> { decl ->
                decl.name?.matches(regex = negativeBoolean) == true && !decl.hasModifier(KtTokens.OVERRIDE_KEYWORD) &&
                    isBoolean(decl = decl)
            }.map { Finding(element = it.nameIdentifier ?: it, reason = "negative-boolean") }
    return guards + names
}

private fun isBoolean(decl: KtCallableDeclaration): Boolean {
    val type = decl.typeReference?.text
    if (type != null) {
        return type.removeSuffix(suffix = "?").substringAfterLast(delimiter = '.') == "Boolean"
    }
    val expr =
        when (decl) {
            is KtProperty -> decl.initializer
            is KtNamedFunction -> decl.bodyExpression
            is KtParameter -> decl.defaultValue
            else -> null
        }
    return when (expr) {
        is KtBinaryExpression -> expr.operationToken in orderingComparisons
        is KtPrefixExpression -> expr.operationToken == KtTokens.EXCL
        is org.jetbrains.kotlin.psi.KtIsExpression -> true
        else -> expr?.text in setOf("true", "false")
    }
}

internal fun controlFlowBlocks(source: Source): List<Finding> {
    val branches =
        source.psi.collectDescendantsOfType<KtIfExpression>().flatMap { expr ->
            val otherwise = expr.`else`
            val elseBody =
                if (otherwise is KtIfExpression) {
                    null
                } else {
                    otherwise
                }
            listOfNotNull(
                blockFinding(body = expr.then, kind = "if", header = expr.condition),
                blockFinding(body = elseBody, kind = "else", header = expr.condition),
            )
        }
    val loops =
        source.psi.collectDescendantsOfType<KtLoopExpression>().mapNotNull { loop ->
            val header =
                if (loop is KtForExpression) {
                    loop.loopRange
                } else {
                    (loop as? KtWhileExpressionBase)?.condition
                }
            blockFinding(body = loop.body, kind = "loop", header = header)
        }
    return branches + loops
}

private fun blockFinding(
    body: KtExpression?,
    kind: String,
    header: KtExpression?,
): Finding? {
    if (body == null) {
        return null
    }
    if (body is KtBlockExpression) {
        val open = body.lBrace?.textRange?.endOffset ?: return null
        val close = body.rBrace?.textRange?.startOffset ?: return null
        val text = body.containingFile.text
        val first =
            body.statements
                .firstOrNull()
                ?.textRange
                ?.startOffset ?: close
        val last =
            body.statements
                .lastOrNull()
                ?.textRange
                ?.endOffset ?: open
        if ('\n' in text.substring(startIndex = open, endIndex = first) &&
            '\n' in text.substring(startIndex = last, endIndex = close)
        ) {
            return null
        }
    }
    return Finding(
        element = body,
        reason = "$kind-block",
        identity = (
            header?.let(block = ::tokens).orEmpty() + ":" +
                tokens(element = body)
        ),
    )
}

// Bare "#N" is skipped after "&", a word character, a quote or "(" (entities, ids, url(#id)) and when
// more hex digits follow (hex colours). The remaining numeric forms are matched by their context words.
private const val TRACKER_REFERENCE_PATTERN =
    "(?<![&\\w\"'(])#\\d{1,5}(?![0-9a-fA-F])|(?<![&\\w\"'(])#\\d{1,3}[a-z]\\b|\\bissues? #\\d+|\\barch-review\\b|\\bMSK-\\d|\\bgotcha #\\d|\\b(TXT|STR|PAI|FLT)-\\d"
private const val REQUIREMENT_REFERENCE_PATTERN = "\\b(?:AC|R)-?\\d+[a-z]?\\b"
private const val COLOUR_CONTEXT_PATTERN = "colou?r|fill|stroke|background|hex|rgb"

private val trackerReference: Regex = Regex(pattern = "$TRACKER_REFERENCE_PATTERN|$REQUIREMENT_REFERENCE_PATTERN")
private val requirementReference: Regex = Regex(pattern = REQUIREMENT_REFERENCE_PATTERN)
private val colourContext: Regex = Regex(pattern = COLOUR_CONTEXT_PATTERN, option = RegexOption.IGNORE_CASE)

// K-18 (VeKTor extension): comments state facts; history lives in the changelog, ADRs and git.
// Limitation: a bare all-digit "#222" after a colour word on the same line is read as a colour.
internal fun trackerReferences(source: Source): List<Finding> {
    val comments =
        source.psi.collectDescendantsOfType<PsiComment>().flatMap { comment ->
            trackerReference
                .findAll(input = comment.text)
                .mapNotNull { match ->
                    val lineStart = comment.text.lastIndexOf(char = '\n', startIndex = match.range.first) + 1
                    val isColour =
                        match.value.startsWith(prefix = "#") &&
                            colourContext.containsMatchIn(
                                input = comment.text.substring(startIndex = lineStart, endIndex = match.range.first),
                            )
                    val site = source.psi.findElementAt(comment.textRange.startOffset + match.range.first)
                    if (isColour || site == null) {
                        null
                    } else {
                        Finding(element = site, reason = "tracker-reference:${match.value}", identity = match.value)
                    }
                }.toList()
        }
    val strings =
        if (source.isTestSource) {
            emptyList()
        } else {
            source.psi.collectDescendantsOfType<KtStringTemplateExpression>().flatMap { literal ->
                literal.entries.filterIsInstance<KtLiteralStringTemplateEntry>().flatMap { entry ->
                    requirementReference
                        .findAll(input = entry.text)
                        .map { match ->
                            Finding(
                                element = entry,
                                reason = "tracker-reference:${match.value}",
                                identity = match.value,
                            )
                        }.toList()
                }
            }
        }
    return comments + strings
}
