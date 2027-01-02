package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgStop

/** The gradients and patterns of [doc] with what they take over from others through `href`. */
internal class PaintChains(
    doc: SvgDocument,
) {
    /** The stops a gradient is painted with. */
    public val stops: HrefChains<SvgStop> =
        HrefChains(nextOf = {
            doc.gradientById(svgId = it)?.href
        }, contentOf = { doc.gradientById(svgId = it)?.stops.orEmpty() })

    /** The tile a pattern is painted with. */
    public val tiles: HrefChains<SvgNode> =
        HrefChains(
            nextOf = { doc.patternById(svgId = it)?.href },
            contentOf = { doc.patternById(svgId = it)?.tile.orEmpty() },
        )
}

/** The [content] at the end of an `href` chain, and how many [links] are followed for one use: to the end or once around a cycle. */
internal class HrefChain<T>(
    public val content: List<T>,
    public val links: Int,
) {
    /**
     * The links that count as parts, because each use follows them again, the
     * first one too. One is free: editors write the stops once and refer to them
     * from every gradient.
     */
    public val countedLinks: Long
        get() = maxOf(a = links - 1, b = 0).toLong()
}

/**
 * Finds the end of the chain that [nextOf] gives, starting at any id: the first
 * [contentOf] that is not empty. Every link is followed once for the whole
 * document, because thousands of ids can share one long tail.
 */
internal class HrefChains<T>(
    private val nextOf: (String) -> String?,
    private val contentOf: (String) -> List<T>,
) {
    private val known = mutableMapOf<String, HrefChain<T>>()

    public fun from(id: String): HrefChain<T> {
        val walked = linkedSetOf<String>()
        var end: String? = id
        while (end != null && end !in known && walked.add(end)) {
            end = nextOf(end)
        }
        // the second round is for a cycle, whose first id takes over from its last
        repeat(times = ROUNDS) {
            var next = end?.let { known[it] }
            for (step in walked.reversed()) {
                val chain =
                    HrefChain(
                        content = contentOf(step).ifEmpty { next?.content.orEmpty() },
                        links =
                            next?.let { it.links + 1 } ?: 0,
                    )
                known[step] = chain
                next = chain
            }
        }
        return known.getValue(key = id)
    }

    private companion object {
        private const val ROUNDS: Int = 2
    }
}
