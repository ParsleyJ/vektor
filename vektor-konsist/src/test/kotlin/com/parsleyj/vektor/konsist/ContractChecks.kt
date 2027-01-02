package com.parsleyj.vektor.konsist

import org.jetbrains.kotlin.com.intellij.psi.PsiComment
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.lexer.KtModifierKeywordToken
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallableDeclaration
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassBody
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtEnumEntry
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtNullableType
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtPostfixExpression
import org.jetbrains.kotlin.psi.KtPrimaryConstructor
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtSecondaryConstructor
import org.jetbrains.kotlin.psi.KtTypeAlias
import org.jetbrains.kotlin.psi.KtTypeReference
import org.jetbrains.kotlin.psi.KtUserType
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.parentsWithSelf
import org.jetbrains.kotlin.psi.psiUtil.siblings

private val visibilities: Set<KtModifierKeywordToken> =
    setOf(KtTokens.PUBLIC_KEYWORD, KtTokens.INTERNAL_KEYWORD, KtTokens.PROTECTED_KEYWORD, KtTokens.PRIVATE_KEYWORD)

internal fun explicitSignatures(source: Source): List<Finding> =
    source.psi.collectDescendantsOfType<KtDeclaration>().flatMap { declaration ->
        if (!hasStandaloneSignature(declaration = declaration) || declaration.hasModifier(KtTokens.OVERRIDE_KEYWORD) ||
            declaration.hasModifier(KtTokens.PRIVATE_KEYWORD) ||
            declaration.parentsWithSelf.any {
                it is KtBlockExpression || (it is KtClassOrObject && isHiddenType(type = it))
            }
        ) {
            return@flatMap emptyList()
        }
        val needsType = declaration is KtProperty || (declaration is KtNamedFunction && declaration.equalsToken != null)
        listOfNotNull(
            if (visibilities.none(predicate = declaration::hasModifier) &&
                !hasImplicitApiVisibility(declaration = declaration)
            ) {
                Finding(element = declaration, reason = "implicit-visibility", identity = "visibility")
            } else {
                null
            },
            if (needsType && (declaration as KtCallableDeclaration).typeReference == null) {
                Finding(element = declaration, reason = "implicit-type", identity = "type")
            } else {
                null
            },
        )
    }

private fun isHiddenType(type: KtClassOrObject): Boolean =
    type is KtEnumEntry || type.isLocal || type.hasModifier(KtTokens.PRIVATE_KEYWORD) ||
        (type is KtObjectDeclaration && type.isObjectLiteral())

private fun hasStandaloneSignature(declaration: KtDeclaration): Boolean =
    when (declaration) {
        is KtNamedFunction -> declaration.name != null
        is KtClassOrObject -> true
        is KtSecondaryConstructor -> (declaration.getContainingClassOrObject() as? KtClass)?.isEnum() != true
        is KtParameter -> declaration.hasValOrVar() && declaration.ownerFunction is KtPrimaryConstructor
        is KtProperty -> !declaration.isLocal
        is KtTypeAlias -> true
        else -> false
    }

private fun hasImplicitApiVisibility(declaration: KtDeclaration): Boolean {
    // Explicit API exempts properties directly owned by data, value and annotation classes.
    val owner =
        when (declaration) {
            is KtProperty -> (declaration.parent as? KtClassBody)?.parent
            is KtParameter -> (declaration.ownerFunction as? KtPrimaryConstructor)?.getContainingClassOrObject()
            else -> null
        } as? KtClass ?: return false
    return owner.hasModifier(KtTokens.DATA_KEYWORD) || owner.isValue() || owner.isInline() || owner.isAnnotation()
}

internal fun nullBoundaries(source: Source): List<Finding> {
    val assertions =
        source.psi
            .collectDescendantsOfType<KtPostfixExpression> { it.operationToken == KtTokens.EXCLEXCL }
            .map { Finding(element = it, reason = "force-unwrap") }
    val javaNames =
        source.psi.importDirectives
            .filter { it.importedFqName?.asString()?.startsWith(prefix = "java.") == true }
            .mapNotNull { it.aliasName ?: it.importedFqName?.shortName()?.asString() }
            .toSet()
    val foreignValues =
        source.psi.collectDescendantsOfType<KtProperty>().mapNotNull { property ->
            if (property.typeReference != null) {
                return@mapNotNull null
            }
            val initializer = property.initializer as? KtDotQualifiedExpression ?: return@mapNotNull null
            val receiver = initializer.receiverExpression.text
            val typedReceiver =
                property.parentsWithSelf
                    .filterIsInstance<KtCallableDeclaration>()
                    .flatMap { it.valueParameters.asSequence() }
                    .firstOrNull { it.name == receiver }
                    ?.typeReference
                    ?.text
            if (receiver in javaNames || receiver.startsWith(prefix = "java.") || typedReceiver in javaNames ||
                typedReceiver?.startsWith(prefix = "java.") == true
            ) {
                Finding(element = initializer, reason = "inferred-java-value")
            } else {
                null
            }
        }
    return assertions + foreignValues
}

internal fun booleanArguments(source: Source): List<Finding> =
    source.psi.collectDescendantsOfType<KtValueArgument>().mapNotNull { arg ->
        val expression =
            generateSequence(seed = arg.getArgumentExpression()) {
                (it as? KtParenthesizedExpression)?.expression
            }.lastOrNull()
        if (!arg.isNamed() && expression is KtConstantExpression && expression.text in setOf("true", "false")) {
            Finding(
                element = arg,
                reason = "positional-boolean",
                identity =
                    tokens(element = arg.parent.parent) + ":" + arg.text,
            )
        } else {
            null
        }
    }

internal fun isApi(declaration: KtDeclaration): Boolean =
    declaration.parentsWithSelf.filterIsInstance<KtDeclaration>().none {
        it.hasModifier(KtTokens.PRIVATE_KEYWORD) || it.hasModifier(KtTokens.PROTECTED_KEYWORD) ||
            (it is KtProperty && it.isLocal) || (it is KtClassOrObject && it.isLocal)
    } && declaration.parentsWithSelf.drop(n = 1).none { it is org.jetbrains.kotlin.psi.KtBlockExpression }

private val vagueCollections: Set<String> =
    setOf(
        "Iterable",
        "Collection",
        "Sequence",
        "MutableIterable",
        "MutableCollection",
        "MutableList",
        "MutableSet",
        "MutableMap",
        "MutableEntry",
        "MutableIterator",
        "MutableListIterator",
    )

internal fun collectionReturns(source: Source): List<Finding> =
    source.psi.collectDescendantsOfType<KtCallableDeclaration>().mapNotNull { decl ->
        if ((decl is KtParameter && !decl.hasValOrVar()) || !isApi(declaration = decl) ||
            streamingException(decl = decl)
        ) {
            return@mapNotNull null
        }
        val type = decl.typeReference ?: return@mapNotNull null
        val element = type.typeElement
        val outer =
            (
                if (element is KtNullableType) {
                    element.innerType
                } else {
                    element
                }
            ) as? KtUserType
        if (outer != null &&
            importedName(source = source, name = outer.referencedName.orEmpty()).substringAfterLast(delimiter = '.') in
            vagueCollections
        ) {
            Finding(element = type, reason = "vague-or-mutable-return")
        } else {
            null
        }
    }

private fun streamingException(decl: KtCallableDeclaration): Boolean =
    decl
        .siblings(forward = false, withItself = false)
        .dropWhile { it is org.jetbrains.kotlin.com.intellij.psi.PsiWhiteSpace }
        .firstOrNull()
        .let { comment ->
            comment is PsiComment && comment.text.matches(regex = Regex(pattern = "// allowlist: \\S.*"))
        }

internal fun tupleSignatures(source: Source): List<Finding> =
    source.psi
        .collectDescendantsOfType<KtTypeReference>()
        .filter { type ->
            val owner = type.parent
            owner is KtDeclaration && isApi(declaration = owner) && (
                owner is KtCallableDeclaration || owner is KtTypeAlias || owner is KtClassOrObject ||
                    owner is org.jetbrains.kotlin.psi.KtTypeParameter ||
                    owner is org.jetbrains.kotlin.psi.KtTypeConstraint
            ) && !isPublishedPolygonPoints(type = type)
        }.mapNotNull { type ->
            val tuple =
                type.collectDescendantsOfType<KtUserType>().any { userType ->
                    importedName(
                        source = source,
                        name = userType.referencedName.orEmpty(),
                    ).substringAfterLast(delimiter = '.') in
                        setOf("Pair", "Triple")
                }
            if (tuple) {
                Finding(element = type, reason = "tuple-in-signature")
            } else {
                null
            }
        }

// Replacing the vertex tuple would change the published constructor, property and data-class methods.
private fun isPublishedPolygonPoints(type: KtTypeReference): Boolean {
    val parameter = type.parent as? KtParameter ?: return false
    val constructor = parameter.ownerFunction as? KtPrimaryConstructor ?: return false
    return parameter.name == "points" && parameter.hasValOrVar() && type == parameter.typeReference &&
        type.text == "ImmutableList<Pair<Length, Length>>" &&
        constructor.getContainingClassOrObject().fqName?.asString() ==
        "com.parsleyj.vektor.document.style.BasicShape.Polygon"
}

internal fun importedName(
    source: Source,
    name: String,
): String =
    source.psi.importDirectives
        .firstOrNull { it.aliasName == name }
        ?.importedFqName
        ?.asString() ?: name

internal fun importPath(element: KtImportDirective): String = element.importedFqName?.asString().orEmpty()

internal fun PsiElement.isInsideImport(): Boolean = parentsWithSelf.any { it is KtImportDirective }
