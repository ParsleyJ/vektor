package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.LightSource
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgColor
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFloat
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.XmlEvent

internal const val DIFFUSE_LIGHTING_ELEMENT: String = "feDiffuseLighting"
internal const val SPECULAR_LIGHTING_ELEMENT: String = "feSpecularLighting"
private const val LIGHTING_COLOR_PROPERTY = "lighting-color"

// Lighting filter-primitive handlers (split from ElementHandlers.kt):
// the `<feDiffuseLighting>` / `<feSpecularLighting>` pair and the light-source
// children (`feDistantLight` / `fePointLight` / `feSpotLight`) they consume.

/**
 * Parse an `<feDiffuseLighting>` or `<feSpecularLighting>` primitive:
 * the surface/reflection constants, `lighting-color`
 * (absent/`currentColor` → opaque white per SVG §15.22 initial), and
 * exactly one light-source child (`feDistantLight`/`fePointLight`/
 * `feSpotLight`; the FIRST recognised child wins, later ones are
 * skipped). Consumes children to the matching END tag.
 */
internal fun parseFeLighting(
    ctx: ParseContext,
    diffuse: Boolean,
): FilterPrimitive {
    val io = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    val surfaceScale = ctx.readAttr("surfaceScale", ::parseSvgFloat) ?: 1f
    val diffuseConstant = ctx.readAttr("diffuseConstant", ::parseSvgFloat) ?: 1f
    val specularConstant = ctx.readAttr("specularConstant", ::parseSvgFloat) ?: 1f
    val specularExponent = ctx.readAttr("specularExponent", ::parseSvgFloat) ?: 1f
    val lightingColor =
        when (val c = ctx.readProperty(LIGHTING_COLOR_PROPERTY, ctx.readDeclarations(), ::parseSvgColor)) {
            is Color.Resolved -> c

            // currentColor resolves to the `color` property, whose initial is
            // black; the cascaded value is not visible at filter scope (known
            // limitation, mirrors flood-color).
            Color.CurrentColor -> Color.Resolved(0f, 0f, 0f, 1f)

            // Absent -> the lighting-color initial, white (SVG 15.22).
            null -> Color.Resolved(1f, 1f, 1f, 1f)
        }
    val selfClose = ctx.pull.selfClose
    val light =
        if (selfClose) {
            null
        } else {
            parseLightSourceChildren(
                ctx,
                if (diffuse) {
                    DIFFUSE_LIGHTING_ELEMENT
                } else {
                    SPECULAR_LIGHTING_ELEMENT
                },
            )
        }
    return if (diffuse) {
        FilterPrimitive.DiffuseLighting(
            surfaceScale = surfaceScale,
            diffuseConstant = diffuseConstant,
            lightingColor = lightingColor,
            light = light,
            subregion = subregion,
            input = io.input,
            result = io.result,
        )
    } else {
        FilterPrimitive.SpecularLighting(
            surfaceScale = surfaceScale,
            specularConstant = specularConstant,
            specularExponent = specularExponent,
            lightingColor = lightingColor,
            light = light,
            subregion = subregion,
            input = io.input,
            result = io.result,
        )
    }
}

/**
 * Consume a lighting primitive's children to its matching END, returning
 * the FIRST recognised light source (SVG §15.8.2 — a lighting primitive
 * holds exactly one; extras are skipped silently like unknown children).
 */
private fun parseLightSourceChildren(
    ctx: ParseContext,
    parentName: String,
): LightSource? {
    var light: LightSource? = null
    while (ctx.pull.next() != XmlEvent.EOF) {
        when (ctx.pull.event) {
            XmlEvent.START -> {
                val childName = ctx.pull.name
                val parsed = parseLightSource(ctx, childName)
                if (parsed != null && light == null) {
                    light = parsed
                }
                if (!ctx.pull.selfClose) {
                    ctx.skipToMatchingEnd(childName)
                }
            }

            XmlEvent.END -> {
                return light
            }

            XmlEvent.TEXT -> {
                Unit
            }

            XmlEvent.EOF -> {
                break
            }
        }
    }
    ctx.recordIssue(
        Severity.Warning,
        "reached end of input without closing <$parentName>",
        source = ctx.currentLoc(),
    )
    return light
}

private fun parseLightSource(
    ctx: ParseContext,
    childName: String,
): LightSource? =
    when (childName) {
        "feDistantLight" -> {
            LightSource.Distant(
                azimuth = ctx.readAttr("azimuth", ::parseSvgFloat) ?: 0f,
                elevation = ctx.readAttr("elevation", ::parseSvgFloat) ?: 0f,
            )
        }

        "fePointLight" -> {
            LightSource.Point(
                x = ctx.readAttr("x", ::parseSvgFloat) ?: 0f,
                y = ctx.readAttr("y", ::parseSvgFloat) ?: 0f,
                z = ctx.readAttr("z", ::parseSvgFloat) ?: 0f,
            )
        }

        "feSpotLight" -> {
            parseSpotLight(ctx)
        }

        else -> {
            null
        }
    }

private fun parseSpotLight(ctx: ParseContext): LightSource.Spot =
    LightSource.Spot(
        x = ctx.readAttr("x", ::parseSvgFloat) ?: 0f,
        y = ctx.readAttr("y", ::parseSvgFloat) ?: 0f,
        z = ctx.readAttr("z", ::parseSvgFloat) ?: 0f,
        pointsAtX = ctx.readAttr("pointsAtX", ::parseSvgFloat) ?: 0f,
        pointsAtY = ctx.readAttr("pointsAtY", ::parseSvgFloat) ?: 0f,
        pointsAtZ = ctx.readAttr("pointsAtZ", ::parseSvgFloat) ?: 0f,
        specularExponent = ctx.readAttr("specularExponent", ::parseSvgFloat) ?: 1f,
        limitingConeAngle = ctx.readAttr("limitingConeAngle", ::parseSvgFloat),
    )
