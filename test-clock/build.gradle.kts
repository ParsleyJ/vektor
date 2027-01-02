plugins {
    alias(libs.plugins.knotary.kmp.core)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(kotlin("test"))
        }
    }
}
