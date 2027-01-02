package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.internal.domain.issueValue
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.scene.projection.FilterGraphSpec
import com.parsleyj.vektor.scene.projection.FilterInputSpec
import com.parsleyj.vektor.scene.projection.FilterNodeSpec
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

private const val SOURCE_GRAPHIC_INPUT: String = "SourceGraphic"
private const val SOURCE_ALPHA_INPUT: String = "SourceAlpha"
private const val BACKGROUND_IMAGE_INPUT: String = "BackgroundImage"
private const val BACKGROUND_ALPHA_INPUT: String = "BackgroundAlpha"
private const val FILL_PAINT_INPUT: String = "FillPaint"
private const val STROKE_PAINT_INPUT: String = "StrokePaint"

// Filter graph building (split from FilterProjection.kt): the ordered
// FilterNodeSpec list, its effective-subregion defaults, and the Filter
// Effects 9.4 `in`/`result` name resolution.

/**
 * Lower [primitives] to the ordered [FilterNodeSpec] list, resolving each
 * primitive's `in` name against the `result` names of earlier primitives
 * (last-definition-wins). Returns `null` for an empty list.
 *
 * Two-input primitives (feBlend/feComposite/feDisplacementMap)
 * resolve `in2` with the SAME rules as `in` (Filter
 * Effects §9.6); feMerge resolves one input per `feMergeNode`,
 * in document order.
 */
internal fun buildGraph(
    primitives: ImmutableList<FilterPrimitive>,
    onIssue: IssueSink,
    ctx: UnitsContext,
    scope: ProjectionScope,
    linearRgb: Boolean,
    allowColorSpaceOverrides: Boolean = true,
): FilterGraphSpec? {
    if (primitives.isEmpty()) {
        return null
    }
    val byResult = mutableMapOf<String, Int>()
    val nodes = mutableListOf<FilterNodeSpec>()
    // Effective subregion per node (SVG §15.7.3): an unset subregion (or
    // unset components) defaults to the UNION of the referenced nodes'
    // effective subregions; a standard input (SourceGraphic/SourceAlpha)
    // anywhere makes that union the whole filter region. `null` = "the
    // whole region, nothing authored upstream" — no crop is applied, which
    // keeps filters without subregions byte-identical. feTile's own default is
    // the whole region (it FILLS the region by tiling its input's tile).
    val effective = arrayOfNulls<Rect?>(size = primitives.size)
    for (index in primitives.indices) {
        val primitive = primitives[index]
        val inputs =
            resolvePrimitiveInputs(primitive = primitive, index = index, byResult = byResult, onIssue = onIssue)
        val inheritedDefault =
            when (primitive) {
                // feTile FILLS the region by tiling; generators (feFlood)
                // have no referenced input at all — both default to the
                // whole filter region per §15.7.3 (the implicit chained
                // input a generator carries is ignored).
                is FilterPrimitive.Tile,
                is FilterPrimitive.Flood,
                is FilterPrimitive.Turbulence,
                is FilterPrimitive.Image,
                -> null

                else -> unionOfInputSubregions(inputs = inputs, effective = effective)
            }
        val subregion =
            resolveSubregion(sub = primitive.subregion, ctx = ctx, inheritedDefault = inheritedDefault)
                ?: inheritedDefault
        effective[index] = subregion
        nodes +=
            FilterNodeSpec(
                op = primitiveToSpec(primitive = primitive, ctx = ctx, onIssue = onIssue, scope = scope),
                inputs = inputs,
                subregion = subregion,
                linearRgb =
                    if (allowColorSpaceOverrides) {
                        primitive.colorInterpolationLinear
                    } else {
                        null
                    },
            )
        primitive.result?.let { byResult[it] = index }
    }
    return FilterGraphSpec(nodes = nodes.toPersistentList(), region = ctx.region, linearRgb = linearRgb)
}

private fun resolvePrimitiveInputs(
    primitive: FilterPrimitive,
    index: Int,
    byResult: Map<String, Int>,
    onIssue: IssueSink,
): ImmutableList<FilterInputSpec> =
    when (primitive) {
        is FilterPrimitive.Blend -> {
            persistentListOf(
                resolveInput(name = primitive.input, index = index, byResult = byResult, onIssue = onIssue),
                resolveInput(name = primitive.input2, index = index, byResult = byResult, onIssue = onIssue),
            )
        }

        is FilterPrimitive.Composite -> {
            persistentListOf(
                resolveInput(name = primitive.input, index = index, byResult = byResult, onIssue = onIssue),
                resolveInput(name = primitive.input2, index = index, byResult = byResult, onIssue = onIssue),
            )
        }

        is FilterPrimitive.DisplacementMap -> {
            persistentListOf(
                resolveInput(name = primitive.input, index = index, byResult = byResult, onIssue = onIssue),
                resolveInput(name = primitive.input2, index = index, byResult = byResult, onIssue = onIssue),
            )
        }

        is FilterPrimitive.Merge -> {
            primitive.nodeInputs
                .map { resolveInput(name = it, index = index, byResult = byResult, onIssue = onIssue) }
                .toPersistentList()
        }

        is FilterPrimitive.GaussianBlur,
        is FilterPrimitive.DropShadow,
        is FilterPrimitive.ColorMatrix,
        is FilterPrimitive.ComponentTransfer,
        is FilterPrimitive.Offset,
        is FilterPrimitive.Flood,
        is FilterPrimitive.Morphology,
        is FilterPrimitive.ConvolveMatrix,
        is FilterPrimitive.Tile,
        is FilterPrimitive.Turbulence,
        is FilterPrimitive.DiffuseLighting,
        is FilterPrimitive.SpecularLighting,
        is FilterPrimitive.Image,
        -> {
            persistentListOf(
                resolveInput(name = primitive.input, index = index, byResult = byResult, onIssue = onIssue),
            )
        }
    }

/**
 * The §15.7.3 default subregion: the union of the referenced nodes'
 * effective subregions — or `null` ("the whole filter region") when any
 * referenced input is a standard input or an upstream node without an
 * authored subregion.
 */
private fun unionOfInputSubregions(
    inputs: ImmutableList<FilterInputSpec>,
    effective: Array<Rect?>,
): Rect? {
    var union: Rect? = null
    for (input in inputs) {
        val rect =
            when (input) {
                is FilterInputSpec.Node -> effective[input.index] ?: return null
                FilterInputSpec.SourceGraphic, FilterInputSpec.SourceAlpha -> return null
            }
        union = union?.union(other = rect) ?: rect
    }
    return union
}

/**
 * Resolve one primitive's `in` [name] to a [FilterInputSpec], given the
 * primitive's [index] and the `result`→node map of earlier primitives
 * ([byResult], last-definition-wins).
 */
private fun resolveInput(
    name: String?,
    index: Int,
    byResult: Map<String, Int>,
    onIssue: IssueSink,
): FilterInputSpec =
    when (name) {
        null -> {
            defaultInput(index = index)
        }

        SOURCE_GRAPHIC_INPUT -> {
            FilterInputSpec.SourceGraphic
        }

        SOURCE_ALPHA_INPUT -> {
            FilterInputSpec.SourceAlpha
        }

        BACKGROUND_IMAGE_INPUT, BACKGROUND_ALPHA_INPUT -> {
            // ADR-0017: enable-background is wontfix. Filter Effects L1
            // removed these keywords entirely, so per §9.4 the reference is
            // "non-existent" and treated as if `in` were unspecified — the
            // default input chain. This also matches the resvg oracle
            // (filters/enable-background/filter-on-shape.svg pins it).
            onIssue.report(
                issue =
                    SvgIssue(
                        severity = Severity.Warning,
                        message = "in=\"$name\" is unsupported (enable-background is wontfix, ADR-0017); using the default input",
                        source = null,
                    ),
            )
            defaultInput(index = index)
        }

        FILL_PAINT_INPUT, STROKE_PAINT_INPUT -> {
            onIssue.report(
                issue =
                    SvgIssue(
                        severity = Severity.Warning,
                        message = "in=\"$name\" is unsupported; using the default input",
                        source = null,
                    ),
            )
            defaultInput(index = index)
        }

        else -> {
            val node = byResult[name]
            if (node != null) {
                FilterInputSpec.Node(index = node)
            } else {
                onIssue.report(
                    issue =
                        SvgIssue(
                            severity = Severity.Warning,
                            message = "in=\"${name.issueValue()}\" does not match any earlier result; falling back to the default input",
                            source = null,
                        ),
                )
                defaultInput(index = index)
            }
        }
    }

/** The Filter Effects §9.4 unset-`in` default: previous node, or SourceGraphic for the first. */
private fun defaultInput(index: Int): FilterInputSpec =
    if (index == 0) {
        FilterInputSpec.SourceGraphic
    } else {
        FilterInputSpec.Node(index = index - 1)
    }
