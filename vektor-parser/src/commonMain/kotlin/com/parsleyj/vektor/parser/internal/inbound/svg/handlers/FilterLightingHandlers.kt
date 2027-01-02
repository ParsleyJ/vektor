package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.LightSource
import com.parsleyj.vektor.document.paint.Color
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
 * (absent or `inherit` → opaque white, the SVG §15.8.5 initial; `currentColor`
 * as in [parseFeDropShadow], with [filterColor]), and exactly one light-source child (`feDistantLight`/`fePointLight`/
 * `feSpotLight`; the FIRST recognised child wins, later ones are
 * skipped). Consumes children to the matching END tag.
 */
internal fun parseFeLighting(
    ctx: ParseContext,
    filterColor: Color?,
    diffuse: Boolean,
): FilterPrimitive {
    val declarations = ctx.readDeclarations()
    val io = filterIoAttrs(ctx = ctx, declarations = declarations)
    val subregion = filterSubregionAttrs(ctx = ctx)
    val surfaceScale = ctx.readAttr(name = "surfaceScale", parse = ::parseSvgFloat) ?: 1f
    val diffuseConstant = ctx.readAttr(name = "diffuseConstant", parse = ::parseSvgFloat) ?: 1f
    val specularConstant = ctx.readAttr(name = "specularConstant", parse = ::parseSvgFloat) ?: 1f
    val specularExponent = ctx.readAttr(name = "specularExponent", parse = ::parseSvgFloat) ?: 1f
    val lightingColor =
        readColorOrOwn(ctx = ctx, name = LIGHTING_COLOR_PROPERTY, declarations = declarations, outerColor = filterColor)
            ?: Color.Resolved(r = 1f, g = 1f, b = 1f, a = 1f)
    val selfClose = ctx.pull.selfClose
    val light =
        if (selfClose) {
            null
        } else {
            parseLightSourceChildren(
                ctx = ctx,
                parentName =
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
            colorInterpolationLinear = io.colorInterpolationLinear,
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
            colorInterpolationLinear = io.colorInterpolationLinear,
        )
    }
}

/**
 * Consume a lighting primitive's children to its matching END, returning
 * the FIRST recognised light source (SVG §15.8 — a lighting primitive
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
                val parsed = parseLightSource(ctx = ctx, childName = childName)
                if (parsed != null && light == null) {
                    light = parsed
                }
                if (!ctx.pull.selfClose) {
                    ctx.skipToMatchingEnd(startName = childName)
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
    return light
}

private fun parseLightSource(
    ctx: ParseContext,
    childName: String,
): LightSource? =
    when (childName) {
        "feDistantLight" -> {
            LightSource.Distant(
                azimuth = ctx.readAttr(name = "azimuth", parse = ::parseSvgFloat) ?: 0f,
                elevation = ctx.readAttr(name = "elevation", parse = ::parseSvgFloat) ?: 0f,
            )
        }

        "fePointLight" -> {
            LightSource.Point(
                x = ctx.readAttr(name = "x", parse = ::parseSvgFloat) ?: 0f,
                y = ctx.readAttr(name = "y", parse = ::parseSvgFloat) ?: 0f,
                z = ctx.readAttr(name = "z", parse = ::parseSvgFloat) ?: 0f,
            )
        }

        "feSpotLight" -> {
            parseSpotLight(ctx = ctx)
        }

        else -> {
            null
        }
    }

private fun parseSpotLight(ctx: ParseContext): LightSource.Spot =
    LightSource.Spot(
        x = ctx.readAttr(name = "x", parse = ::parseSvgFloat) ?: 0f,
        y = ctx.readAttr(name = "y", parse = ::parseSvgFloat) ?: 0f,
        z = ctx.readAttr(name = "z", parse = ::parseSvgFloat) ?: 0f,
        pointsAtX = ctx.readAttr(name = "pointsAtX", parse = ::parseSvgFloat) ?: 0f,
        pointsAtY = ctx.readAttr(name = "pointsAtY", parse = ::parseSvgFloat) ?: 0f,
        pointsAtZ = ctx.readAttr(name = "pointsAtZ", parse = ::parseSvgFloat) ?: 0f,
        specularExponent = ctx.readAttr(name = "specularExponent", parse = ::parseSvgFloat) ?: 1f,
        limitingConeAngle = ctx.readAttr(name = "limitingConeAngle", parse = ::parseSvgFloat),
    )
