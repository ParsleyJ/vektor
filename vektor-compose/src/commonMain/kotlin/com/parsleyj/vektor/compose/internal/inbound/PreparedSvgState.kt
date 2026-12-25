package com.parsleyj.vektor.compose.internal.inbound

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
import com.parsleyj.vektor.render.PreparedSvg

/**
 * The inputs of the last completed [VektorRasterizer.prepareSvg], so a relaunch caused only by
 * the font key turning on can skip a load that already used the same inputs.
 * The font resolver counts only while the last load depended on it.
 */
private class LoadStamp(
    val document: SvgDocument,
    val assetResolver: AssetResolver,
    val fontResolver: FontResolver?,
    val maxCreatedElements: Int,
    val dependsOnFontResolver: Boolean,
) {
    fun sameInputs(
        document: SvgDocument,
        assetResolver: AssetResolver,
        fontResolver: FontResolver?,
        maxCreatedElements: Int,
    ): Boolean =
        this.document === document &&
            this.maxCreatedElements == maxCreatedElements &&
            this.assetResolver == assetResolver &&
            (!dependsOnFontResolver || this.fontResolver == fontResolver)
}

/**
 * Load + project [document] asynchronously, seeded with the unloaded
 * projection so frame 0 draws immediately. Keyed on the document, the asset
 * resolver and [maxCreatedElements]; [fontResolver] joins the keys only once the last
 * load rasterized a nested-SVG `<image>` ([PreparedSvg.dependsOnFontResolver]). A document without nested SVG images
 * therefore never re-loads
 * on a resolver change, even an unremembered one.
 */
@Composable
internal fun producePreparedSvg(
    document: SvgDocument,
    assetResolver: AssetResolver,
    fontResolver: FontResolver?,
    maxCreatedElements: Int,
    onIssue: (SvgIssue) -> Unit,
): State<PreparedSvg> {
    val stamp: MutableState<LoadStamp?> = remember { mutableStateOf(null) }
    val instrumentation = LocalVektorInstrumentation.current
    val fontKey =
        if (stamp.value?.dependsOnFontResolver == true) {
            fontResolver
        } else {
            null
        }
    // The unloaded seed below is projected on every composition of this function.
    instrumentation?.countProjection()
    return produceState(
        initialValue = VektorRasterizer.prepareSvgUnloaded(document, maxCreatedElements, onIssue),
        document,
        assetResolver,
        fontKey,
        maxCreatedElements,
    ) {
        if (stamp.value?.sameInputs(document, assetResolver, fontResolver, maxCreatedElements) == true) {
            return@produceState
        }
        instrumentation?.countProjection()
        val loaded = VektorRasterizer.prepareSvg(document, assetResolver, onIssue, fontResolver, maxCreatedElements)
        value = loaded
        stamp.value = LoadStamp(document, assetResolver, fontResolver, maxCreatedElements, loaded.dependsOnFontResolver)
    }
}
