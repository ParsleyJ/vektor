package com.parsleyj.vektor.document.projection.internal.outbound

// Older browsers without Segmenter still consume the right number of positions.
// Keep their surrogate pairs together, even though compound clusters can split.
internal const val SPLIT_GRAPHEMES_JS: String =
    """text => {
        if (typeof Intl === 'undefined' || typeof Intl.Segmenter !== 'function') return Array.from(text);
        const segmenter = new Intl.Segmenter(undefined, { granularity: 'grapheme' });
        return Array.from(segmenter.segment(text), part => part.segment);
    }"""
