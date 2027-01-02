plugins {
    `java-gradle-plugin`
    kotlin("jvm")
    id("knotary.lint")
}

dependencies {
    implementation(project(":"))
    implementation(gradleKotlinDsl())
    implementation(libs.kotlin.gradle.plugin)
    implementation(libs.android.gradle.plugin)
}

gradlePlugin {
    plugins {
        register("vektorKmpLibrary") {
            id = "convention.kmp-library"
            implementationClass = "com.parsleyj.vektor.buildlogic.VektorKmpLibraryPlugin"
        }
    }
}
