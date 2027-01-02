package com.parsleyj.vektor.compose.internal.inbound

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import com.parsleyj.vektor.raster.FontResolver
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.raster.reportUnresolvedFonts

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
    val last = remember(key1 = fontResolver) { CheckedFonts() }
    LaunchedEffect(key1 = document, key2 = fontResolver, key3 = maxCreatedElements) {
        // The tree already projected for the source on screen.
        val tree = preparation.value.prepared.tree
        val issues = mutableListOf<SvgIssue>()
        reportUnresolvedFonts(tree = tree, fontResolver = fontResolver, onIssue = issues::add)
        val before = last.document
        if (last.issues.isEmpty() || before == null || !document.isEditOf(other = before)) {
            issues.forEach(action = onIssue)
        } else {
            issues.without(known = last.issues).forEach(action = onIssue)
        }
        last.document = document
        last.issues = issues
    }
}
