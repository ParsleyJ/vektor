package com.parsleyj.vektor.parser.internal

import com.parsleyj.vektor.core.model.MarkerOrient
import com.parsleyj.vektor.core.model.MarkerUnits
import com.parsleyj.vektor.core.model.MaskContentUnits
import com.parsleyj.vektor.core.model.MaskType
import com.parsleyj.vektor.core.model.MaskUnits

// Mask/marker coercers (#269, split from AttributeCoercion.kt): mask
// units and type, marker units and orient.

/**
 * Parse the `maskUnits` attribute keyword (the `<mask>` REGION coordinate
 * system). Case-sensitive per the SVG enumeration. Returns `null` on
 * anything else; the caller warns and keeps the default
 * ([MaskUnits.OBJECT_BOUNDING_BOX]).
 */
internal fun parseSvgMaskUnits(raw: String): MaskUnits? =
    when (raw.trim()) {
        "userSpaceOnUse" -> MaskUnits.USER_SPACE_ON_USE
        "objectBoundingBox" -> MaskUnits.OBJECT_BOUNDING_BOX
        else -> null
    }

/**
 * Parse the `maskContentUnits` attribute keyword (the `<mask>` CHILD
 * geometry coordinate system). Case-sensitive per the SVG enumeration.
 * Returns `null` on anything else; the caller warns and keeps the default
 * ([MaskContentUnits.USER_SPACE_ON_USE]).
 */
internal fun parseSvgMaskContentUnits(raw: String): MaskContentUnits? =
    when (raw.trim()) {
        "userSpaceOnUse" -> MaskContentUnits.USER_SPACE_ON_USE
        "objectBoundingBox" -> MaskContentUnits.OBJECT_BOUNDING_BOX
        else -> null
    }

/**
 * Parse the `mask-type` property keyword. Case-sensitive per the SVG
 * enumeration. Returns `null` on anything else; the caller warns and
 * leaves the property unset (resolving to [MaskType.LUMINANCE]).
 */
internal fun parseSvgMaskType(raw: String): MaskType? =
    when (raw.trim()) {
        "luminance" -> MaskType.LUMINANCE
        "alpha" -> MaskType.ALPHA
        else -> null
    }

/**
 * Parse the `markerUnits` attribute keyword (issue #185). Case-sensitive per the
 * SVG enumeration. Returns `null` on anything else; the caller warns and keeps
 * the default ([MarkerUnits.STROKE_WIDTH]). Mirrors [parseSvgMaskUnits].
 */
internal fun parseSvgMarkerUnits(raw: String): MarkerUnits? =
    when (raw.trim()) {
        "strokeWidth" -> MarkerUnits.STROKE_WIDTH
        "userSpaceOnUse" -> MarkerUnits.USER_SPACE_ON_USE
        else -> null
    }

/**
 * Parse the `orient` attribute of a `<marker>` (issue #185) into a [MarkerOrient].
 * Returns `null` only when the value cannot be interpreted at all; per SVG §11.6.2
 * the absent/unparseable lacuna is [MarkerOrient.Angle] of `0f`, applied by the
 * caller, NOT here.
 *
 * Dispatch: `"auto"` → [MarkerOrient.Auto]; `"auto-start-reverse"` →
 * [MarkerOrient.AutoStartReverse]; an `<angle>` (via [parseSvgAngle]) →
 * [MarkerOrient.Angle]; else `null`.
 */
internal fun parseSvgOrient(raw: String): MarkerOrient? {
    val trimmed = raw.trim()
    return when (trimmed) {
        "auto" -> {
            MarkerOrient.Auto
        }

        "auto-start-reverse" -> {
            MarkerOrient.AutoStartReverse
        }

        else -> {
            val deg = parseSvgAngle(trimmed) ?: return null
            MarkerOrient.Angle(deg)
        }
    }
}
