package com.parsleyj.vektor

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import com.parsleyj.vektor.samples.App

@OptIn(ExperimentalComposeUiApi::class)
public fun main() {
    ComposeViewport {
        App()
    }
}
