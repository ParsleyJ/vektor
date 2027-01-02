package knotary.buildlogic.detekt

import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiWhiteSpace
import com.intellij.psi.util.PsiTreeUtil
import dev.detekt.api.AutoCorrectable
import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.modifiedText
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtLoopExpression

/**
 * K-10: every `if`, `else`, `for`, `while` and `do` has braces, and a loop has its body on its own line. `else if`
 * takes none. Detekt's own rules correct nothing, and `MandatoryBracesLoops` lets a loop on one line go without.
 *
 * With auto-correct the braces and line breaks go in and nothing else changes; `ktlintFormat` indents them after.
 */
class MandatoryBraces(
    config: Config,
) : Rule(config = config, description = "Every if, else and loop has braces, a loop its body on its own line."),
    AutoCorrectable {
    private val insertions = sortedMapOf<Int, String>()

    override fun visitIfExpression(expression: KtIfExpression) {
        super.visitIfExpression(expression)
        expression.then?.let { check(body = it, name = "if") }
        val otherwise = expression.`else`
        if (otherwise != null && otherwise !is KtIfExpression) {
            check(body = otherwise, name = "else")
        }
    }

    override fun visitLoopExpression(loopExpression: KtLoopExpression) {
        super.visitLoopExpression(loopExpression)
        val body = loopExpression.body
        if (body == null) {
            report(at = loopExpression, message = "This loop has no braces.")
        } else if (body is KtBlockExpression) {
            ownLines(body = body)
        } else {
            check(body = body, name = "loop")
        }
    }

    override fun postVisit(root: KtFile) {
        if (insertions.isNotEmpty()) {
            val text = StringBuilder(root.text)
            insertions.entries.reversed().forEach { (offset, inserted) -> text.insert(offset, inserted) }
            root.modifiedText = text.toString()
        }
    }

    /** A [body] without braces: they go in, or it is reported. */
    private fun check(
        body: KtExpression,
        name: String,
    ) {
        if (body is KtBlockExpression) {
            return
        }
        if (!autoCorrect) {
            report(at = body, message = "This $name has no braces.")
            return
        }
        // the brace goes on the line before the body, before any comment there, and the body on a line of its own
        val gap =
            generateSequence(seed = PsiTreeUtil.prevLeaf(body)) { PsiTreeUtil.prevLeaf(it) }
                .takeWhile { it is PsiWhiteSpace || it is PsiComment }
                .toList()
        val keyword = PsiTreeUtil.prevLeaf(gap.lastOrNull() ?: body)
        if (keyword != null && gap.any { '\n' in it.text }) {
            insert(offset = keyword.textRange.endOffset, text = " {")
        } else {
            insert(offset = body.textRange.startOffset, text = "{\n")
        }
        insert(offset = body.textRange.endOffset, text = "\n}")
    }

    private fun ownLines(body: KtBlockExpression) {
        val statements: List<KtExpression> = body.statements
        if (statements.isEmpty()) {
            return
        }
        val last = statements.last()
        val before = '\n' in body.text.take(n = statements.first().startOffsetInParent)
        val after = '\n' in body.text.drop(n = last.startOffsetInParent + last.textLength)
        if (before && after) {
            return
        }
        if (!autoCorrect) {
            report(at = body, message = "The body of this loop shares a line with its braces.")
            return
        }
        if (!before) {
            body.lBrace?.let { insert(offset = it.textRange.endOffset, text = "\n") }
        }
        if (!after) {
            insert(offset = last.textRange.endOffset, text = "\n")
        }
    }

    /** Two bodies may end at one place, as in `for (a in b) for (c in d) e`: both braces go in. */
    private fun insert(
        offset: Int,
        text: String,
    ) {
        insertions[offset] = insertions[offset].orEmpty() + text
    }

    private fun report(
        at: PsiElement,
        message: String,
    ) = report(finding = Finding(entity = Entity.from(element = at), message = message))
}
