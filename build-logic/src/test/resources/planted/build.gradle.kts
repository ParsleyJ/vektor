plugins { id("knotary.kmp.outbound") }

// the offences are warnings for the compiler too, and Detekt is to find them
kotlin {
    compilerOptions { allWarningsAsErrors.set(false) }
    // a :domain module's sources, where K-08 runs
    sourceSets.named("commonMain") { kotlin.srcDir("domain/src/commonMain/kotlin") }
}

tasks.withType<JavaCompile>().configureEach { options.release = 17 }
