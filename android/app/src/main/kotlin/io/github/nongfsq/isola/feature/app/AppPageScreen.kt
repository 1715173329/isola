package io.github.nongfsq.isola.feature.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.apps.AppList
import io.github.nongfsq.isola.data.AppContainer
import io.github.nongfsq.isola.data.Edits
import io.github.nongfsq.isola.data.RulesState
import io.github.nongfsq.isola.ui.components.AppIcon
import io.github.nongfsq.isola.ui.components.IsolaIcons
import io.github.nongfsq.isola.ui.components.IsolaLayout
import io.github.nongfsq.isola.ui.components.IsolationSwitch
import io.github.nongfsq.isola.ui.components.IsolationSwitchSize
import io.github.nongfsq.isola.ui.components.StatusPill
import io.github.nongfsq.isola.ui.theme.CodeTextStyle
import io.github.nongfsq.isola.ui.theme.IsolaMotion
import io.github.nongfsq.isola.ui.theme.IsolaTheme

/**
 * S2 as far as the NA2 slice goes: the header and the isolation card with the large switch,
 * so the toggle and the back navigation can be exercised. NA3.b owns this package and
 * builds the rest of S2 (warnings, status line, shared-UID members, the Access group).
 */
@Composable
fun AppPageScreen(
    container: AppContainer,
    pkg: String,
    onBack: () -> Unit,
) {
    val resources = LocalResources.current
    val state by container.rules.state.collectAsStateWithLifecycle()
    val apps by container.packages.apps.collectAsStateWithLifecycle()
    val app = apps.orEmpty().firstOrNull { it.pkg == pkg }
    val ruleName = app?.ruleName ?: pkg
    val label = AppList.ruleLabel(ruleName, apps.orEmpty())
    val on = state.file?.rule(ruleName)?.enabled == true
    val page = IsolaTheme.colors.page
    Scaffold(
        containerColor = page,
        topBar = { PageTopBar(state, onBack) },
    ) { padding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(IsolaLayout.GroupGap),
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = IsolaLayout.Gutter)
                    .widthIn(max = IsolaLayout.MaxContentWidth),
        ) {
            Header(pkg, app?.label ?: pkg, installed = app != null)
            IsolationCard(
                on = on,
                installed = app != null,
                label = label,
                onToggle = { next ->
                    val edit =
                        if (app == null) {
                            Edits.removeRule(ruleName, resources.getString(R.string.msg_rule_removed, ruleName))
                        } else {
                            val message = if (next) R.string.msg_isolated else R.string.msg_unisolated
                            Edits.setIsolated(ruleName, next, resources.getString(message, label))
                        }
                    container.rules.edit(edit)
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PageTopBar(
    state: RulesState,
    onBack: () -> Unit,
) {
    val page = IsolaTheme.colors.page
    TopAppBar(
        title = {},
        navigationIcon = {
            IconButton(
                onClick = onBack,
            ) { Icon(IsolaIcons.Back, contentDescription = stringResource(R.string.cd_back)) }
        },
        actions = {
            val pill = state.pill
            if (pill != null) {
                val backend =
                    stringResource(if (state.engineBackend) R.string.backend_engine else R.string.backend_server)
                StatusPill(pill, backend, onClick = null, modifier = Modifier.padding(end = 12.dp))
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = page, scrolledContainerColor = page),
    )
}

@Composable
private fun Header(
    pkg: String,
    name: String,
    installed: Boolean,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(pkg, name, installed = installed, large = true)
        Column {
            Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 2)
            Text(pkg, style = CodeTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The isolation card (addendum G2): `group` when off, `primaryContainer` when on; the large switch. */
@Composable
private fun IsolationCard(
    on: Boolean,
    installed: Boolean,
    label: String,
    onToggle: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val fill by animateColorAsState(
        if (on) colors.primaryContainer else IsolaTheme.colors.group,
        IsolaMotion.effectFor(IsolaTheme.reducedMotion),
        label = "card",
    )
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = fill,
        contentColor = if (on) colors.onPrimaryContainer else colors.onSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    stringResource(if (on) R.string.page_isolated else R.string.page_not_isolated),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).padding(top = 10.dp),
                )
                IsolationSwitch(
                    checked = on,
                    onCheckedChange = onToggle,
                    label = stringResource(R.string.isolate_cd, label),
                    size = IsolationSwitchSize.Page,
                )
            }
            if (!installed) {
                Text(
                    stringResource(R.string.page_not_installed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
        }
    }
}
