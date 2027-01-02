plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.knotary.lint)
}

dependencies {
    testImplementation(kotlin("test"))
    testImplementation(libs.konsist)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.launcher)
}

kotlin {
    jvmToolchain(21)
    sourceSets.test {
        // how a build reads its module declarations, so that both sides agree, and the rule registry (GV-02)
        kotlin.srcDir(rootDir.resolve("build-logic/src/shared/kotlin"))
        // a project's own rules (GV-02)
        kotlin.srcDir(rootDir.resolve("build-logic/convention/src/shared/kotlin"))
        resources.srcDir(rootDir.resolve("build-logic/convention/src/shared/resources"))
    }
}

// GV-02: writes .claude/rules/*.md, packs/*/rules/*.md and generated/rules-card.md from the registry
tasks.register<JavaExec>("writeRules") {
    dependsOn("detektRules")
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("knotary.buildlogic.rules.WriteRulesKt")
    args(rootDir.absolutePath)
}

// GV-03: writes docs/cookbook.md from the KDoc of the samples under cookbook/
tasks.register<JavaExec>("writeCookbook") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("knotary.buildlogic.rules.WriteCookbookKt")
    args(rootDir.absolutePath)
}

tasks.test {
    useJUnitPlatform()
    dependsOn("detektRules")
}

tasks.register<Test>("verdictFindings") {
    val tests = sourceSets.test.get()
    testClassesDirs = tests.output.classesDirs
    classpath = tests.runtimeClasspath
    useJUnitPlatform { includeTags("trigger") }
    val variables = listOf("RULE", "PLACE", "FINDINGS")
    variables.forEach { name ->
        val value = providers.environmentVariable("KNOTARY_VERDICT_$name")
        systemProperty("knotary.verdict.$name", value.orElse("").get())
    }
    doFirst {
        variables.forEach { name ->
            require(!System.getenv("KNOTARY_VERDICT_$name").isNullOrBlank()) {
                "KNOTARY_VERDICT_$name must be present and non-blank"
            }
        }
    }
}

// the trigger tests, which knotary.lint takes out of test into triggers, read the same (FV-06)
tasks.withType<Test>().configureEach {
    dependsOn(":supermoduleGraphReport", ":writeModules")
    // These tests read the whole tracked tree, so they never count as up to date and never come from the cache.
    doNotTrackState("reads the tracked tree")
}

tasks.named("gate") {
    dependsOn(tasks.test)
}
