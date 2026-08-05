package com.parsleyj.vektor.samples

import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

/**
 * iOS Compose host entry point: wraps the shared [App] composable in a
 * `UIViewController` for the SwiftUI/UIKit side to present.
 *
 * PascalCase by Compose-iOS convention (not a `@Composable`), so ktlint's
 * function-naming rule is suppressed here.
 */
@Suppress("ktlint:standard:function-naming")
public fun MainViewController(): UIViewController = ComposeUIViewController { App() }
