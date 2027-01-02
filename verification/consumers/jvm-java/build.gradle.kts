plugins {
    java
    application
}

val vektorVersion: String = "0.0.0-SNAPSHOT"

java {
    toolchain { languageVersion = JavaLanguageVersion.of(21) }
}

dependencies {
    implementation("com.parsleyj:vektor-parse:$vektorVersion")
    implementation("com.parsleyj:vektor-build:$vektorVersion")
    implementation("com.parsleyj:vektor-write:$vektorVersion")
    implementation("com.parsleyj:vektor-shared-project-internal:$vektorVersion")
    implementation(libs.kotlinx.coroutines.core)
}

application {
    mainClass = "com.parsleyj.vektor.consumer.JavaProbe"
}
