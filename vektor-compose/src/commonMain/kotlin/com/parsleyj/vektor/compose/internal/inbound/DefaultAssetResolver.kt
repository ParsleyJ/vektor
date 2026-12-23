package com.parsleyj.vektor.compose.internal.inbound

import androidx.compose.runtime.produceState
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DataUriAssetResolver

/**
 * The shared stable instance backing every composable `assetResolver` default.
 *
 * Composable default-parameter expressions re-run on every recomposition of the
 * function's scope, so a `DataUriAssetResolver()` default mints a NEW
 * (identity-unequal) instance per pass. Because the resolver keys the `prepared`
 * [produceState], a fresh key re-launches the producer, whose new `PreparedSvg`
 * invalidates the scope again — a self-sustaining recomposition + re-projection
 * loop on the default call path. A single hoisted instance keeps the key stable.
 */
internal val DefaultAssetResolver: AssetResolver = DataUriAssetResolver()
