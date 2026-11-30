package io.github.nongfsq.isola.feature.licences

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.ui.components.GroupCard
import io.github.nongfsq.isola.ui.components.GroupLabel
import io.github.nongfsq.isola.ui.components.IsolaIcons
import io.github.nongfsq.isola.ui.components.IsolaLayout
import io.github.nongfsq.isola.ui.theme.IsolaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** S9 (addendum G9), reading the APK's generated notices off the main thread. */
@Composable
fun LicencesScreen(onBack: () -> Unit) {
    val assets = LocalContext.current.assets
    val ui by produceState<LicencesUi>(LicencesUi.Loading, assets) {
        value = withContext(Dispatchers.IO) { Licences.load(assets) }
    }
    LicencesContent(ui, onBack)
}

/** S9: `TopAppBar` "Licences", one group per dependency, then each licence's text once. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicencesContent(
    ui: LicencesUi,
    onBack: () -> Unit,
) {
    val page = IsolaTheme.colors.page
    Scaffold(
        containerColor = page,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.licences_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(IsolaIcons.Back, stringResource(R.string.cd_back)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = page, scrolledContainerColor = page),
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(IsolaLayout.Tight),
                contentPadding =
                    PaddingValues(
                        start = IsolaLayout.Gutter,
                        end = IsolaLayout.Gutter,
                        bottom = IsolaLayout.GroupGap,
                    ),
                modifier = Modifier.widthIn(max = IsolaLayout.MaxContentWidth).fillMaxSize(),
            ) {
                when (ui) {
                    LicencesUi.Loading -> {
                        item { Notice(stringResource(R.string.licences_loading)) }
                    }

                    is LicencesUi.Ready -> {
                        items(ui.groups, key = { it.group }) { DependencyGroup(it) }
                        if (ui.texts.isNotEmpty()) {
                            item { GroupLabel(stringResource(R.string.licences_texts), Modifier.padding(top = 16.dp)) }
                        }
                        items(
                            ui.texts.entries.toList(),
                            key = { "text:${it.key}" },
                        ) { (id, text) -> LicenceText(id, text) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DependencyGroup(group: LicenceGroup) {
    GroupCard {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = IsolaLayout.Gutter, vertical = 12.dp),
        ) {
            Text(group.group, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            Text(
                group.modules.joinToString("\n"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(licenceName(group.licence), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun LicenceText(
    id: String,
    text: String,
) {
    GroupCard {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = IsolaLayout.Gutter, vertical = 12.dp),
        ) {
            Text(
                licenceName(id),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() },
            )
            Text(text.trimIndent(), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Notice(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = IsolaLayout.Gutter, vertical = 12.dp),
    )
}

@Composable
private fun licenceName(id: String): String = if (id == APACHE) stringResource(R.string.licence_apache) else id

private const val APACHE = "Apache-2.0"
