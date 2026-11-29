package ua.jenchen.saveshelf.feature.library

import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Upload
import ua.jenchen.saveshelf.core.model.LibraryEntry
import android.app.Activity
import ua.jenchen.saveshelf.feature.library.autosync.AutoSyncDialog
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import ua.jenchen.saveshelf.data.sync.DeleteMode
import android.content.Context
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.MutableState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import ua.jenchen.saveshelf.feature.library.browser.SaveInfo
import ua.jenchen.saveshelf.feature.library.display.BrowserLayout
import ua.jenchen.saveshelf.feature.library.display.CompanionScreen
import ua.jenchen.saveshelf.feature.library.display.rememberCompanionDisplay
import ua.jenchen.saveshelf.feature.library.media.MediaIcon
import ua.jenchen.saveshelf.feature.library.media.media
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.sp
import ua.jenchen.saveshelf.feature.library.browser.CardPalette
import ua.jenchen.saveshelf.feature.library.browser.MemoryCardBackground
import ua.jenchen.saveshelf.feature.library.browser.MemoryCardBrowser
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
    var artDialog by remember { mutableStateOf(false) }
    var backupDialog by remember { mutableStateOf(false) }
    var autoSyncDialog by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    val undoLabel = stringResource(R.string.delete_undo)
    val context = LocalContext.current
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        viewModel.onConsentResult(result.resultCode == Activity.RESULT_OK, result.data)
    }
    LifecycleStartEffect(viewModel) {
        viewModel.onStarted()
        onStopOrDispose { }
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { e ->
            when (e) {
                is LibraryEvent.Message -> snackbar.showSnackbar(e.text.resolve(context))
                is LibraryEvent.LaunchConsent -> consent.launch(IntentSenderRequest.Builder(e.pendingIntent.intentSender).build())
                is LibraryEvent.Deleted -> {
                    val result = snackbar.showSnackbar(e.text.resolve(context), actionLabel = undoLabel, duration = SnackbarDuration.Long)
                    if (result == SnackbarResult.ActionPerformed) viewModel.undo(e.deletion)
                }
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
            openArtSettings = { artDialog = true },
            openBackups = { viewModel.loadBackupUsage(); backupDialog = true },
            openAutoSync = { autoSyncDialog = true },
            openPrivacy = { uriHandler.openUri(PRIVACY_URL) },
            delete = viewModel::delete,
            resumeSync = viewModel::resumeSync,
            unhideAll = viewModel::unhideAll,
        ),
    )
    if (autoSyncDialog) {
        val prefs by viewModel.autoSyncPrefs.collectAsStateWithLifecycle()
        MemoryCardTheme {
            AutoSyncDialog(
                prefs = prefs,
                driveConnected = state.drive is DriveConnection.Connected,
                onChange = viewModel::setAutoSync,
                onDismiss = { autoSyncDialog = false },
            )
        }
    }
    if (backupDialog) {
        val policy by viewModel.backupPolicy.collectAsStateWithLifecycle()
        val usage by viewModel.backupUsage.collectAsStateWithLifecycle()
        MemoryCardTheme {
            BackupDialog(policy, usage, onSave = { backupDialog = false; viewModel.setBackupPolicy(it) }, onDismiss = { backupDialog = false })
        }
    }
    if (artDialog) {
        val hasKey by viewModel.hasSteamGridDbKey.collectAsStateWithLifecycle()
        MemoryCardTheme {
            ArtSettingsDialog(
                hasKey = hasKey,
                onSave = { artDialog = false; viewModel.saveSteamGridDbKey(it) },
                onRemove = { artDialog = false; viewModel.removeSteamGridDbKey() },
                onDismiss = { artDialog = false },
            )
        }
    }
    state.conflict?.let { MemoryCardTheme { ConflictDialog(it, onChoice = viewModel::resolve, onDismiss = viewModel::dismissConflict) } }

    // Android freezes a backgrounded app, which stalls a running sync when the screen turns off.
    // Until sync runs as background work (stage 7), keep the screen on while it runs.
    val view = LocalView.current
    val syncing = state.sync.running != null
    DisposableEffect(syncing) {
        view.keepScreenOn = syncing
        onDispose { view.keepScreenOn = false }
    }
}

private const val PRIVACY_URL = "https://github.com/jenchenUA/Memory-Card/blob/main/PRIVACY.md"

class LibraryActions(
    val refresh: () -> Unit,
    val openSources: () -> Unit,
    val openDiagnostics: () -> Unit,
    val connectDrive: () -> Unit,
    val disconnectDrive: () -> Unit,
    val push: () -> Unit,
    val pull: () -> Unit,
    val openConflict: (String) -> Unit,
    val openArtSettings: () -> Unit,
    val openBackups: () -> Unit,
    val openAutoSync: () -> Unit,
    val openPrivacy: () -> Unit,
    val delete: (saveId: String, title: String, DeleteMode) -> Unit,
    val resumeSync: (saveId: String) -> Unit,
    val unhideAll: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(state: LibraryUiState, snackbar: SnackbarHostState, actions: LibraryActions) {
    var menu by remember { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var opened by remember { mutableStateOf<LibraryEntry?>(null) }
    val connected = state.drive is DriveConnection.Connected
    val configuration = LocalConfiguration.current
    val companionDisplay = rememberCompanionDisplay()
    var secondScreen by rememberSecondScreenSetting()
    var companionRefused by remember(companionDisplay?.displayId) { mutableStateOf(false) }
    val useCompanion = secondScreen && companionDisplay != null && !companionRefused
    val layout = BrowserLayout.of(configuration.screenWidthDp, configuration.screenHeightDp, useCompanion)
    val selectedEntry = state.shelves.asSequence().flatMap { s -> s.games.asSequence().flatMap { it.entries } }
        .let { all -> all.firstOrNull { it.key == selectedId } ?: all.firstOrNull() }
    MemoryCardTheme {
        MemoryCardBackground(Modifier.fillMaxSize()) {
            Scaffold(
                containerColor = Color.Transparent,
                topBar = {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                        title = {
                            Column {
                                Text(stringResource(R.string.library_title), letterSpacing = 1.sp)
                                if (state.loaded) {
                                    Text(
                                        stringResource(
                                            R.string.library_summary,
                                            pluralStringResource(R.plurals.games, state.gameCount, state.gameCount),
                                            pluralStringResource(R.plurals.saves, state.saveCount, state.saveCount),
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = CardPalette.TextDim,
                                    )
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
                                    DropdownMenuItem(text = { Text(stringResource(R.string.library_art_settings)) }, onClick = { menu = false; actions.openArtSettings() })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.autosync_title)) }, onClick = { menu = false; actions.openAutoSync() })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.library_backups)) }, onClick = { menu = false; actions.openBackups() })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.library_diagnostics)) }, onClick = { menu = false; actions.openDiagnostics() })
                                    if (companionDisplay != null) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.library_second_screen)) },
                                            trailingIcon = { Checkbox(checked = secondScreen, onCheckedChange = null) },
                                            onClick = { menu = false; secondScreen = !secondScreen },
                                        )
                                    }
                                    DropdownMenuItem(text = { Text(stringResource(R.string.library_privacy)) }, onClick = { menu = false; actions.openPrivacy() })
                                    if (connected) {
                                        DropdownMenuItem(text = { Text(stringResource(R.string.library_drive_disconnect)) }, onClick = { menu = false; actions.disconnectDrive() })
                                    }
                                }
                            }
                        },
                    )
                },
                bottomBar = { if (connected && layout == BrowserLayout.STACKED) SyncBar(state, actions) },
                snackbarHost = { SnackbarHost(snackbar) },
            ) { padding ->
                Column(Modifier.padding(padding).fillMaxSize()) {
                    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = CardPalette.Glow, trackColor = Color.Transparent)
                    MemoryCardBrowser(
                        shelves = state.shelves,
                        selectedId = selectedId,
                        onSelect = { selectedId = it.key },
                        onOpen = { entry ->
                            if (entry.unit.status == SyncStatus.CONFLICT) actions.openConflict(entry.unit.saveId) else opened = entry
                        },
                        modifier = Modifier.fillMaxSize(),
                        layout = layout,
                        side = { if (connected) SyncButtons(state, actions, vertical = true) },
                        headerItems = buildList {
                            if (!connected && state.loaded) add { ConnectDriveCard(enabled = !state.busy, onConnect = actions.connectDrive) }
                            if (connected) add { SyncSummary(state, actions.unhideAll) }
                            if (state.loaded && state.shelves.isEmpty() && !state.busy) add { Text(stringResource(R.string.library_empty), color = CardPalette.TextDim) }
                        },
                    )
                }
            }
        }
        opened?.let { entry ->
            SaveSheet(
                entry,
                connected = connected,
                onDelete = { mode -> opened = null; actions.delete(entry.unit.saveId, entry.game.title, mode) },
                onResumeSync = { opened = null; actions.resumeSync(entry.unit.saveId) },
                onDismiss = { opened = null },
            )
        }
        if (useCompanion) {
            CompanionScreen(companionDisplay, onUnavailable = { companionRefused = true }) {
                CompanionPanel(selectedEntry, state, actions)
            }
        }
    }
}

/** Whether the library may use a second screen (on by default); kept across launches. */
@Composable
private fun rememberSecondScreenSetting(): MutableState<Boolean> {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("memorycard_ui", Context.MODE_PRIVATE) }
    val value = remember { mutableStateOf(prefs.getBoolean("second_screen", true)) }
    LaunchedEffect(value.value) { prefs.edit { putBoolean("second_screen", value.value) } }
    return value
}

/**
 * The second screen (AYN Thor's bottom one): the selected save large, its details and the sync
 * buttons, like a handheld's lower screen. The grid on the main screen keeps the gamepad.
 */
@Composable
private fun CompanionPanel(entry: LibraryEntry?, state: LibraryUiState, actions: LibraryActions) {
    val connected = state.drive is DriveConnection.Connected
    MemoryCardTheme {
        MemoryCardBackground(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(
                    Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (entry != null) {
                        val kind = entry.game.console.media()
                        val (w, h) = if (kind.aspect >= 1f) 180.dp to (180.dp / kind.aspect) else (190.dp * kind.aspect) to 190.dp
                        MediaIcon(kind, entry.game.title, entry.game.gameKey, Modifier.size(w, h), artUrl = entry.game.artUrl)
                    }
                    SaveInfo(entry, Modifier.weight(1f), stacked = true)
                }
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = CardPalette.Glow, trackColor = Color.Transparent)
                if (connected) {
                    SyncButtons(state, actions, vertical = false)
                } else if (state.loaded) {
                    ConnectDriveCard(enabled = !state.busy, onConnect = actions.connectDrive)
                }
            }
        }
    }
}

/** Dark scheme for the browser regardless of the system theme. */
@Composable
private fun MemoryCardTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF8FB4FF),
            onPrimary = Color(0xFF0A1440),
            secondaryContainer = Color(0xFF1E2C66),
            onSecondaryContainer = CardPalette.Text,
            surface = Color(0xFF111A40),
            onSurface = CardPalette.Text,
            onSurfaceVariant = CardPalette.TextDim,
            surfaceContainerHigh = Color(0xFF16214F),
        ),
        content = content,
    )
}

/** Details of one save (long press, or a second tap on the selected one). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SaveSheet(
    entry: LibraryEntry,
    connected: Boolean,
    onDelete: (DeleteMode) -> Unit,
    onResumeSync: () -> Unit,
    onDismiss: () -> Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    // Fully open and scrollable: on short landscape screens (Odin3, AYN Thor) the buttons would sit below the fold.
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xFF111A40),
        // No stock handle: the sheet wraps it in a focusable box, and A on it closes the sheet. A plain one is drawn below.
        dragHandle = null,
    ) {
        Box(
            Modifier.align(Alignment.CenterHorizontally).padding(vertical = 16.dp).size(width = 32.dp, height = 4.dp)
                .background(CardPalette.TextDim.copy(alpha = 0.6f), RoundedCornerShape(2.dp)),
        )
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(entry.game.title, style = MaterialTheme.typography.titleLarge, color = CardPalette.Text)
            val u = entry.unit
            val inCard = entry.cardSave
            listOfNotNull(
                "${entry.game.console.displayName()} · ${u.emulatorId}" + (entry.game.region?.let { " · $it" } ?: ""),
                u.slotLabel?.let { stringResource(R.string.sheet_slot, it) },
                stringResource(R.string.sheet_file, u.relativePath),
                if (inCard != null) {
                    stringResource(R.string.sheet_size, formatBytes(inCard.sizeBytes), formatTime(inCard.modified))
                } else if (u.isFolder) {
                    stringResource(R.string.sheet_size_files, formatBytes(u.sizeBytes), u.fileCount, formatTime(u.lastModified))
                } else {
                    stringResource(R.string.sheet_size, formatBytes(u.sizeBytes), formatTime(u.lastModified))
                },
                "SHA-256: ${u.localHash.take(16)}…",
            ).forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = CardPalette.TextDim) }
            cardNote(entry)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = CardPalette.Section) }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (connected && u.status == SyncStatus.UNSYNCED) {
                    Button(onClick = onResumeSync) { Text(stringResource(R.string.save_resume_sync)) }
                }
                OutlinedButton(
                    onClick = { confirm = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.save_delete)) }
            }
        }
    }
    if (confirm) DeleteDialog(entry, connected, onDelete = { confirm = false; onDelete(it) }, onDismiss = { confirm = false })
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
private fun SyncSummary(state: LibraryUiState, onUnhide: () -> Unit) {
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
        state.sync.hiddenCount.takeIf { it > 0 }?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.library_hidden, it), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = onUnhide, enabled = !state.busy) { Text(stringResource(R.string.library_unhide)) }
            }
        }
        state.sync.conflicts.size.takeIf { it > 0 }?.let {
            Text(stringResource(R.string.library_conflicts, it), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun SyncBar(state: LibraryUiState, actions: LibraryActions) {
    Surface(tonalElevation = 3.dp, color = Color(0xCC0E1638)) {
        Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            SyncButtons(state, actions, vertical = false)
        }
    }
}

/** Push / Pull, or what is running. A row at the bottom (portrait) or a column in the side panel (landscape). */
@Composable
private fun SyncButtons(state: LibraryUiState, actions: LibraryActions, vertical: Boolean) {
    val running = state.sync.running
    val content: @Composable (Modifier) -> Unit = { m ->
        if (running != null) {
            Text(
                stringResource(
                    when (running) {
                        SyncOp.CHECK -> R.string.library_running_check
                        SyncOp.PUSH -> R.string.library_running_push
                        SyncOp.PULL -> R.string.library_running_pull
                        SyncOp.RESOLVE -> R.string.library_running_resolve
                        SyncOp.DELETE -> R.string.library_running_delete
                        SyncOp.AUTO -> R.string.library_running_auto
                    },
                ),
                m,
                style = MaterialTheme.typography.bodyMedium,
                color = CardPalette.Text,
            )
        } else {
            Button(onClick = actions.push, enabled = !state.busy, modifier = m) {
                ButtonLabel(Icons.Rounded.Upload, stringResource(R.string.library_push))
            }
            OutlinedButton(onClick = actions.pull, enabled = !state.busy, modifier = m) {
                ButtonLabel(Icons.Rounded.Download, stringResource(R.string.library_pull))
            }
        }
    }
    if (vertical) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) { content(Modifier.fillMaxWidth()) }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            content(Modifier.weight(1f))
        }
    }
}

@Composable
private fun ConflictDialog(details: ConflictDetails, onChoice: (ConflictChoice) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.conflict_title, details.title)) },
        text = {
            // Scrolls: on short landscape screens (Thor, Odin3) the version buttons were squeezed to empty strips.
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                "${head.deviceId.ifEmpty { "?" }} · ${formatBytes(head.sizeBytes)} · ${formatTime(head.createdAt)}",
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

internal fun formatTime(millis: Long): String =
    if (millis <= 0) "—" else DateTimeFormatter.ofPattern("d MMM, HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(millis))

internal fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(Locale.ROOT, bytes / 1024.0)
    else -> "%.1f MB".format(Locale.ROOT, bytes / (1024.0 * 1024))
}

/** The user's own SteamGridDB key: covers by title search. Without it only ROM-named libretro covers. */
@Composable
private fun ArtSettingsDialog(hasKey: Boolean, onSave: (String) -> Unit, onRemove: () -> Unit, onDismiss: () -> Unit) {
    var key by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.art_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(if (hasKey) R.string.art_has_key else R.string.art_no_key), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.art_how), style = MaterialTheme.typography.bodySmall, color = CardPalette.TextDim)
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text(stringResource(R.string.art_key_label)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.art_privacy), style = MaterialTheme.typography.bodySmall, color = CardPalette.TextDim)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(key) }, enabled = key.isNotBlank()) { Text(stringResource(R.string.art_save)) } },
        dismissButton = {
            Row {
                if (hasKey) TextButton(onClick = onRemove) { Text(stringResource(R.string.art_remove)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.conflict_cancel)) }
            }
        },
    )
}

/** An icon and a label, vertically centred (a text arrow like "⬆" sat on the font's baseline instead). */
@Composable
private fun ButtonLabel(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
    Spacer(Modifier.width(8.dp))
    Text(text)
}
