package com.parsleyj.vektor.compose

import androidx.compose.runtime.LaunchedEffect
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.DataUriAssetResolver

/**
 * The shared stable instance backing every composable `assetResolver` default.
 *
 * Composable default-parameter expressions re-run on every recomposition of the
 * function's scope, so a `DataUriAssetResolver()` default mints a NEW
 * (identity-unequal) instance per pass. Because the resolver keys the [LaunchedEffect]
 * that loads the pictures, a fresh key re-launches the load, whose result
 * invalidates the scope again — a self-sustaining recomposition + load
 * loop on the default call path. A single hoisted instance keeps the key stable.
 */
@InternalVektorApi
public val DefaultAssetResolver: AssetResolver = DataUriAssetResolver()
