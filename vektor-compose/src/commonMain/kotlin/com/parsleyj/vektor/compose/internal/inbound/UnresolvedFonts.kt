package com.parsleyj.vektor.compose.internal.inbound

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.render.prepareSvgUnloaded
import com.parsleyj.vektor.render.reportUnresolvedFonts

/** The issues of the last document whose fonts were checked. Not observed. */
private class CheckedFonts {
    var document: SvgDocument? = null
    var issues: List<SvgIssue> = emptyList()
}

/**
 * Gives [onIssue] the font families of [document] that [fontResolver] doesn't have. An edited document
 * gives only the issues it didn't have before. [preparation] is not read in the composition.
 */
@Composable
internal fun ReportUnresolvedFonts(
    document: SvgDocument,
    preparation: State<PreparedDocument>,
    fontResolver: FontResolver,
    maxCreatedElements: Int,
    onIssue: (SvgIssue) -> Unit,
) {
    val last = remember(fontResolver) { CheckedFonts() }
    LaunchedEffect(document, fontResolver, maxCreatedElements) {
        // The source already on screen, whose projection is in the memo.
        val tree = VektorRasterizer.prepareSvgUnloaded(preparation.value.source, maxCreatedElements).tree
        val issues = mutableListOf<SvgIssue>()
        reportUnresolvedFonts(tree, fontResolver, issues::add)
        val before = last.document
        if (last.issues.isEmpty() || before == null || !document.isEditOf(before)) {
            issues.forEach(onIssue)
        } else {
            issues.without(last.issues).forEach(onIssue)
        }
        last.document = document
        last.issues = issues
    }
}
