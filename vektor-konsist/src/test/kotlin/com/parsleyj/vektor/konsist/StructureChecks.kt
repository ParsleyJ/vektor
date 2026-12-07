package com.parsleyj.vektor.konsist

import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnonymousInitializer
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtSecondaryConstructor
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

private val standardValueOperations: Set<String> = setOf("equals", "hashCode", "compareTo")
private val arithmetic: Set<String> = setOf("plus", "minus", "times", "div", "rem", "unaryPlus", "unaryMinus")

internal fun customOperators(source: Source): List<Finding> =
    source.psi
        .collectDescendantsOfType<KtNamedFunction> { fn ->
            val owner = (fn.parent.parent as? KtClassOrObject)
            val isValueArithmetic = fn.name in arithmetic && owner?.hasModifier(KtTokens.VALUE_KEYWORD) == true
            val customOperator = fn.hasModifier(KtTokens.OPERATOR_KEYWORD) && fn.name !in standardValueOperations && !isValueArithmetic
            fn.hasModifier(KtTokens.INFIX_KEYWORD) || customOperator
        }.map { Finding(it.nameIdentifier ?: it, "custom-operation") }

internal fun memberOrder(source: Source): List<Finding> =
    source.psi.collectDescendantsOfType<KtClassOrObject>().flatMap { owner ->
        var highest = -1
        owner.declarations.mapNotNull { member ->
            val rank = memberRank(member) ?: return@mapNotNull null
            if (rank < highest) {
                Finding((member as? KtNamedDeclaration)?.nameIdentifier ?: member, "misordered-member", memberIdentity(member))
            } else {
                highest = rank
                null
            }
        }
    }

private fun memberRank(member: KtDeclaration): Int? =
    when (member) {
        is KtObjectDeclaration -> if (member.isCompanion()) 4 else null
        is KtProperty, is KtAnonymousInitializer -> 0
        is KtSecondaryConstructor -> 1
        is KtNamedFunction -> if (member.hasModifier(KtTokens.PRIVATE_KEYWORD)) 3 else 2
        else -> null
    }

private fun memberIdentity(member: KtDeclaration): String =
    when (member) {
        is KtNamedDeclaration -> member.name ?: "companion"
        is KtSecondaryConstructor -> member.valueParameters.joinToString(",") { it.typeReference?.text.orEmpty() }
        else -> tokens(member)
    }

private val factoryName: Regex = Regex("(?:from|parse|of|create|empty|decode)(?:[A-Z_].*)?")
private val constantName: Regex = Regex("[A-Z][A-Z0-9_]*")

internal fun companionContents(source: Source): List<Finding> =
    source.psi
        .collectDescendantsOfType<KtObjectDeclaration>()
        .filter { it.isCompanion() }
        .flatMap { companion -> companion.declarations.filterNot(::isConstantOrFactory) }
        .map { Finding((it as? KtNamedDeclaration)?.nameIdentifier ?: it, "non-factory-companion-member", memberIdentity(it)) }

private fun isConstantOrFactory(member: KtDeclaration): Boolean =
    when (member) {
        is KtProperty -> {
            val namedConstant = member.name?.matches(constantName) == true && member.initializer != null
            val constant = member.hasModifier(KtTokens.CONST_KEYWORD) || namedConstant
            !member.isVar && !member.hasDelegate() && member.getter == null && constant
        }

        is KtNamedFunction -> {
            member.name?.matches(factoryName) == true
        }

        else -> {
            false
        }
    }

internal fun reflectionImports(source: Source): List<Finding> =
    source.psi.importDirectives
        .filter { directive ->
            val path = importPath(directive)
            val packages = setOf("kotlin.reflect", "java.lang.reflect")
            packages.any { path == it || path.startsWith("$it.") }
        }.map { Finding(it, "reflection-import") }
