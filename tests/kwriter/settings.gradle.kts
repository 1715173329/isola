// The differential-test harness for the Kotlin rule-file writer (ADR-0002 Amendment 1).
// A separate build, so it needs no module in android/: it compiles :core's writer
// package, :root's OsWriterFs and the harness CLI against android.jar, then dexes them.
// Build: android/gradlew -p tests/kwriter dexJar   (run-avd.sh does it)
pluginManagement {
    repositories {
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
    versionCatalogs {
        create("libs") {
            from(files("../../android/gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "kwriter"
