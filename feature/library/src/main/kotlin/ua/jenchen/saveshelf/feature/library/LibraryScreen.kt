package ua.jenchen.saveshelf.feature.library

import ua.jenchen.saveshelf.core.model.LibraryEntry
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale

@Composable
fun LibraryRoute(
    onOpenSources: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    LibraryScreen(state, snackbar, viewModel::scan, onOpenSources, onOpenDiagnostics)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    state: LibraryUiState,
    snackbar: SnackbarHostState,
    onScan: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenDiagnostics: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.library_title))
                        if (state.loaded) {
                            Text(stringResource(R.string.library_summary, state.gameCount, state.saveCount), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onScan, enabled = !state.isScanning) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.library_scan))
                    }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.library_more))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.library_sources)) }, onClick = { menu = false; onOpenSources() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.library_diagnostics)) }, onClick = { menu = false; onOpenDiagnostics() })
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.isScanning) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                state.lastReport?.let { r ->
                    item {
                        Text(
                            stringResource(R.string.library_last_scan, r.added, r.changed, r.missing),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (state.loaded && state.shelves.isEmpty() && !state.isScanning) {
                    item { Text(stringResource(R.string.library_empty)) }
                }
                state.shelves.forEach { shelf ->
                    item(key = "h-${shelf.console}") {
                        Text(
                            "${shelf.console.displayName()} · ${shelf.games.size}",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    items(shelf.games, key = { it.game.gameKey }) { GameCard(it) }
                }
            }
        }
    }
}

@Composable
private fun GameCard(group: GameGroup) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(group.game.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(formatBytes(group.totalBytes), style = MaterialTheme.typography.labelSmall)
            }
            val meta = listOfNotNull(group.game.titleId, group.game.region, group.entries.first().unit.emulatorId).joinToString(" · ")
            Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            group.entries.forEach { e ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        listOfNotNull(e.unit.kind.name.lowercase(), e.slotText(group.entries.size > 1)).joinToString(" · "),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    AssistChip(
                        onClick = {},
                        label = {
                            Text(
                                stringResource(if (e.unit.presentLocally) R.string.library_local_only else R.string.library_missing),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                    )
                }
            }
        }
    }
}

internal fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(Locale.ROOT, bytes / 1024.0)
    else -> "%.1f MB".format(Locale.ROOT, bytes / (1024.0 * 1024))
}

/** Several files of one game without a slot (e.g. patched ROM variants) are told apart by file name. */
private fun LibraryEntry.slotText(several: Boolean): String? =
    unit.slotLabel ?: if (several) unit.relativePath.substringAfterLast('/').substringBeforeLast('.') else null
