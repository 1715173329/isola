package io.github.nongfsq.isola.core

import java.io.File

/** Test fixtures: the repository's dev/ rule files and the classpath resources. */
object Fixtures {
    val devDir: File =
        File(requireNotNull(System.getProperty("isola.devDir")) { "isola.devDir is set by core/build.gradle.kts" })

    fun devRuleFiles(): List<File> = devDir.listFiles { f -> f.extension == "json" }.orEmpty().sortedBy { it.name }

    fun resource(path: String): ByteArray =
        requireNotNull(
            Fixtures::class.java.getResourceAsStream("/$path"),
        ) { "missing fixture $path" }.use { it.readBytes() }

    fun resourceNames(dir: String): List<String> =
        File(requireNotNull(Fixtures::class.java.getResource("/$dir")).toURI()).list().orEmpty().sorted()
}
