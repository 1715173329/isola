package io.github.nongfsq.isola.core

import io.github.nongfsq.isola.core.engine.EngineReply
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

    /** One isolad golden reply (`rc=`, `--- stdout`, `--- stderr`; see the fixture README), parsed. */
    fun engineGolden(name: String): EngineReply {
        val lines = resource("engine/$name.txt").toString(Charsets.UTF_8).split("\n")
        val rc = lines.first { it.startsWith("rc=") }.removePrefix("rc=").toInt()
        val out = lines.indexOf("--- stdout")
        val err = lines.indexOf("--- stderr")
        return EngineReply.parse(
            rc,
            lines.subList(out + 1, err).joinToString("\n"),
            lines.drop(err + 1).joinToString("\n"),
        )
    }
}
