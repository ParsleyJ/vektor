package com.parsleyj.vektor


import com.parsleyj.vektor.samples.App
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "VeKTor",
    ) {
        App()
    }
}