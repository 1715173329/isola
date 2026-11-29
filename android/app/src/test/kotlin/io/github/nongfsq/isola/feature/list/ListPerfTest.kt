package io.github.nongfsq.isola.feature.list

import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nongfsq.isola.core.apps.AppList
import io.github.nongfsq.isola.core.apps.InstalledApp
import io.github.nongfsq.isola.core.apps.StorageGrant
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.core.snapshot.Snapshot
import io.github.nongfsq.isola.data.LabelCache
import io.github.nongfsq.isola.ui.theme.IsolaTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * Host numbers for S1 with 500 fictional apps (NA3.a): the model build that runs on
 * `Dispatchers.Default` per frame input, the cache decodes on the cold path, and the first
 * composition and scroll under Robolectric. They are written to
 * `app/build/reports/na3a-perf.txt`. Robolectric doesn't render real frames, so its
 * numbers only catch gross regressions; device frame times are NA5's job. The bounds are
 * loose on purpose: a slow CI host must not fail them.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h780dp-xhdpi")
class ListPerfTest {
    @get:Rule val compose = createComposeRule()

    private val count = 500

    private val apps =
        List(count) { i ->
            val shared = if (i % 50 == 0) "com.example.suite${i / 100}" else null
            InstalledApp(
                "com.example.app$i",
                "App ${(i * 7919) % count}",
                10_000 + i,
                shared,
                i % 5 == 0,
                if (i % 3 == 0) 34 else 29,
                if (i % 4 == 0) emptySet() else setOf(StorageGrant.READ, StorageGrant.WRITE),
                i.toLong(),
                (i * 3L) % count,
                enabled = i % 37 != 0,
            )
        }

    private val file =
        RuleFile.parse(
            (
                "{\"packages\":[" +
                    (0 until count step 10).joinToString(",") {
                        "{\"mount_dirs\":{\"flags\":0},\"package_name\":\"com.example.app$it\"," +
                            "\"enabled\":true,\"user_id\":0}"
                    } + "],\"mount_dirs_templates\":[]}"
            ).toByteArray(),
        )

    private val report = StringBuilder()

    /** Median and worst of [runs] timings of [block], in microseconds, after [warmup] untimed runs. */
    private fun time(
        name: String,
        runs: Int = 30,
        warmup: Int = 10,
        block: () -> Unit,
    ): Long {
        repeat(warmup) { block() }
        val micros =
            List(runs) {
                val start = System.nanoTime()
                block()
                (System.nanoTime() - start) / 1_000
            }.sorted()
        report.appendLine("$name: p50 ${micros[runs / 2]} µs, max ${micros.last()} µs ($runs runs)")
        return micros[runs / 2]
    }

    @Test
    fun hostNumbers() {
        val options = ListOptions(systemApps = true)
        var rows = AppList.rows(apps, file, showSystem = true)
        val settled = ListModels.settle(rows, setOf("com.example.app7"))
        val build =
            time("rows + model, $count apps, no search") {
                rows = AppList.rows(apps, file, showSystem = true)
                ListModels.build(rows, settled, "", options)
            }
        val search = time("model, search keystroke \"app 4\"") { ListModels.build(rows, settled, "app 4", options) }
        time("model, filters on, sort by update") {
            ListModels.build(rows, settled, "", ListOptions(noPermission = false, sort = SortOrder.UPDATED))
        }
        val snapshot = Snapshot(0, file.toBytes(), "none", null, apps).encode()
        time("snapshot decode, $count apps (${snapshot.size} bytes)") { Snapshot.decode(snapshot) }
        val labels = LabelCache.encode(apps.associate { it.pkg to LabelCache.Entry(it.lastUpdate, it.label) })
        time("label cache decode, $count labels (${labels.size} bytes)") { LabelCache.decode(labels) }

        val model = ListModels.build(rows, settled, "", options)
        val ui = ListUi(ListContent.Rows(model, settled), pill = null, options = options)
        val composeStart = System.nanoTime()
        compose.setContent {
            IsolaTheme(dark = false, dynamic = false, reducedMotion = true) {
                ListContentScreen(ui, ListActions())
            }
        }
        compose.waitForIdle()
        val firstCompose = (System.nanoTime() - composeStart) / 1_000
        report.appendLine("Robolectric first composition to idle, $count apps: $firstCompose µs")
        val list = compose.onNode(hasScrollToIndexAction())
        val scrollStart = System.nanoTime()
        val steps = 20
        // Lazy items: search, banners, labels and rows; step through the whole list.
        val items = model.fresh.size + model.isolated.size + model.apps.size + 6
        for (step in 1..steps) {
            list.performScrollToIndex(items * step / steps - 1)
            compose.waitForIdle()
        }
        val perJump = (System.nanoTime() - scrollStart) / 1_000 / steps
        report.appendLine("Robolectric scroll, $steps jumps to the end: $perJump µs per jump")

        File("build/reports").mkdirs()
        File("build/reports/na3a-perf.txt").writeText(report.toString())
        println(report)
        assertTrue("model build $build µs", build < 100_000)
        assertTrue("search $search µs", search < 100_000)
    }
}
