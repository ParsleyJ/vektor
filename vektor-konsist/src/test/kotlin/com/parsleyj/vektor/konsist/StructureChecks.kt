package com.parsleyj.vektor.konsist

import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnonymousInitializer
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassBody
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtSecondaryConstructor
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtTypeReference
import org.jetbrains.kotlin.psi.KtUserType
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

private val standardValueOperations: Set<String> = setOf("equals", "hashCode", "compareTo")
private val standardObjectMethods: Set<String> = setOf("equals", "hashCode", "toString")
private val binaryArithmetic: Set<String> = setOf("plus", "minus", "times", "div")
private val nonPlainClassModifiers =
    listOf(
        KtTokens.OPEN_KEYWORD,
        KtTokens.ABSTRACT_KEYWORD,
        KtTokens.SEALED_KEYWORD,
        KtTokens.DATA_KEYWORD,
        KtTokens.INNER_KEYWORD,
    )
private const val PROJECTION_PACKAGE = "com.parsleyj.vektor.core.projection.internal.domain"

// These interface methods are callable with operator syntax in the published API.
private val publishedInvokeSignatures: Set<String> =
    setOf(
        "$PROJECTION_PACKAGE.ExpandUses.invoke(SvgDocument,IssueSink):SvgDocument",
        "$PROJECTION_PACKAGE.ProjectGeometry.invoke(SvgDocument,Rect?,IssueSink):List<Renderable>",
        "$PROJECTION_PACKAGE.ToCanvas.invoke(List<Renderable>,Affine):List<Renderable>",
        "com.parsleyj.vektor.core.style.internal.domain.CascadeStyle.invoke(SvgDocument,IssueSink):SvgDocument",
    )

internal fun customOperators(source: Source): List<Finding> =
    source.psi
        .collectDescendantsOfType<KtNamedFunction> { fn ->
            val customOperator =
                fn.hasModifier(KtTokens.OPERATOR_KEYWORD) && fn.name !in standardValueOperations &&
                    !isValueArithmetic(source = source, fn = fn) && !isPublishedOperator(fn = fn) &&
                    !isUseCaseInvoke(fn = fn)
            fn.hasModifier(KtTokens.INFIX_KEYWORD) || customOperator
        }.map { Finding(element = it.nameIdentifier ?: it, reason = "custom-operation") }

private fun isPublishedOperator(fn: KtNamedFunction): Boolean {
    if (!fn.hasModifier(KtTokens.PUBLIC_KEYWORD) || fn.typeParameters.isNotEmpty() ||
        fn.hasModifier(KtTokens.SUSPEND_KEYWORD) || fn.valueParameters.any { it.isVarArg }
    ) {
        return false
    }
    val name = fn.fqName?.asString() ?: return false
    val parameters =
        fn.valueParameters.joinToString(separator = ",") {
            it.typeReference
                ?.text
                .orEmpty()
                .filterNot(predicate = Char::isWhitespace)
        }
    val result = fn.typeReference?.text
    return when (fn.receiverTypeReference?.text) {
        null -> {
            fn.contextParameters.isEmpty() && "$name($parameters):$result" in publishedInvokeSignatures
        }

        // Literal text in the published Build DSL uses +"text" inside TextScope.
        "String" -> {
            name == "com.parsleyj.vektor.build.unaryPlus" && parameters.isEmpty() && result == null &&
                fn.contextParameters
                    .singleOrNull()
                    ?.typeReference
                    ?.text == "TextScope"
        }

        else -> {
            false
        }
    }
}

// A use-case class carries one complete intention, exposed as `useCase(args)`.
private fun isUseCaseInvoke(fn: KtNamedFunction): Boolean {
    if (fn.name != "invoke" || !fn.hasModifier(KtTokens.OPERATOR_KEYWORD)) {
        return false
    }
    if (!fn.hasModifier(KtTokens.PUBLIC_KEYWORD) && !fn.hasModifier(KtTokens.INTERNAL_KEYWORD)) {
        return false
    }
    if (fn.receiverTypeReference != null || fn.contextParameters.isNotEmpty() || fn.typeParameters.isNotEmpty()) {
        return false
    }
    val owner = (fn.parent as? KtClassBody)?.parent as? KtClass ?: return false
    return !owner.isInterface() && isClosedPlainClass(owner = owner) && isOnlyFunctionMember(owner = owner, fn = fn) &&
        isStateless(owner = owner) &&
        owner.declarations.filterIsInstance<KtClassOrObject>().all(predicate = ::isConstantCompanion)
}

// Subclasses of an open owner inherit invoke with their own state; a data or inner owner carries
// generated methods or the outer instance.
private fun isClosedPlainClass(owner: KtClass): Boolean = nonPlainClassModifiers.none { owner.hasModifier(it) }

// A supertype can carry state, so only a bare companion of constants qualifies.
private fun isConstantCompanion(nested: KtClassOrObject): Boolean =
    nested is KtObjectDeclaration && nested.isCompanion() && nested.superTypeListEntries.isEmpty() &&
        nested.declarations.all {
            it is KtProperty &&
                isConstant(property = it, companion = nested, visited = emptySet())
        }

// A `const val`, or a `val` holding a literal or naming a constant of the same companion. Any
// other reference, such as a top-level `val` or `Registry.cache`, may hold shared state.
private fun isConstant(
    property: KtProperty,
    companion: KtObjectDeclaration,
    visited: Set<KtProperty>,
): Boolean {
    if (!isPlainValue(property = property) || property in visited) {
        return false
    }
    if (property.hasModifier(KtTokens.CONST_KEYWORD)) {
        return true
    }
    return when (val initializer = property.initializer) {
        is KtConstantExpression -> {
            true
        }

        is KtStringTemplateExpression -> {
            !initializer.hasInterpolation()
        }

        is KtNameReferenceExpression -> {
            companion.declarations
                .filterIsInstance<KtProperty>()
                .filter { it.name == initializer.getReferencedName() }
                .any { isConstant(property = it, companion = companion, visited = visited + property) }
        }

        else -> {
            false
        }
    }
}

private fun isPlainValue(property: KtProperty): Boolean =
    !property.isVar && !property.hasModifier(KtTokens.LATEINIT_KEYWORD) && property.accessors.isEmpty() &&
        !property.hasDelegate()

private fun isOnlyFunctionMember(
    owner: KtClass,
    fn: KtNamedFunction,
): Boolean =
    owner.declarations.filterIsInstance<KtNamedFunction>().all {
        it == fn || (it.name in standardObjectMethods && it.hasModifier(KtTokens.OVERRIDE_KEYWORD))
    }

private fun isStateless(owner: KtClass): Boolean {
    val bodyProperties = owner.declarations.filterIsInstance<KtProperty>()
    val constructorProperties =
        owner.primaryConstructor
            ?.valueParameters
            .orEmpty()
            .filter { it.hasValOrVar() }
    return bodyProperties.all(predicate = ::isPlainValue) && constructorProperties.none { it.isMutable() }
}

private fun isValueArithmetic(
    source: Source,
    fn: KtNamedFunction,
): Boolean {
    val owner = fn.parent.parent as? KtClass ?: return false
    if ((!owner.isData() && !owner.hasModifier(KtTokens.VALUE_KEYWORD)) || fn.receiverTypeReference != null) {
        return false
    }
    if (!isSelfType(source = source, type = fn.typeReference, owner = owner)) {
        return false
    }
    return when (fn.name) {
        "unaryMinus" -> fn.valueParameters.isEmpty()

        in binaryArithmetic ->
            isSelfType(
                source = source,
                type = fn.valueParameters.singleOrNull()?.typeReference,
                owner = owner,
            )

        else -> false
    }
}

private fun isSelfType(
    source: Source,
    type: KtTypeReference?,
    owner: KtClass,
): Boolean {
    val userType = type?.typeElement as? KtUserType ?: return false
    val name = listOfNotNull(userType.qualifier?.text, userType.referencedName).joinToString(separator = ".")
    val ownerName = owner.fqName?.asString() ?: return false
    val relativeName = ownerName.removePrefix(prefix = "${source.psi.packageFqName.asString()}.")
    return importedName(source = source, name = name) in setOf(owner.name, relativeName, ownerName) &&
        userType.typeArguments.map { it.text } == owner.typeParameters.map { it.name }
}

internal fun memberOrder(source: Source): List<Finding> =
    source.psi.collectDescendantsOfType<KtClassOrObject>().flatMap { owner ->
        val order = MemberOrder()
        owner.declarations.mapNotNull(transform = order::inspect)
    }

private class MemberOrder {
    private var highest: Int = -1

    public fun inspect(member: KtDeclaration): Finding? {
        val rank = memberRank(member = member) ?: return null
        if (rank < highest) {
            return Finding(
                element = (member as? KtNamedDeclaration)?.nameIdentifier ?: member,
                reason = "misordered-member",
                identity = memberIdentity(member = member),
            )
        }
        highest = rank
        return null
    }
}

private fun memberRank(member: KtDeclaration): Int? =
    when (member) {
        is KtObjectDeclaration -> {
            if (member.isCompanion()) {
                4
            } else {
                null
            }
        }

        is KtProperty, is KtAnonymousInitializer -> {
            0
        }

        is KtSecondaryConstructor -> {
            1
        }

        is KtNamedFunction -> {
            if (member.hasModifier(KtTokens.PRIVATE_KEYWORD)) {
                3
            } else {
                2
            }
        }

        else -> {
            null
        }
    }

private fun memberIdentity(member: KtDeclaration): String =
    when (member) {
        is KtNamedDeclaration -> member.name ?: "companion"

        is KtSecondaryConstructor ->
            member.valueParameters.joinToString(
                separator = ",",
            ) { it.typeReference?.text.orEmpty() }

        else -> tokens(element = member)
    }

private val factoryName: Regex = Regex(pattern = "(?:from|parse|of|create|empty|decode)(?:[A-Z_].*)?")
private val constantName: Regex = Regex(pattern = "[A-Z][A-Z0-9_]*")
private const val MODEL_PACKAGE = "com.parsleyj.vektor.document.model"
private const val ATTRIBUTE_TYPE = "$MODEL_PACKAGE.Attribute"
private const val AFFINE_COMPANION = "com.parsleyj.vektor.document.geometry.Affine.Companion"
private const val CSS_POLICY_COMPANION = "com.parsleyj.vektor.document.CssPolicy.Companion"
private val existingFactories: Set<String> =
    setOf(
        "$AFFINE_COMPANION.identity():Affine",
        "$AFFINE_COMPANION.matrix(Float,Float,Float,Float,Float,Float):Affine",
        "$AFFINE_COMPANION.rotate(Float,Float,Float):Affine",
        "$AFFINE_COMPANION.scale(Float,Float):Affine",
        "$AFFINE_COMPANION.skewX(Float):Affine",
        "$AFFINE_COMPANION.skewY(Float):Affine",
        "$AFFINE_COMPANION.translate(Float,Float):Affine",
        "$MODEL_PACKAGE.NodeId.Companion.mint():NodeId",
        "$MODEL_PACKAGE.SvgDocument.Companion.placeholder():SvgDocument",
        "$CSS_POLICY_COMPANION.Inline(MediaSituation):CssPolicy",
    )

/** Constants that keep the names they had as the entries of an enum. */
private val existingConstants: Set<String> =
    setOf("$CSS_POLICY_COMPANION.None:CssPolicy", "$CSS_POLICY_COMPANION.Inline:CssPolicy")

internal fun companionContents(source: Source): List<Finding> =
    source.psi
        .collectDescendantsOfType<KtObjectDeclaration>()
        .filter { it.isCompanion() }
        .flatMap { companion -> companion.declarations.filterNot(predicate = ::isConstantOrFactory) }
        .map {
            Finding(
                element = (it as? KtNamedDeclaration)?.nameIdentifier ?: it,
                reason = "non-factory-companion-member",
                identity = memberIdentity(member = it),
            )
        }

private fun isConstantOrFactory(member: KtDeclaration): Boolean =
    when (member) {
        is KtProperty -> {
            val constantNameOrType =
                member.name?.matches(regex = constantName) == true || isAttributeDescriptor(property = member) ||
                    "${member.fqName?.asString()}:${member.typeReference?.text}" in existingConstants
            val constant =
                member.hasModifier(KtTokens.CONST_KEYWORD) || (member.initializer != null && constantNameOrType)
            !member.isVar && !member.hasDelegate() && member.getter == null && constant
        }

        is KtNamedFunction -> {
            member.name?.matches(regex = factoryName) == true || isExistingFactory(function = member)
        }

        else -> {
            false
        }
    }

private fun isAttributeDescriptor(property: KtProperty): Boolean {
    val type = property.typeReference?.typeElement as? KtUserType ?: return false
    val name = type.referencedName ?: return false
    val qualifier = type.qualifier
    if (qualifier != null) {
        return "${qualifier.text}.$name" == ATTRIBUTE_TYPE
    }
    val file = property.containingKtFile
    val importedType =
        file.importDirectives.firstOrNull {
            !it.isAllUnder &&
                (it.aliasName ?: importPath(element = it).substringAfterLast(delimiter = '.')) == name
        }
    return if (importedType != null) {
        importPath(element = importedType) == ATTRIBUTE_TYPE
    } else {
        "${file.packageFqName.asString()}.$name" == ATTRIBUTE_TYPE
    }
}

private fun isExistingFactory(function: KtNamedFunction): Boolean {
    if (!function.hasModifier(KtTokens.PUBLIC_KEYWORD) || function.receiverTypeReference != null ||
        function.typeParameters.isNotEmpty() || function.hasModifier(KtTokens.SUSPEND_KEYWORD)
    ) {
        return false
    }
    val name = function.fqName?.asString() ?: return false
    val parameters = function.valueParameters.joinToString(separator = ",") { it.typeReference?.text.orEmpty() }
    return function.valueParameters.none { it.isVarArg } &&
        "$name($parameters):${function.typeReference?.text}" in existingFactories
}

internal fun reflectionImports(source: Source): List<Finding> =
    source.psi.importDirectives
        .filter { directive ->
            val path = importPath(element = directive)
            val packages = setOf("kotlin.reflect", "java.lang.reflect")
            packages.any { path == it || path.startsWith(prefix = "$it.") } &&
                !isJvmParityReflection(source = source, path = path)
        }.map { Finding(element = it, reason = "reflection-import") }

private fun isJvmParityReflection(
    source: Source,
    path: String,
): Boolean =
    // The test compares compiled JVM method signatures, not the behavior of domain objects.
    source.path == "vektor-build/src/jvmTest/kotlin/com/parsleyj/vektor/BuildDslParityTest.kt" &&
        path in setOf("java.lang.reflect.Method", "java.lang.reflect.Modifier")
