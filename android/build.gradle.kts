// Root project: plugin versions for every module, and the Kotlin lint floor
// (docs/quality/standard.md). `./gradlew check` runs ktlint, detekt, Android lint,
// the JVM tests and the no-INTERNET assertion.
plugins {
    base
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.lint) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

val ktlintTool: Configuration = configurations.create("ktlintTool") { isTransitive = false }
val detektTool: Configuration = configurations.create("detektTool") { isTransitive = false }

dependencies {
    ktlintTool(variantOf(libs.ktlint.cli) { classifier("all") })
    detektTool(variantOf(libs.detekt.cli) { classifier("all") })
}

val kotlinFiles =
    fileTree(layout.projectDirectory) {
        include("**/src/**/*.kt", "**/*.gradle.kts")
        exclude("**/build/**", ".gradle/**", ".kotlin/**")
    }
val ktlintPatterns = listOf("**/src/**/*.kt", "**/*.gradle.kts", "!**/build/**", "!.gradle/**", "!.kotlin/**")
val ktlintReport = layout.buildDirectory.file("reports/ktlint/ktlint.txt")

val ktlintCheck =
    tasks.register<JavaExec>("ktlintCheck") {
        group = "verification"
        description = "Checks Kotlin formatting with ktlint (no changes)."
        classpath = ktlintTool
        mainClass.set("com.pinterest.ktlint.Main")
        inputs.files(kotlinFiles).withPathSensitivity(PathSensitivity.RELATIVE)
        inputs.file(".editorconfig")
        outputs.file(ktlintReport)
        args(
            listOf(
                "--relative",
                "--log-level=warn",
                "--reporter=plain",
                "--reporter=plain,output=${ktlintReport.get().asFile}",
            ) +
                ktlintPatterns,
        )
    }

tasks.register<JavaExec>("ktlintFormat") {
    group = "formatting"
    description = "Rewrites Kotlin files to the ktlint style."
    classpath = ktlintTool
    mainClass.set("com.pinterest.ktlint.Main")
    args(listOf("--relative", "--log-level=warn", "--format") + ktlintPatterns)
}

val detektReport = layout.buildDirectory.file("reports/detekt/detekt.txt")

val detektCheck =
    tasks.register<JavaExec>("detektCheck") {
        group = "verification"
        description = "Runs detekt's default rules plus config/detekt.yml; any finding fails."
        classpath = detektTool
        mainClass.set("io.gitlab.arturbosch.detekt.cli.Main")
        inputs.files(kotlinFiles).withPathSensitivity(PathSensitivity.RELATIVE)
        inputs.file("config/detekt.yml")
        outputs.file(detektReport)
        val dir = layout.projectDirectory
        args(
            "--input",
            listOf("app/src", "core/src", "root/src").joinToString(",") { dir.dir(it).asFile.path },
            "--config",
            dir.file("config/detekt.yml").asFile.path,
            "--build-upon-default-config",
            "--excludes",
            "**/build/**",
            "--report",
            "txt:${detektReport.get().asFile}",
        )
    }

tasks.named("check") {
    dependsOn(ktlintCheck, detektCheck)
}
