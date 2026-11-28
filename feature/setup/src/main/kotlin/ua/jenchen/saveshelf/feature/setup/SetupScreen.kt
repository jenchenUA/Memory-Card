package ua.jenchen.saveshelf.feature.setup

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ua.jenchen.saveshelf.core.files.Availability
import ua.jenchen.saveshelf.core.model.AccessMethod
import ua.jenchen.saveshelf.core.model.ProbeOutcome
import ua.jenchen.saveshelf.core.model.SaveCandidate
import ua.jenchen.saveshelf.core.model.SaveKind

@Composable
fun SetupRoute(onDone: () -> Unit, viewModel: SetupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var customFor by remember { mutableStateOf<String?>(null) }
    val resources = androidx.compose.ui.platform.LocalResources.current

    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { viewModel.onTreeGranted(it.toString()) }
    }
    val customPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val emulatorId = customFor
        if (uri != null && emulatorId != null) viewModel.onCustomFolderPicked(emulatorId, uri.toString())
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { viewModel.reload() }
    val legacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.reload() }

    var resumedOnce by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (resumedOnce) viewModel.reload() else resumedOnce = true
        onPauseOrDispose { }
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { e ->
            when (e) {
                SetupEvent.Done -> onDone()
                is SetupEvent.Message -> snackbar.showSnackbar(resources.getString(e.id, *e.args.toTypedArray()))
            }
        }
    }

    SetupScreen(
        state = state,
        snackbar = snackbar,
        onRefresh = viewModel::reload,
        onToggle = viewModel::toggle,
        onGrantFolder = { path -> treePicker.launch(viewModel.safGrants.initialUriFor(path)) },
        onGrantAllFiles = {
            val intent = viewModel.allFilesPermission.permissionIntent()
            if (intent != null) settings.launch(intent)
            else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) legacy.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        },
        onAddFolder = { emulatorId -> customFor = emulatorId; customPicker.launch(null) },
        onKindChosen = viewModel::confirmCustomFolder,
        onDismissKind = viewModel::dismissCustomFolder,
        onSave = viewModel::save,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(
    state: SetupUiState,
    snackbar: SnackbarHostState,
    onRefresh: () -> Unit,
    onToggle: (String, ua.jenchen.saveshelf.core.model.SaveCandidate) -> Unit,
    onGrantFolder: (String) -> Unit,
    onGrantAllFiles: () -> Unit,
    onAddFolder: (String) -> Unit,
    onKindChosen: (SaveKind) -> Unit,
    onDismissKind: () -> Unit,
    onSave: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.setup_title)) },
                actions = {
                    IconButton(onClick = onRefresh, enabled = !state.loading) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.setup_refresh))
                    }
                },
            )
        },
        bottomBar = {
            Button(
                onClick = onSave,
                enabled = !state.loading && !state.saving && state.selectedCount > 0,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            ) { Text(stringResource(R.string.setup_save, state.selectedCount)) }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.loading || state.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Text(stringResource(R.string.setup_intro), style = MaterialTheme.typography.bodyMedium) }
                if (state.allFiles is Availability.NeedsPermission) {
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.setup_all_files_needed), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = onGrantAllFiles) { Text(stringResource(R.string.setup_grant)) }
                            }
                        }
                    }
                }
                state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
                if (!state.loading && state.emulators.isEmpty()) {
                    item { Text(stringResource(R.string.setup_no_emulators)) }
                }
                items(state.emulators, key = { it.installed.profile.id }) { e ->
                    EmulatorSetupCard(e, onToggle, onGrantFolder, onAddFolder)
                }
                item { Text(stringResource(R.string.setup_states_hint), style = MaterialTheme.typography.labelSmall) }
            }
        }
    }
    state.pendingCustom?.let { pending ->
        AlertDialog(
            onDismissRequest = onDismissKind,
            title = { Text(stringResource(R.string.setup_kind_title, pending.path)) },
            text = {
                Column {
                    listOf(
                        SaveKind.BATTERY to R.string.setup_kind_battery,
                        SaveKind.MEMORY_CARD to R.string.setup_kind_memory_card,
                        SaveKind.FOLDER to R.string.setup_kind_folder,
                        SaveKind.STATE to R.string.setup_kind_state,
                    ).forEach { (kind, label) ->
                        Text(
                            stringResource(label),
                            Modifier.fillMaxWidth().clickable { onKindChosen(kind) }.padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onDismissKind) { Text(stringResource(R.string.setup_cancel)) } },
        )
    }
}

@Composable
private fun EmulatorSetupCard(
    e: SetupEmulator,
    onToggle: (String, ua.jenchen.saveshelf.core.model.SaveCandidate) -> Unit,
    onGrantFolder: (String) -> Unit,
    onAddFolder: (String) -> Unit,
) {
    val id = e.installed.profile.id
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(e.installed.profile.displayName, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
            e.rows.forEach { row ->
                HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = row.method != null) { onToggle(id, row.candidate) }.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = row.selected, onCheckedChange = { onToggle(id, row.candidate) }, enabled = row.method != null)
                    Column(Modifier.weight(1f)) {
                        Text(row.candidate.displayPath(), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                        val status = when {
                            row.method != null && row.savesFound > 0 ->
                                stringResource(R.string.setup_found, row.savesFound) + " · " + stringResource(R.string.setup_via, row.method!!.label())
                            row.method != null -> stringResource(R.string.setup_empty)
                            else -> stringResource(R.string.setup_unreachable) + reason(row)?.let { " · " + stringResource(it) }.orEmpty()
                        }
                        Text(
                            "${row.candidate.kind.name.lowercase()} · $status",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (row.method == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                        )
                        if (row.needsSafGrant) {
                            TextButton(onClick = { onGrantFolder(row.candidate.path) }) { Text(stringResource(R.string.setup_grant_folder)) }
                        }
                    }
                }
            }
            HorizontalDivider()
            OutlinedButton(onClick = { onAddFolder(id) }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Icon(Icons.Default.CreateNewFolder, contentDescription = null)
                Text(stringResource(R.string.setup_add_folder), Modifier.padding(start = 8.dp))
            }
        }
    }
}

private fun reason(row: SetupRow): Int? {
    val outcomes = row.results.values.map { it.outcome }.toSet()
    return when {
        row.results[AccessMethod.ALL_FILES]?.outcome == ProbeOutcome.NOT_FOUND ||
            (ProbeOutcome.NOT_FOUND in outcomes && outcomes.none { it == ProbeOutcome.PERMISSION_DENIED }) -> R.string.setup_reason_missing
        row.needsSafGrant -> R.string.setup_reason_needs_access
        else -> null
    }
}

private fun AccessMethod.label() = when (this) {
    AccessMethod.SAF -> "SAF"
    AccessMethod.ALL_FILES -> "All files"
    AccessMethod.SHIZUKU -> "Shizuku"
}

/** "/PSP/SAVEDATA" on internal storage, "SD 7DFF-AB72: /Games /PSP /PSP/SAVEDATA" on a card. */
internal fun SaveCandidate.displayPath(): String = (volume?.let { "SD $it: " } ?: "") + "/" + path
