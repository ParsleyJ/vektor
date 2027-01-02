plugins {
    `java-gradle-plugin`
    embeddedKotlin("jvm")
}

// the same sources once more, so that build-logic can apply its own lint plugin to itself (FV-04)
kotlin.sourceSets.main {
    kotlin.srcDirs("../src/main/kotlin", "../src/shared/kotlin")
    resources.srcDir("../src/main/resources")
}
sourceSets.main {
    java.srcDir("../src/main/java")
}

dependencies {
    implementation(gradleKotlinDsl())
    implementation(libs.asm)
    implementation(libs.kotlin.metadata.jvm)
    implementation(embeddedKotlin("gradle-plugin"))
    compileOnly(libs.detekt.api)
    compileOnly(libs.detekt.core)
    compileOnly(libs.android.gradle.plugin)
    compileOnly(libs.compose.gradle.plugin)
    compileOnly(libs.compose.compiler.gradle.plugin)
}

gradlePlugin {
    plugins {
        register("lint") {
            id = "knotary.lint"
            implementationClass = "knotary.buildlogic.KnotaryLintPlugin"
        }
    }
}
