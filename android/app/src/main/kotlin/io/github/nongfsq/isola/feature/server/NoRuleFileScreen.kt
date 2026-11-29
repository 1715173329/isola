package io.github.nongfsq.isola.feature.server

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.root.RootGateway
import io.github.nongfsq.isola.core.rules.NewRuleFile
import io.github.nongfsq.isola.data.AppContainer
import io.github.nongfsq.isola.data.RulesController
import io.github.nongfsq.isola.ui.components.IsolaIcons
import io.github.nongfsq.isola.ui.theme.IsolaShapes
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Roadmap S4: the engine is the backend and there is no rule file (`rules state=missing`).
 * Instead of S8's "Storage Isolation not found", it offers to create one: [NewRuleFile]
 * through the `RuleWriter`, with SHA `none`, so a file that appeared meanwhile is a conflict
 * and is never overwritten. The engine then loads it, and the list shows.
 */
@Composable
fun NoRuleFileScreen(container: AppContainer) {
    val scope = rememberCoroutineScope()
    val res = LocalResources.current
    var creating by remember { mutableStateOf(false) }
    NoRuleFileContent(
        creating = creating,
        onCreate = {
            val job = createRuleFile(container.rules, container.root, res)
            if (job != null) {
                creating = true
                scope.launch {
                    job.join()
                    creating = false
                }
            }
        },
    )
}

/** Writes [NewRuleFile] as the rule file; null when a write is already in flight. */
internal fun createRuleFile(
    rules: RulesController,
    root: RootGateway,
    res: Resources,
): Job? =
    rules.write(
        failText = { res.getString(R.string.msg_create_failed, it) },
        onSaved = { rules.notice(res.getString(R.string.msg_rule_file_created)) },
    ) { sha -> root.commit(sha, NewRuleFile.bytes()) }

/** The full-screen state, laid out like S8 (addendum G8) with a filled primary button. */
@Composable
fun NoRuleFileContent(
    creating: Boolean,
    onCreate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier.fillMaxSize().padding(horizontal = 32.dp),
    ) {
        Icon(
            IsolaIcons.Mark,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(96.dp),
        )
        Spacer(Modifier.height(24.dp))
        Text(
            stringResource(R.string.nofile_title),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.nofile_line),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onCreate,
            enabled = !creating,
            shape = IsolaShapes.Full,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            if (creating) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.size(8.dp))
            }
            Text(stringResource(R.string.action_create_rule_file))
        }
    }
}
