package com.parsleyj.vektor

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.parsleyj.vektor.samples.App

fun main() =
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "VeKTor",
        ) {
            App()
        }
    }
