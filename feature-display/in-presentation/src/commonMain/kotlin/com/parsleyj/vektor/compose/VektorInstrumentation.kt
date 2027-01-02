package com.parsleyj.vektor.compose

import com.parsleyj.vektor.document.InternalVektorApi

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Counts the work a [VektorDisplay] does, so tests can prove that slot changes stay off the template
 * path. The counters are plain fields, never snapshot state, because the template draw writes
 * one of them.
 */
@InternalVektorApi
public class VektorInstrumentation {
    /** Draws of the template canvas. */
    internal var templateDraws: Int = 0
        private set

    /** Projections of the document: the first one, and one for each load that changed its pictures. */
    internal var projections: Int = 0
        private set

    /** Runs of the slot splice. */
    internal var splices: Int = 0
        private set

    internal fun countTemplateDraw() {
        templateDraws++
    }

    internal fun countProjection() {
        projections++
    }

    internal fun countSplice() {
        splices++
    }
}

/** The instrumentation a [VektorDisplay] counts into; `null`, the default, counts nothing. */
@InternalVektorApi
public val LocalVektorInstrumentation: ProvidableCompositionLocal<VektorInstrumentation?> =
    staticCompositionLocalOf { null }
