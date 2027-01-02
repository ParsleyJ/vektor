package com.parsleyj.vektor.document.model

import kotlinx.collections.immutable.ImmutableList

/**
 * The conditional-processing attributes (`requiredFeatures`,
 * `requiredExtensions`, `systemLanguage`) captured for a single SVG element
 * that participates in `<switch>` selection or standalone conditional pruning
 * (SVG 1.1 §5.8.1).
 *
 * A `null` field means the attribute was ABSENT and always passes; a
 * present-but-empty list means the attribute was supplied with no tokens and
 * the two are NOT equivalent — `systemLanguage=""` is distinct from omitting
 * the attribute (see [com.parsleyj.vektor.shared.parse.internal.domain.evaluateConditional]
 * for the evaluation contract).
 *
 * @property requiredFeatures the `requiredFeatures` tokens (SVG feature URIs),
 *   or `null` when the attribute is absent.
 * @property requiredExtensions the `requiredExtensions` tokens (extension
 *   URIs), or `null` when the attribute is absent.
 * @property systemLanguage the `systemLanguage` tokens (BCP-47 language tags),
 *   or `null` when the attribute is absent.
 */
public data class ConditionalProcessing(
    val requiredFeatures: ImmutableList<String>?,
    val requiredExtensions: ImmutableList<String>?,
    val systemLanguage: ImmutableList<String>?,
)
