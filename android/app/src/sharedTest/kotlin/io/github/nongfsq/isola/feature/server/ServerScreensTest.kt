package io.github.nongfsq.isola.feature.server

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nongfsq.isola.core.backup.BackupRow
import io.github.nongfsq.isola.core.engine.EnginePending
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.core.sirm.BackendCondition
import io.github.nongfsq.isola.core.sirm.BackendKind
import io.github.nongfsq.isola.core.sirm.BackendStatus
import io.github.nongfsq.isola.core.sirm.EngineView
import io.github.nongfsq.isola.core.sirm.ServerFactsBuilder
import io.github.nongfsq.isola.core.sirm.SirmReply
import io.github.nongfsq.isola.feature.backup.BackupsUi
import io.github.nongfsq.isola.feature.inLightAndDark
import io.github.nongfsq.isola.ui.components.PillState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private fun si(running: Boolean) =
    BackendStatus(
        BackendKind.STORAGE_ISOLATION,
        if (running) BackendCondition.RUNNING else BackendCondition.STOPPED,
        true,
        "a".repeat(64),
        if (running) 812 else null,
        "355",
        null,
    )

private fun engine(
    condition: BackendCondition,
    pending: EnginePending? = null,
) = BackendStatus(
    BackendKind.ENGINE,
    condition,
    true,
    "a".repeat(64),
    if (condition == BackendCondition.RUNNING) 4242 else null,
    "0.2.0",
    null,
    pending,
)

/** S7 (addendum G7, H) and the S4 screen, each state in light and dark at 360 dp. Fictional apps only. */
@RunWith(AndroidJUnit4::class)
class ServerScreensTest {
    @get:Rule val compose = createComposeRule()

    private val file =
        RuleFile.parse(
            (
                "{\"packages\":[{\"mount_dirs\":{\"flags\":0},\"package_name\":\"com.example.reader\"," +
                    "\"enabled\":true,\"user_id\":0}]," +
                    "\"mount_dirs_templates\":[]}"
            ).toByteArray(),
        )

    private val rows =
        BackupsUi.Rows(
            listOf(
                BackupRow("/b/configuration-20261129-120000.json", 1_795_960_800_000, "+ Reader"),
                BackupRow("/b/configuration-20261129-110000.json", 1_795_957_200_000, null),
            ),
        )

    @Test
    fun storageIsolationRunningAllLoaded() {
        val legacy =
            SirmReply.parse(
                0,
                "ZYGISK_MODULE=1\nZYGISK_VERSION=v1.4\nSERVER_PID=812\nCONFIG_LOADED=1\n" +
                    "ADDED=0:com.example.reader true\nLOADED_SOURCE=logcat\n",
            )
        val ui = ServerUi(false, null, ServerFactsBuilder.storageIsolation(si(true), legacy, file, null), false, rows)
        var restored: String? = null
        compose.inLightAndDark({ ServerSheetContent(ui, ServerActions(onRestore = { restored = it })) }) {
            compose.onNodeWithText("Server").assertExists()
            compose.onNodeWithText("Enhanced · v1.4").assertExists()
            compose.onNodeWithText("v355 · PID 812").assertExists()
            compose.onNodeWithText("1/1 loaded").assertExists()
            compose.onNodeWithText("Restart server").assertIsEnabled()
            compose.onNodeWithText("Early start · Remount block · Preemption").assertExists()
            compose.onNodeWithText("+ Reader").assertExists()
            compose.onNodeWithText("Unreadable").assertExists()
            compose.onNodeWithText("Made before every change · newest 30 kept").assertExists()
        }
        compose.onAllNodesWithText("Restore")[0].performClick()
        assertEquals("/b/configuration-20261129-120000.json", restored)
    }

    @Test
    fun storageIsolationStoppedAndNotChecked() {
        val stopped =
            ServerUi(
                false,
                PillState.Stopped,
                ServerFactsBuilder.storageIsolation(si(false), null, file, null),
                false,
                BackupsUi.Rows(emptyList()),
            )
        compose.inLightAndDark({ ServerSheetContent(stopped, ServerActions()) }) {
            compose.onNodeWithText("Stopped").assertExists()
            compose.onNodeWithText("Not loaded").assertExists()
            compose.onNodeWithText("Start server").assertIsEnabled()
            compose.onNodeWithText("No backups yet.").assertExists()
        }
    }

    @Test
    fun storageIsolationLogLinesRotatedOut() {
        val legacy = SirmReply.parse(0, "SERVER_PID=812\nCONFIG_LOADED=unknown\nLOADED_SOURCE=none\n")
        val ui =
            ServerUi(
                false,
                null,
                ServerFactsBuilder.storageIsolation(si(true), legacy, file, null),
                false,
                BackupsUi.Loading,
            )
        compose.inLightAndDark({ ServerSheetContent(ui, ServerActions()) }) {
            compose.onNodeWithText("Unknown · restart to check").assertExists()
            compose.onNodeWithText("Limited").assertExists()
            compose.onNodeWithText("Loading…").assertExists()
        }
    }

    @Test
    fun engineRunningThatTurnsOffAtReboot() {
        val ui =
            ServerUi(
                true,
                null,
                ServerFactsBuilder.engine(
                    engine(BackendCondition.RUNNING, EnginePending.DISABLE),
                    EngineView(),
                    file,
                    null,
                ),
                false,
                rows,
            )
        compose.inLightAndDark({ ServerSheetContent(ui, ServerActions()) }) {
            compose.onAllNodesWithText("Engine").assertCountEquals(2)
            compose.onNodeWithText("v0.2.0 · PID 4242").assertExists()
            compose.onNodeWithText("Engine turns off at reboot.").assertExists()
            compose.onNodeWithText("Reload rules").assertIsEnabled()
            compose.onNodeWithText("Isolated at launch · Remount repair · Locked until unlock").assertExists()
        }
    }

    @Test
    fun engineStoppedRefusedAndUnsupported() {
        val stopped =
            ServerUi(
                true,
                PillState.Stopped,
                ServerFactsBuilder.engine(engine(BackendCondition.STOPPED), EngineView(), file, null),
                false,
                rows,
            )
        compose.inLightAndDark({ ServerSheetContent(stopped, ServerActions()) }) {
            compose.onNodeWithText("v0.2.0 · not running").assertExists()
            compose.onNodeWithText("Start engine").assertIsEnabled()
        }
    }

    @Test
    fun engineUnsupportedBlocksTheButton() {
        val ui =
            ServerUi(
                true,
                PillState.Stopped,
                ServerFactsBuilder.engine(engine(BackendCondition.UNSUPPORTED), EngineView(), file, null),
                false,
                rows,
            )
        compose.inLightAndDark({ ServerSheetContent(ui, ServerActions()) }) {
            compose.onNodeWithText("v0.2.0 · unsupported").assertExists()
            compose.onNodeWithText("Start engine").assertIsNotEnabled()
        }
    }

    @Test
    fun applyingDisablesTheButtonAndRestore() {
        val ui =
            ServerUi(
                true,
                PillState.Applying,
                ServerFactsBuilder.engine(engine(BackendCondition.RUNNING), EngineView(), file, null),
                true,
                rows,
            )
        compose.inLightAndDark({ ServerSheetContent(ui, ServerActions()) }) {
            compose.onNodeWithText("Applying").assertExists()
            compose.onNodeWithText("Reload rules").assertIsNotEnabled()
            compose.onAllNodesWithText("Restore")[0].assertIsNotEnabled()
        }
    }

    @Test
    fun copyDiagnosticsShowsWhatWasCopied() {
        var copies = 0
        val text = "Isola 3.0.0 (300) · Android 17 (SDK 37)\nBackend: Isola Engine (running)"
        val ui =
            ServerUi(
                true,
                null,
                ServerFactsBuilder.engine(engine(BackendCondition.RUNNING), EngineView(), file, null),
                false,
                rows,
                copied = text,
            )
        compose.inLightAndDark({ ServerSheetContent(ui, ServerActions(onCopyDiagnostics = { copies++ })) }) {
            compose.onNodeWithText("Copied").assertExists()
            compose.onNodeWithText(text).assertExists()
        }
        compose.onNode(hasText("Copy diagnostics") and hasClickAction()).performClick()
        assertEquals(1, copies)
    }

    @Test
    fun restoreButtonsAreNamedForTheirTime() {
        compose.inLightAndDark({ ServerSheetContent(ServerUi(false, null, null, false, rows), ServerActions()) }) {
            compose.onAllNodesWithText("Restore").assertCountEquals(2)
        }
        compose.onAllNodesWithContentDescription("Restore the backup from", substring = true).assertCountEquals(2)
    }
}
