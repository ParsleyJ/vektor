package com.parsleyj.vektor.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.render.PreparedSvg

/**
 * The inputs of the last completed [VektorRasterizer.prepareSvg], so a relaunch caused only by
 * the font key turning on can skip a load that already used the same inputs.
 * The font resolver counts only while the last load depended on it.
 */
private class LoadStamp(
    val document: SvgDocument,
    val assetResolver: AssetResolver,
    val slotKeys: Any?,
    val isSlot: (SvgNode) -> Boolean,
    val fontResolver: FontResolver?,
    val dependsOnFontResolver: Boolean,
) {
    fun sameInputs(
        document: SvgDocument,
        assetResolver: AssetResolver,
        slotKeys: Any?,
        isSlot: (SvgNode) -> Boolean,
        fontResolver: FontResolver?,
    ): Boolean =
        this.document === document &&
            this.assetResolver == assetResolver &&
            this.slotKeys == slotKeys &&
            this.isSlot == isSlot &&
            (!dependsOnFontResolver || this.fontResolver == fontResolver)
}

/**
 * Load + project [document] asynchronously, seeded with the unloaded
 * projection so frame 0 draws immediately. Keyed on the document, asset
 * resolver and slot identity; [fontResolver] joins the keys only once the last
 * load rasterized a nested-SVG `<image>` ([PreparedSvg.dependsOnFontResolver],
 * issue #342). A document without nested SVG images therefore never re-loads
 * on a resolver change, even an unremembered one.
 */
@Composable
internal fun producePreparedSvg(
    document: SvgDocument,
    assetResolver: AssetResolver,
    slotKeys: Any?,
    isSlot: (SvgNode) -> Boolean,
    fontResolver: FontResolver?,
    onIssue: (SvgIssue) -> Unit,
): State<PreparedSvg> {
    val stamp: MutableState<LoadStamp?> = remember { mutableStateOf(null) }
    val fontKey =
        if (stamp.value?.dependsOnFontResolver == true) {
            fontResolver
        } else {
            null
        }
    return produceState(
        initialValue = VektorRasterizer.prepareSvgUnloaded(document, isSlot, onIssue),
        document,
        assetResolver,
        slotKeys,
        isSlot,
        fontKey,
    ) {
        if (stamp.value?.sameInputs(document, assetResolver, slotKeys, isSlot, fontResolver) == true) {
            return@produceState
        }
        val loaded = VektorRasterizer.prepareSvg(document, assetResolver, onIssue, isSlot, fontResolver)
        value = loaded
        stamp.value = LoadStamp(document, assetResolver, slotKeys, isSlot, fontResolver, loaded.dependsOnFontResolver)
    }
}
