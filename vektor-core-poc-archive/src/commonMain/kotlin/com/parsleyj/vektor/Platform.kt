package com.parsleyj.vektor

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform