package ua.jenchen.saveshelf.feature.library

import ua.jenchen.saveshelf.core.model.LibraryEntry
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import ua.jenchen.saveshelf.core.model.SaveUnit
import ua.jenchen.saveshelf.core.model.SyncStatus
import ua.jenchen.saveshelf.data.cloud.DriveConnection
import ua.jenchen.saveshelf.data.sync.ConflictChoice
import ua.jenchen.saveshelf.data.sync.SyncOp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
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
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        viewModel.onConsentResult(result.resultCode == Activity.RESULT_OK, result.data)
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { e ->
            when (e) {
                is LibraryEvent.Message -> snackbar.showSnackbar(e.text)
                is LibraryEvent.LaunchConsent -> consent.launch(IntentSenderRequest.Builder(e.pendingIntent.intentSender).build())
            }
        }
    }
    LibraryScreen(
        state = state,
        snackbar = snackbar,
        actions = LibraryActions(
            refresh = viewModel::refresh,
            openSources = onOpenSources,
            openDiagnostics = onOpenDiagnostics,
            connectDrive = viewModel::connectDrive,
            disconnectDrive = viewModel::disconnectDrive,
            push = viewModel::push,
            pull = viewModel::pull,
            openConflict = viewModel::openConflict,
        ),
    )
    state.conflict?.let { ConflictDialog(it, onChoice = viewModel::resolve, onDismiss = viewModel::dismissConflict) }

    // Android freezes a backgrounded app, which stalls a running sync when the screen turns off.
    // Until sync runs as background work (stage 7), keep the screen on while it runs.
    val view = LocalView.current
    val syncing = state.sync.running != null
    DisposableEffect(syncing) {
        view.keepScreenOn = syncing
        onDispose { view.keepScreenOn = false }
    }
}

class LibraryActions(
    val refresh: () -> Unit,
    val openSources: () -> Unit,
    val openDiagnostics: () -> Unit,
    val connectDrive: () -> Unit,
    val disconnectDrive: () -> Unit,
    val push: () -> Unit,
    val pull: () -> Unit,
    val openConflict: (String) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(state: LibraryUiState, snackbar: SnackbarHostState, actions: LibraryActions) {
    var menu by remember { mutableStateOf(false) }
    val connected = state.drive is DriveConnection.Connected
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
                    IconButton(onClick = actions.refresh, enabled = !state.busy) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.library_scan))
                    }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.library_more))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.library_sources)) }, onClick = { menu = false; actions.openSources() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.library_diagnostics)) }, onClick = { menu = false; actions.openDiagnostics() })
                            if (connected) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.library_drive_disconnect)) }, onClick = { menu = false; actions.disconnectDrive() })
                            }
                        }
                    }
                },
            )
        },
        bottomBar = { if (connected) SyncBar(state, actions) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!connected && state.loaded) {
                    item { ConnectDriveCard(enabled = !state.busy, onConnect = actions.connectDrive) }
                }
                if (connected) {
                    item { SyncSummary(state) }
                }
                state.lastReport?.takeIf { !connected }?.let { r ->
                    item {
                        Text(
                            stringResource(R.string.library_last_scan, r.added, r.changed, r.missing),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (state.loaded && state.shelves.isEmpty() && !state.busy) {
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
                    items(shelf.games, key = { it.game.gameKey }) { GameCard(it, actions.openConflict) }
                }
            }
        }
    }
}

@Composable
private fun ConnectDriveCard(enabled: Boolean, onConnect: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Default.CloudSync, contentDescription = null)
            Text(stringResource(R.string.library_drive_connect_text), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onConnect, enabled = enabled) { Text(stringResource(R.string.library_drive_connect)) }
        }
    }
}

@Composable
private fun SyncSummary(state: LibraryUiState) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val account = (state.drive as? DriveConnection.Connected)?.account
        Text(
            if (account != null) stringResource(R.string.library_drive_account, account) else stringResource(R.string.library_drive_account_unknown),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        state.sync.cloudOnly.size.takeIf { it > 0 }?.let {
            Text(stringResource(R.string.library_cloud_only, it), style = MaterialTheme.typography.labelMedium)
        }
        state.sync.cloudOnlyElsewhere.takeIf { it.isNotEmpty() }?.let { items ->
            val emulators = items.mapNotNull { it.remote?.meta?.emulatorId }.distinct().joinToString(", ")
            Text(
                stringResource(R.string.library_cloud_elsewhere, items.size, emulators),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.sync.conflicts.size.takeIf { it > 0 }?.let {
            Text(stringResource(R.string.library_conflicts, it), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun SyncBar(state: LibraryUiState, actions: LibraryActions) {
    Surface(tonalElevation = 3.dp) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val running = state.sync.running
            if (running != null) {
                Text(
                    stringResource(
                        when (running) {
                            SyncOp.CHECK -> R.string.library_running_check
                            SyncOp.PUSH -> R.string.library_running_push
                            SyncOp.PULL -> R.string.library_running_pull
                            SyncOp.RESOLVE -> R.string.library_running_resolve
                        },
                    ),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                Button(onClick = actions.push, enabled = !state.busy, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.library_push)) }
                OutlinedButton(onClick = actions.pull, enabled = !state.busy, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.library_pull)) }
            }
        }
    }
}

@Composable
private fun ConflictDialog(details: ConflictDetails, onChoice: (ConflictChoice) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.conflict_title, details.title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.conflict_text), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.conflict_local, formatBytes(details.localSize), formatTime(details.localModified)), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(4.dp))
                Button(onClick = { onChoice(ConflictChoice.KeepLocal) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.conflict_keep_local))
                }
                details.heads.forEach { head ->
                    // Device labels can be long ("Google sdk_gphone64_arm64 · 9c4b2166"): two lines, room to grow.
                    OutlinedButton(
                        onClick = { onChoice(ConflictChoice.KeepCloud(head.versionId)) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stringResource(R.string.conflict_keep_cloud_title), style = MaterialTheme.typography.labelLarge)
                            Text(
                                "${head.deviceId.ifEmpty { "?" }} · ${formatTime(head.createdAt)}",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.conflict_cancel)) } },
    )
}

@Composable
private fun GameCard(group: GameGroup, onConflict: (String) -> Unit) {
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
                    val conflict = e.unit.status == SyncStatus.CONFLICT
                    AssistChip(
                        onClick = { if (conflict) onConflict(e.unit.saveId) },
                        label = { Text(stringResource(e.unit.statusLabel()), style = MaterialTheme.typography.labelSmall) },
                        colors = if (conflict) AssistChipDefaults.assistChipColors(labelColor = MaterialTheme.colorScheme.error) else AssistChipDefaults.assistChipColors(),
                    )
                }
            }
        }
    }
}

private fun SaveUnit.statusLabel(): Int = when {
    !presentLocally -> R.string.library_missing
    else -> when (status) {
        SyncStatus.SYNCED -> R.string.library_status_synced
        SyncStatus.LOCAL_AHEAD -> R.string.library_status_local_ahead
        SyncStatus.REMOTE_AHEAD -> R.string.library_status_remote_ahead
        SyncStatus.CONFLICT -> R.string.library_status_conflict
        SyncStatus.CLOUD_ONLY -> R.string.library_status_cloud_only
        SyncStatus.LOCAL_ONLY -> R.string.library_local_only
    }
}

internal fun formatTime(millis: Long): String =
    if (millis <= 0) "—" else DateTimeFormatter.ofPattern("d MMM, HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(millis))

internal fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(Locale.ROOT, bytes / 1024.0)
    else -> "%.1f MB".format(Locale.ROOT, bytes / (1024.0 * 1024))
}

/** Several files of one game without a slot (e.g. patched ROM variants) are told apart by file name. */
private fun LibraryEntry.slotText(several: Boolean): String? =
    unit.slotLabel ?: if (several) unit.relativePath.substringAfterLast('/').substringBeforeLast('.') else null
