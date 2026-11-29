plugins {
    id("com.android.application")
}

// Bundle a copy of the repo's sirm.sh. The app rewrites DATA_DIR to /data/local/tmp at
// extract time, so the probe never writes under /data/adb.
val sirmAssets = layout.buildDirectory.dir("generated/p1assets")
val copySirm by tasks.registering(Copy::class) {
    from(rootDir.resolve("../../../module/bin/sirm.sh"))
    into(sirmAssets)
}

android {
    namespace = "app.isola.probe.p1"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.isola.probe.p1"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "p1"
    }
    // hand: persistent su + app_process + Binder by broadcast (no dependency).
    // libsu: libsu 6.0.0 main shell + RootService.
    flavorDimensions += "root"
    productFlavors {
        create("hand") { dimension = "root" }
        create("libsu") { dimension = "root" }
    }
    buildFeatures {
        aidl = true
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            // Disposable probe: debug key, non-debuggable build for realistic ART timing.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets["main"].assets.directories.add(sirmAssets.get().asFile.path)
}

tasks.named("preBuild") { dependsOn(copySirm) }

dependencies {
    // Pinned exactly; hashes in gradle/verification-metadata.xml.
    "libsuImplementation"("com.github.topjohnwu.libsu:core:6.0.0")
    "libsuImplementation"("com.github.topjohnwu.libsu:service:6.0.0")
}
