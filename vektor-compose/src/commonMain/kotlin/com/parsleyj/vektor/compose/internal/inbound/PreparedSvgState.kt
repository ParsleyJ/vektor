package com.parsleyj.vektor.compose.internal.inbound

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import com.parsleyj.vektor.raster.FontResolver
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.shared.render.assembly.loadAssets
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.raster.PreparedSvg
import com.parsleyj.vektor.raster.prepareSvgUnloaded

/**
 * How many text layouts the measurer of one image keeps from draw to draw, as many as the measurer
 * that draws without a composition. The renderer lays out an empty text for each text style besides
 * the texts themselves, so the 8 that Compose keeps unless told otherwise are too few for 8 texts.
 */
internal const val KEPT_TEXT_LAYOUTS: Int = 16

/**
 * What to draw for one document: the projection of [source], which is the document with its
 * pictures or, until [isLoaded], with a stand-in for each picture that is still loading.
 *
 * @property issues what the projections of this document found so far.
 */
internal class PreparedDocument(
    internal val source: SvgDocument,
    internal val prepared: PreparedSvg,
    internal val isLoaded: Boolean,
    internal val issues: List<SvgIssue>,
)

/** The state of the document that the composition shows, for the document that comes after it. Not observed. */
private class ShownDocument {
    var state: State<PreparedDocument>? = null
}

/**
 * The last load that ended: its inputs, its [pictures] and the [result] it left on screen. A plain
 * class: identity is all the state needs.
 */
private class LoadStamp(
    val document: SvgDocument,
    val assetResolver: AssetResolver,
    val fontResolver: FontResolver?,
    val maxCreatedElements: Int,
    val pictures: PictureLoad,
    val result: PreparedDocument,
) {
    val imageDecoder: ImageDecoder?
        get() = pictures.imageDecoder

    fun sameInputs(
        document: SvgDocument,
        assetResolver: AssetResolver,
        fontResolver: FontResolver?,
        maxCreatedElements: Int,
        imageDecoder: ImageDecoder?,
    ): Boolean =
        this.document === document && this.maxCreatedElements == maxCreatedElements && this.imageDecoder == imageDecoder &&
            this.assetResolver == assetResolver &&
            (!pictures.dependsOnFontResolver || this.fontResolver == fontResolver)

    /**
     * The pictures that [next] can show before its own load ends. The same reference is the same
     * picture when [nextResolver] is the resolver of this load, or when [next] is an edit of the
     * same document: with another document and another resolver it can be any picture. An edit that
     * arrives together with a new font resolver shows a nested SVG picture in the old font until
     * its load ends.
     */
    fun picturesFor(
        next: SvgDocument,
        nextResolver: AssetResolver,
    ): Map<String, DecodedImage> =
        if (assetResolver == nextResolver || next.isEditOf(other = document)) {
            pictures.byHref
        } else {
            emptyMap()
        }
}

/**
 * Whether this document comes from [other] by editing: an edit keeps the [NodeId] of every node that
 * stays, and no two documents get the same id otherwise.
 */
internal fun SvgDocument.isEditOf(other: SvgDocument): Boolean {
    var isEdit = false
    walk { node -> isEdit = isEdit || other.findById(id = node.nodeId) != null }
    return isEdit
}

/** The issues that the loads of a document and of its edits gave. Not observed. */
private class LoadIssues {
    private var document: SvgDocument? = null
    private var before: MutableList<SvgIssue> = mutableListOf()
    private var given: MutableList<SvgIssue> = mutableListOf()

    /** A load of [next] starts. What a cancelled load did not come to give still counts as given. */
    fun start(next: SvgDocument) {
        before =
            if (document?.let(block = next::isEditOf) == true) {
                (before + given).toMutableList()
            } else {
                mutableListOf()
            }
        given = mutableListOf()
        document = next
    }

    /** Remember [issue]; false when the load before gave it too. */
    fun isNew(issue: SvgIssue): Boolean {
        given += issue
        return !before.remove(element = issue)
    }

    /** The load ended, so what it did not give is mended. */
    fun end() {
        before.clear()
    }
}

/**
 * Project [document] at once, then load its pictures and project it again if there were any.
 *
 * The returned state belongs to [document]: a new document gets a new state in the same
 * composition, so nothing is ever drawn, laid out or judged against another document. Its first
 * value is a projection without the pictures that are not loaded yet. The pictures the last load
 * decoded for the same references are already in it, so an edit keeps them on screen.
 *
 * An unchanged document is projected once, plus once for each load that changes its pictures. The
 * load re-runs on a [document], [assetResolver], [imageDecoder] or [maxCreatedElements] change, and until it ends the
 * state keeps its value. A [fontResolver] change re-runs it only when the last load rasterized a nested-SVG
 * `<image>` ([PictureLoad.dependsOnFontResolver]). Text in the document itself resolves fonts at
 * draw time, so for any other document the resolver only repaints.
 *
 * [onIssue] gets the issues of a projection when it is made and those of a load as it runs, each
 * once. A picture that is still loading gives none. After an edit the projection and the load give
 * only the issues that the ones before did not have, so an animated document does not repeat them
 * on every frame. A new [assetResolver] gives those of its loads again.
 *
 * The first projection has all of [maxCreatedElements] for the document, the one after a load what
 * the pictures leave of it. So a document that goes over the limit only together with its pictures
 * is whole after an edit until its load ends.
 */
@Composable
internal fun producePreparedSvg(
    document: SvgDocument,
    assetResolver: AssetResolver,
    fontResolver: FontResolver?,
    maxCreatedElements: Int,
    onIssue: (SvgIssue) -> Unit,
    imageDecoder: ImageDecoder? = null,
    rasterizer: VektorRasterizer = VektorRasterizer.Default,
): State<PreparedDocument> {
    val lastLoad: MutableState<LoadStamp?> = remember(key1 = rasterizer) { mutableStateOf(value = null) }
    val instrumentation = LocalVektorInstrumentation.current
    // Derived, so that a finished load composes the caller again only when the answer changes.
    val dependsOnFontResolver by remember(key1 = lastLoad) {
        derivedStateOf {
            lastLoad.value?.pictures?.dependsOnFontResolver ==
                true
        }
    }
    val fontKey: FontResolver? =
        if (dependsOnFontResolver) {
            fontResolver
        } else {
            null
        }
    val shown = remember { ShownDocument() }
    val loadIssues = remember(key1 = assetResolver) { LoadIssues() }
    val state: MutableState<PreparedDocument> =
        remember(key1 = document, key2 = maxCreatedElements, key3 = rasterizer) {
            // Not observed: the caller would be composed again when the load ends.
            val last = Snapshot.withoutReadObservation { lastLoad.value }
            val before = Snapshot.withoutReadObservation { shown.state?.value }
            mutableStateOf(
                value =
                    if (last != null && last.document === document &&
                        last.maxCreatedElements == maxCreatedElements
                    ) {
                        last.result
                    } else {
                        val source =
                            document.withPictures(
                                byHref = last?.picturesFor(next = document, nextResolver = assetResolver).orEmpty(),
                            )
                        firstProjection(
                            source = source,
                            maxCreatedElements = maxCreatedElements,
                            instrumentation = instrumentation,
                            rasterizer = rasterizer,
                        ).also { first ->
                            first.issuesNotIn(before = before).forEach(action = onIssue)
                        }
                    },
            ).also { shown.state = it }
        }
    LaunchedEffect(document, assetResolver, fontKey, maxCreatedElements, imageDecoder, rasterizer) {
        if (lastLoad.value?.sameInputs(
                document = document,
                assetResolver = assetResolver,
                fontResolver = fontResolver,
                maxCreatedElements = maxCreatedElements,
                imageDecoder = imageDecoder,
            ) ==
            true
        ) {
            return@LaunchedEffect
        }
        // The pictures come first and the document gets what they leave, as in a single headless call.
        val budget = CreationBudget(maxCreatedElements = maxCreatedElements)
        loadIssues.start(next = document)
        val giveNew: (SvgIssue) -> Unit = { issue ->
            if (loadIssues.isNew(issue = issue)) {
                onIssue(issue)
            }
        }
        val pictures =
            PictureLoad(
                assetResolver = assetResolver,
                fontResolver = fontResolver,
                budget = budget,
                onIssue = giveNew,
                imageDecoder = imageDecoder,
                rasterizer = rasterizer,
            )
        val loaded = loadAssets(doc = document, resolver = pictures, decoder = pictures, onIssue = giveNew)
        val result =
            finishLoad(
                current = state.value,
                loaded = loaded,
                budget = budget,
                onIssue = giveNew,
                instrumentation = instrumentation,
                rasterizer = rasterizer,
            )
        loadIssues.end()
        state.value = result
        lastLoad.value =
            LoadStamp(
                document = document,
                assetResolver = assetResolver,
                fontResolver = fontResolver,
                maxCreatedElements = maxCreatedElements,
                pictures = pictures,
                result = result,
            )
    }
    return state
}

/** The projection of [source], a document before its load. */
private fun firstProjection(
    source: SvgDocument,
    maxCreatedElements: Int,
    instrumentation: VektorInstrumentation?,
    rasterizer: VektorRasterizer,
): PreparedDocument {
    val issues = mutableListOf<SvgIssue>()
    instrumentation?.countProjection()
    val prepared =
        rasterizer.prepareSvgUnloaded(
            document = source,
            maxCreatedElements = maxCreatedElements,
            onIssue = issues::add,
        )
    return PreparedDocument(source = source, prepared = prepared, isLoaded = false, issues = issues)
}

/** The issues that are new since [before], which are all of them when this document is no edit of that one. */
private fun PreparedDocument.issuesNotIn(before: PreparedDocument?): List<SvgIssue> =
    if (before == null || issues.isEmpty() || before.issues.isEmpty() || !source.isEditOf(other = before.source)) {
        issues
    } else {
        issues.without(known = before.issues)
    }

/** These issues without one for each equal issue in [known]. */
internal fun List<SvgIssue>.without(known: List<SvgIssue>): List<SvgIssue> {
    val repeated = known.toMutableList()
    return filterNot(predicate = repeated::remove)
}

/**
 * The projection of [loaded], which is the one in [current] when the load changed nothing.
 * [onIssue] gets only the issues that [current] has not reported already. Issues are compared by
 * content: an image that is not loaded can bring an issue with the same text as one of another
 * element, and the two are then reported as one. What the pictures created is gone from [budget].
 */
private fun finishLoad(
    current: PreparedDocument,
    loaded: SvgDocument,
    budget: CreationBudget,
    onIssue: (SvgIssue) -> Unit,
    instrumentation: VektorInstrumentation?,
    rasterizer: VektorRasterizer,
): PreparedDocument {
    if (loaded === current.source) {
        return PreparedDocument(source = loaded, prepared = current.prepared, isLoaded = true, issues = current.issues)
    }
    val issues = mutableListOf<SvgIssue>()
    instrumentation?.countProjection()
    val prepared = rasterizer.prepareSvgUnloaded(document = loaded, budget = budget, onIssue = issues::add)
    val unreported = issues.without(known = current.issues)
    unreported.forEach(action = onIssue)
    return PreparedDocument(source = loaded, prepared = prepared, isLoaded = true, issues = current.issues + unreported)
}
