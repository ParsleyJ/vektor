package com.parsleyj.vektor.konsist

import org.jetbrains.kotlin.KtNodeTypes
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
import org.jetbrains.kotlin.psi.KtWhileExpressionBase
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import org.jetbrains.kotlin.psi.psiUtil.parentsWithSelf

private const val CORE_PATH: String = "vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core"

private val geometryFiles: Set<String> =
    setOf(
        "$CORE_PATH/path/ArcGeometry.kt", // SVG endpoint-to-center arc formulas.
        "$CORE_PATH/path/ArcToCubic.kt", // Trigonometric arc-to-Bézier conversion.
        "$CORE_PATH/path/internal/ShapeGeometry.kt", // Parametric geometry of primitive shapes.
    )

private val dataTableFiles: Set<String> =
    setOf(
        "$CORE_PATH/paint/internal/CssNamedColors.kt", // CSS named-color keywords and channel values.
        "$CORE_PATH/projection/internal/FilterTransferTables.kt", // Spec-formula coefficients for transfer functions.
    )

internal const val BUILD_TWINS_PROCESSOR_PATH: String =
    "vektor-build-ksp/src/main/kotlin/com/parsleyj/vektor/buildksp/BuildTwinsProcessor.kt"

private val codeGenerationFunctions: Set<String> = setOf("append", "appendLine", "buildString")
private val codeGenerationInitializers: Set<String> =
    setOf("process/scopeImports", "process/twinImports", "detachedSignature/block", "detachedForm/args")
private val structuralNumbers: Set<Double> = setOf(0.0, 1.0, -1.0, 2.0, 0.5)

internal fun magicLiterals(source: Source): List<Finding> {
    if (source.path in dataTableFiles) {
        return emptyList()
    }
    return source.psi.collectDescendantsOfType<KtExpression>().mapNotNull { literal ->
        val magic =
            when (literal) {
                is KtStringTemplateExpression -> !isFormattingString(literal) && !isExemptStringUsage(source, literal)
                is KtConstantExpression -> source.path !in geometryFiles && isMagicNumber(literal)
                else -> false
            }
        if (!magic || literal.parentsWithSelf.any(::literalExemption) || isExemptInlineData(source, literal)) {
            null
        } else {
            Finding(literal, "unnamed-literal")
        }
    }
}

private val diagnosticFunctions: Set<String> = setOf("error", "require", "check", "requireNotNull", "checkNotNull")
private val exceptionName: Regex = Regex("(?:[A-Z].*)?(?:Exception|Error|Throwable)")

private fun isFormattingString(literal: KtStringTemplateExpression): Boolean {
    val fixedText =
        literal.entries.joinToString("") { entry ->
            when (entry) {
                is KtLiteralStringTemplateEntry -> entry.text
                is KtEscapeStringTemplateEntry -> entry.unescapedValue
                else -> ""
            }
        }
    if (literal.hasInterpolation()) {
        return fixedText.all { it.isWhitespace() || it in "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~" }
    }
    if (fixedText.all(Char::isWhitespace)) {
        return true
    }
    val argument = literal.parent as? KtValueArgument ?: return false
    val call = argument.getStrictParentOfType<KtCallElement>() ?: return false
    return when (call.calleeExpression?.text) {
        "joinToString", "joinTo" -> {
            argument.isArgument(call, "separator", if (call.calleeExpression?.text == "joinTo") 1 else 0) &&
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
    val argument = stringArgument(literal)
    val call = argument?.getStrictParentOfType<KtCallElement>()
    if (argument != null && call != null && isDiagnosticArgument(source, call, argument)) {
        return true
    }
    if (source.path != BUILD_TWINS_PROCESSOR_PATH) {
        return false
    }
    val function = literal.getStrictParentOfType<KtNamedFunction>()?.name
    val property = literal.getStrictParentOfType<KtProperty>()?.name
    if ("$function/$property" in codeGenerationInitializers && literal.getStrictParentOfType<KtStringTemplateExpression>() == null) {
        return true
    }
    val generationArgument = stringArgument(literal, includeIfBranches = true) ?: return false
    val generationCall = generationArgument.getStrictParentOfType<KtCallElement>() ?: return false
    val name = generationCall.calleeExpression?.text
    return name in codeGenerationFunctions ||
        (name == "write" && generationArgument.isArgument(generationCall, "header", 3)) ||
        (function == "paramText" && name == "Regex" && generationArgument.isArgument(generationCall, "pattern", 0)) ||
        (name == "info" && (generationCall.parent as? KtQualifiedExpression)?.receiverExpression?.text == "logger") ||
        (name == "location" && generationArgument.isArgument(generationCall, "what", 1))
}

private fun KtValueArgument.isArgument(
    call: KtCallElement,
    name: String,
    index: Int,
): Boolean = getArgumentName()?.asName?.asString()?.let { it == name } ?: (call.valueArguments.getOrNull(index) == this)

private fun stringArgument(
    message: KtStringTemplateExpression,
    includeIfBranches: Boolean = false,
): KtValueArgument? {
    val argument =
        message.parentsWithSelf
            .zipWithNext()
            .takeWhile { (child, parent) ->
                when (parent) {
                    is KtBinaryExpression -> {
                        parent.operationToken == KtTokens.PLUS
                    }

                    is KtBlockExpression -> {
                        parent.statements.lastOrNull() == child &&
                            (parent.parent is KtFunctionLiteral || (includeIfBranches && isIfBranch(parent.parent)))
                    }

                    is KtParenthesizedExpression, is KtLambdaExpression, is KtFunctionLiteral,
                    is KtStringTemplateEntry, is KtStringTemplateExpression,
                    -> {
                        true
                    }

                    is KtIfExpression -> {
                        includeIfBranches && isIfBranch(child)
                    }

                    else -> {
                        includeIfBranches && isIfBranch(parent)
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
    val site = (call.parent as? KtQualifiedExpression)?.takeIf { it.selectorExpression == call }
    val name = importedName(source, call.calleeExpression?.text.orEmpty())
    val qualifiedName = site?.let { "${it.receiverExpression.text}.$name" } ?: name
    if (qualifiedName.removePrefix("kotlin.") in diagnosticFunctions || exceptionName.matches(qualifiedName.substringAfterLast('.'))) {
        return true
    }
    val projectName =
        if ('.' in qualifiedName) {
            qualifiedName
        } else {
            source.psi.importDirectives
                .firstOrNull { !it.isAllUnder && it.aliasName == null && importPath(it).substringAfterLast('.') == name }
                ?.let(::importPath) ?: "${source.psi.packageFqName.asString()}.$name"
        }
    return when (projectName) {
        "com.parsleyj.vektor.conformance.schemaError" -> argument.isArgument(call, "message", 0)
        "com.parsleyj.vektor.core.SvgIssue" -> argument.isArgument(call, "message", 1)
        else -> false
    }
}

private fun isExemptInlineData(
    source: Source,
    literal: KtExpression,
): Boolean {
    val function = literal.getStrictParentOfType<KtNamedFunction>()?.name
    return when (source.path) {
        "vektor-build/src/commonMain/kotlin/com/parsleyj/vektor/Build.kt" -> {
            // KSP copies these two default expressions verbatim into generated public functions.
            val parameter = literal.getStrictParentOfType<KtParameter>()
            function == "marker" && parameter?.name in setOf("markerWidth", "markerHeight") &&
                parameter?.defaultValue?.text == "Length(3f, LengthUnit.USER)" && literal.text == "3f"
        }

        "vektor-conformance/src/main/kotlin/com/parsleyj/vektor/conformance/CoverageScanner.kt" -> {
            when (function) {
                "isUnderTestSourceSet" -> literal.text == "\"src\""
                "findRepoRoot" -> literal.text == "\".\""
                else -> literal.getStrictParentOfType<KtProperty>()?.name == "PRUNED_DIRS" && literal is KtStringTemplateExpression
            }
        }

        "vektor-render/src/commonMain/kotlin/com/parsleyj/vektor/render/ComposeInterop.kt" -> {
            function == "toComposeMatrix" &&
                literal.getStrictParentOfType<KtArrayAccessExpression>()?.indexExpressions?.contains(literal) == true
        }

        "vektor-render/src/commonMain/kotlin/com/parsleyj/vektor/render/TextLayoutVertical.kt" -> {
            function == "isUprightInVerticalText" && literal is KtConstantExpression &&
                (literal.parent as? KtBinaryExpression)?.operationToken == KtTokens.RANGE
        }

        "vektor-compose/src/commonMain/kotlin/com/parsleyj/vektor/compose/DebugOverlay.kt" -> {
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
            .replace("_", "")
            .lowercase()
            .trimEnd('u', 'l')
    val value =
        when {
            text.startsWith("0x") -> text.drop(2).toULongOrNull(16)?.toDouble()
            text.startsWith("0b") -> text.drop(2).toULongOrNull(2)?.toDouble()
            else -> text.trimEnd('f').toDoubleOrNull()
        } ?: return true
    return (if (negative) -value else value) !in structuralNumbers
}

internal fun destructuring(source: Source): List<Finding> =
    source.psi
        .collectDescendantsOfType<KtDestructuringDeclaration>()
        .mapNotNull { decl -> destructuringFinding(source, decl) }

private fun destructuringFinding(
    source: Source,
    decl: KtDestructuringDeclaration,
): Finding? {
    val loop = decl.parent as? KtForExpression
    val parameter = decl.parent as? KtParameter
    val lambda = parameter?.getStrictParentOfType<KtLambdaExpression>()
    val receiver = lambda?.getStrictParentOfType<KtCallExpression>()?.parent as? KtDotQualifiedExpression
    val expression = decl.initializer ?: loop?.loopRange ?: receiver?.receiverExpression
    val kind = decl.typeReference?.text ?: expressionKind(source, decl, expression)
    val isMap = kind?.substringBefore('<')?.substringAfterLast('.') in mapTypes
    val isEntry =
        kind?.substringBefore('<')?.endsWith("Map.Entry") == true ||
            kind?.substringBefore('<')?.endsWith("MutableMap.MutableEntry") == true
    val directPair = kind?.substringBefore('<')?.substringAfterLast('.') == "Pair"
    val iteratedPair = (loop != null || parameter != null) && kind?.matches(pairContainer) == true
    val pair = directPair || iteratedPair
    val local = decl.getStrictParentOfType<KtBlockExpression>() != null || parameter != null
    val isPrivatePair = pair && (decl.hasModifier(KtTokens.PRIVATE_KEYWORD) || local)
    val isMapIteration = isMap && (loop != null || parameter != null)
    return if (isEntry || isPrivatePair || isMapIteration) null else Finding(decl, "positional-destructuring")
}

private val mapTypes: Set<String> = setOf("Map", "MutableMap", "HashMap", "LinkedHashMap", "PersistentMap", "ImmutableMap")
private val pairContainer: Regex =
    Regex(
        "(?:[\\w.]+\\.)?(?:List|Set|Iterable|Collection|Sequence|Array|ImmutableList|PersistentList)<\\s*(?:kotlin\\.)?Pair<.*>\\s*>",
    )

private fun expressionKind(
    source: Source,
    site: KtDestructuringDeclaration,
    expr: KtExpression?,
): String? =
    when (expr) {
        is KtParenthesizedExpression -> {
            expressionKind(source, site, expr.expression)
        }

        is KtCallExpression -> {
            when (val name = importedName(source, expr.calleeExpression?.text.orEmpty()).substringAfterLast('.')) {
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
            if (expr.operationReference.text == "to") "Pair" else null
        }

        is KtDotQualifiedExpression -> {
            val receiverType = expressionKind(source, site, expr.receiverExpression)?.substringBefore('<')?.substringAfterLast('.')
            if (expr.selectorExpression?.text == "entries" && receiverType in mapTypes) "Map.Entry" else null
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
                is KtCallExpression, is KtBinaryExpression -> expressionKind(source, site, initializer)
                else -> null
            }
        }

        else -> {
            null
        }
    }

private val negativeBoolean: Regex = Regex("(?:isNot|no)(?:[A-Z_].*|$)")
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
                val name = importedName(source, it.getReferencedName()).substringAfterLast('.')
                !it.isInsideImport() && name in setOf("takeIf", "takeUnless")
            }.map { Finding(it, "inverted-guard") }
    val names =
        source.psi
            .collectDescendantsOfType<KtCallableDeclaration> { decl ->
                decl.name?.matches(negativeBoolean) == true && !decl.hasModifier(KtTokens.OVERRIDE_KEYWORD) && isBoolean(decl)
            }.map { Finding(it.nameIdentifier ?: it, "negative-boolean") }
    return guards + names
}

private fun isBoolean(decl: KtCallableDeclaration): Boolean {
    val type = decl.typeReference?.text
    if (type != null) {
        return type.removeSuffix("?").substringAfterLast('.') == "Boolean"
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
            listOfNotNull(
                blockFinding(expr.then, "if", expr.condition),
                blockFinding(expr.`else`?.takeUnless { it is KtIfExpression }, "else", expr.condition),
            )
        }
    val loops =
        source.psi.collectDescendantsOfType<KtLoopExpression>().mapNotNull { loop ->
            val header = if (loop is KtForExpression) loop.loopRange else (loop as? KtWhileExpressionBase)?.condition
            blockFinding(loop.body, "loop", header)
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
        if ('\n' in text.substring(open, first) && '\n' in text.substring(last, close)) {
            return null
        }
    }
    return Finding(body, "$kind-block", (header?.let(::tokens).orEmpty() + ":" + tokens(body)))
}
