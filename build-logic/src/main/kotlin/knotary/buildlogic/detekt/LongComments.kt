package knotary.buildlogic.detekt

import com.intellij.psi.PsiComment
import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.psiUtil.getNonStrictParentOfType

private const val LONGEST_LINE: Int = 120

/** GL-03 for lines that end in a comment. ktlint limits the others. A link stays whole. */
class LongComments(
    config: Config,
) : Rule(config = config, description = "A comment has lines as short as code has.") {
    override fun visitKtFile(file: KtFile) {
        super.visitKtFile(file)
        var end = -1
        for (line in file.text.lineSequence()) {
            end += line.length + 1
            if (line.length > LONGEST_LINE && "://" !in line) {
                val last = file.findElementAt(end - 1)
                if (last?.getNonStrictParentOfType<PsiComment>() != null) {
                    report(
                        finding =
                            Finding(
                                entity = Entity.from(element = last),
                                message = "This comment's line is longer than $LONGEST_LINE.",
                            ),
                    )
                }
            }
        }
    }
}
