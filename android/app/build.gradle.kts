import com.android.build.api.artifact.SingleArtifact
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import javax.xml.parsers.DocumentBuilderFactory

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// The one version source (ADR-0003): `version` and `versionCode` in module/module.prop.
// `version=v3.0.0` gives versionName "3.0.0"; versionCode is copied as is.
val moduleProp: Map<String, String> =
    providers
        .fileContents(layout.projectDirectory.file("../../module/module.prop"))
        .asText
        .get()
        .lines()
        .mapNotNull { line -> line.split('=', limit = 2).takeIf { it.size == 2 } }
        .associate { (key, value) -> key.trim() to value.trim() }
val moduleVersionName: String =
    moduleProp["version"]
        ?.removePrefix("v")
        ?.takeIf { Regex("""\d+\.\d+\.\d+(-[0-9A-Za-z.]+)?""").matches(it) }
        ?: throw GradleException("module/module.prop: version must look like v1.2.3 or v1.2.3-rc1")
val moduleVersionCode: Int =
    moduleProp["versionCode"]?.toIntOrNull()?.takeIf { it > 0 }
        ?: throw GradleException("module/module.prop: versionCode must be a positive integer")

// Robolectric's Android SDK jar, resolved by Gradle (so gradle/verification-metadata.xml pins
// its sha256) and handed to Robolectric in offline mode: the tests never download anything.
val robolectricSdk: Configuration by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}
val robolectricSdkPath = layout.buildDirectory.dir("robolectric-sdk")
val robolectricSdkDir =
    tasks.register<Sync>("robolectricSdk") {
        from(robolectricSdk)
        into(robolectricSdkPath)
    }

android {
    namespace = "io.github.nongfsq.isola"
    // Compose 1.13 (BOM 2026.11.01) needs compile SDK 37.1 or later.
    compileSdk {
        version =
            release(37) {
                minorApiLevel = 2
            }
    }

    defaultConfig {
        // The package name is fixed for good once 3.0 ships (ADR-0003).
        applicationId = "io.github.nongfsq.isola"
        minSdk = 30
        targetSdk = 37
        versionCode = moduleVersionCode
        versionName = moduleVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    testOptions {
        // JVM tests on the JUnit Platform: the plain ones on JUnit 6, as in :core (Android
        // calls are never stubbed: a test that reaches one fails instead of passing on a
        // default value), and the shared Compose UI tests on Robolectric (JUnit 4, vintage).
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.useJUnitPlatform()
            // Robolectric reads its SDK jar from here and never downloads (robolectricSdk below).
            it.dependsOn(robolectricSdkDir)
            it.inputs
                .files(
                    robolectricSdk,
                ).withPropertyName("robolectricSdk")
                .withNormalizer(ClasspathNormalizer::class.java)
            it.systemProperty("robolectric.offline", "true")
            it.systemProperty("robolectric.dependency.dir", robolectricSdkPath.get().asFile.absolutePath)
            // TealSchemeTest checks the theme against the design's generated scheme.
            val scheme = rootProject.layout.projectDirectory.file("../design/native/teal-scheme.json")
            it.inputs
                .file(scheme)
                .withPathSensitivity(PathSensitivity.RELATIVE)
                .withPropertyName("tealScheme")
            it.systemProperty("isola.tealScheme", scheme.asFile.absolutePath)
        }
    }

    // The Compose UI tests run on the AVD and, through Robolectric, on the host in `check`.
    sourceSets {
        getByName("test").kotlin.directories.add("src/sharedTest/kotlin")
        getByName("androidTest").kotlin.directories.add("src/sharedTest/kotlin")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    lint {
        abortOnError = true
        warningsAsErrors = true
        checkDependencies = true
        // These checks look up newer versions over the network or compare against
        // the newest SDK. Versions are pinned on purpose and change in their own
        // commits, so they would only add noise.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":root"))
    implementation(platform(libs.compose.bom))
    implementation(libs.activity.compose)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.navigation.compose)
    implementation(libs.core.splashscreen)
    implementation(libs.coroutines.android)
    debugImplementation(libs.compose.ui.tooling)

    // The JUnit 5+ flavour of kotlin.test; the JVM plugin picks it on its own, AGP does not.
    testImplementation(kotlin("test-junit5"))
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)

    // The shared Compose UI tests on the host (Robolectric, JUnit 4 on the vintage engine).
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.robolectric)
    testRuntimeOnly(libs.junit.vintage.engine)
    robolectricSdk(libs.robolectric.sdk)

    // The same Compose UI tests, plus the root timing test, on a device (the AVD).
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    debugImplementation(libs.compose.ui.test.manifest)
}

// The device-only Compose tests must at least compile on every `check`.
tasks.named("check") { dependsOn("assembleDebugAndroidTest") }

/**
 * Fails when a merged manifest declares android.permission.INTERNET. Isola makes no
 * network requests (AGENTS.md), and a dependency that adds the permission must be
 * caught here, not on the phone.
 */
abstract class CheckNoInternet : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val manifest: RegularFileProperty

    @get:OutputFile
    abstract val marker: RegularFileProperty

    @TaskAction
    fun check() {
        val file = manifest.get().asFile
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val doc = factory.newDocumentBuilder().parse(file)
        val androidNs = "http://schemas.android.com/apk/res/android"
        val found =
            listOf("uses-permission", "uses-permission-sdk-23").flatMap { tag ->
                val nodes = doc.getElementsByTagName(tag)
                (0 until nodes.length).mapNotNull { i ->
                    val element = nodes.item(i) as org.w3c.dom.Element
                    element.getAttributeNS(androidNs, "name").takeIf { it == "android.permission.INTERNET" }
                }
            }
        if (found.isNotEmpty()) {
            throw GradleException("android.permission.INTERNET is declared in the merged manifest $file")
        }
        marker.get().asFile.writeText("no INTERNET permission in $file\n")
    }
}

/**
 * S9 Licences (addendum G9): what ships in the APK, from the variant's resolved runtime
 * classpath. Every external module's Maven group needs a line in `licences/notices.txt`
 * (`<group> | <licence>`, the licence a file in `licences/`), or the build and `check` fail.
 * Writes `licences/index.tsv` (group, licence, then `module version` pairs) and the licence
 * texts into the variant's assets. Platforms (BOMs) ship nothing and are left out; the
 * project's own modules are Isola's (MIT).
 */
abstract class GenerateLicences : DefaultTask() {
    /** `group:module:version` of every external module the variant ships. */
    @get:Input
    abstract val modules: ListProperty<String>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val notices: RegularFileProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val texts: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val known =
            notices
                .get()
                .asFile
                .readLines()
                .map { it.substringBefore('#').trim() }
                .filter { it.isNotEmpty() }
                .associate { line ->
                    val parts = line.split('|').map { it.trim() }
                    if (parts.size != 2 || parts.any { it.isEmpty() }) {
                        throw GradleException("licences/notices.txt: expected `<group> | <licence>`: $line")
                    }
                    parts[0] to parts[1]
                }
        val byGroup =
            modules
                .get()
                .map { it.split(':') }
                .groupBy({ it[0] }, { it[1] to it[2] })
                .toSortedMap()
        val missing = byGroup.keys.filter { it !in known }
        if (missing.isNotEmpty()) {
            throw GradleException(
                "No licence entry in licences/notices.txt for these shipped groups: ${missing.joinToString()}",
            )
        }
        val out = outputDir.get().asFile.resolve("licences")
        out.deleteRecursively()
        out.mkdirs()
        val used = sortedSetOf<String>()
        val index =
            byGroup.map { (group, list) ->
                val licence = known.getValue(group)
                if (!texts
                        .get()
                        .asFile
                        .resolve("$licence.txt")
                        .isFile
                ) {
                    throw GradleException("licences/$licence.txt is missing (named for $group)")
                }
                used += licence
                // A Kotlin Multiplatform module and its -android or -jvm artifact are one library.
                val names = list.map { it.first }.toSet()
                val shown =
                    list
                        .distinct()
                        .filterNot { (m, _) -> "$m-android" in names || "$m-jvm" in names }
                        .sortedBy { it.first }
                (listOf(group, licence) + shown.map { (m, v) -> "$m $v" }).joinToString("\t")
            }
        out.resolve("index.tsv").writeText(index.joinToString("\n", postfix = "\n"))
        used.forEach {
            texts
                .get()
                .asFile
                .resolve("$it.txt")
                .copyTo(out.resolve("$it.txt"))
        }
    }
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        val task =
            tasks.register<CheckNoInternet>("check${name}NoInternet") {
                group = "verification"
                description = "Fails if the ${variant.name} merged manifest declares INTERNET."
                manifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                marker.set(layout.buildDirectory.file("reports/no-internet/${variant.name}.txt"))
            }
        tasks.named("check") { dependsOn(task) }

        val runtime = variant.runtimeConfiguration
        val licences =
            tasks.register<GenerateLicences>("generate${name}Licences") {
                group = "verification"
                description = "Lists the licences of what the ${variant.name} APK ships; fails on a missing entry."
                modules.set(
                    runtime.incoming.resolutionResult.rootComponent
                        .map { root -> shippedModules(root) },
                )
                notices.set(layout.projectDirectory.file("licences/notices.txt"))
                texts.set(layout.projectDirectory.dir("licences"))
                outputDir.set(layout.buildDirectory.dir("generated/licences/${variant.name}"))
            }
        variant.sources.assets?.addGeneratedSourceDirectory(licences, GenerateLicences::outputDir)
        tasks.named("check") { dependsOn(licences) }
    }
}

/** Every external module in the graph under [root], as `group:module:version`, platforms left out. */
fun shippedModules(root: org.gradle.api.artifacts.result.ResolvedComponentResult): List<String> {
    val seen = mutableSetOf<org.gradle.api.artifacts.component.ComponentIdentifier>()
    val queue = ArrayDeque(listOf(root))
    val out = sortedSetOf<String>()
    while (queue.isNotEmpty()) {
        val c = queue.removeFirst()
        if (!seen.add(c.id)) continue
        val id = c.id
        val platform =
            c.variants.any { v ->
                v.attributes.keySet().any { key ->
                    key.name == "org.gradle.category" &&
                        v.attributes
                            .getAttribute(key)
                            .toString()
                            .let { it == "platform" || it == "enforced-platform" }
                }
            }
        if (id is org.gradle.api.artifacts.component.ModuleComponentIdentifier && !platform) {
            out += "${id.group}:${id.module}:${id.version}"
        }
        c.dependencies
            .filterIsInstance<org.gradle.api.artifacts.result.ResolvedDependencyResult>()
            .forEach { queue += it.selected }
    }
    return out.toList()
}
