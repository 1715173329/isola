import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

val android = layout.projectDirectory.dir("../../android")
val sdk: String =
    System.getenv("ANDROID_HOME")
        ?: System.getenv("ANDROID_SDK_ROOT")
        ?: error("set ANDROID_HOME to the Android SDK")
val platformJar = file("$sdk/platforms/android-37.2/android.jar")
val d8: File =
    file("$sdk/build-tools")
        .listFiles()
        ?.filter { it.resolve("d8").exists() }
        ?.maxByOrNull { it.name }
        ?.resolve("d8")
        ?: error("no build-tools with d8 under $sdk")

sourceSets {
    main {
        kotlin.srcDirs(
            android.dir("core/src/main/kotlin/io/github/nongfsq/isola/core/writer"),
            android.dir("root/src/main/kotlin/io/github/nongfsq/isola/root/writer"),
            "src",
        )
        // InProcessRuleWriter needs the rest of :root (RuleWriter, CommitOutcome); it only
        // maps the reply with CommitOutcome.from, which :root's JVM tests cover.
        kotlin.exclude("**/InProcessRuleWriter.kt")
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    compileOnly(files(platformJar))
}

// One dex jar with the harness and the Kotlin stdlib, for app_process on the device.
val dexJar =
    tasks.register<Exec>("dexJar") {
        val jar = tasks.named<Jar>("jar")
        val runtime = configurations.named("runtimeClasspath")
        dependsOn(jar)
        val out = layout.buildDirectory.file("kwriter.jar")
        inputs.files(jar, runtime)
        outputs.file(out)
        doFirst {
            commandLine(
                listOf(d8.path, "--release", "--min-api", "30", "--lib", platformJar.path, "--output", out.get().asFile.path) +
                    jar.get().archiveFile.get().asFile.path +
                    runtime.get().files.map { it.path },
            )
        }
    }
