package com.example.gamesaveshelf.feature.spike.ui

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.gamesaveshelf.core.files.Availability
import com.example.gamesaveshelf.core.model.AccessMethod
import com.example.gamesaveshelf.core.model.CandidateOrigin
import com.example.gamesaveshelf.core.model.EmulatorProfile
import com.example.gamesaveshelf.core.model.ProbeOutcome
import com.example.gamesaveshelf.core.model.ProbeResult
import com.example.gamesaveshelf.core.model.StorageRoot
import com.example.gamesaveshelf.core.model.VerificationStatus
import com.example.gamesaveshelf.feature.spike.AccessUi
import com.example.gamesaveshelf.feature.spike.CandidateUi
import com.example.gamesaveshelf.feature.spike.CustomScanUi
import com.example.gamesaveshelf.feature.spike.EmulatorUi
import com.example.gamesaveshelf.feature.spike.R
import com.example.gamesaveshelf.feature.spike.SpikeEvent
import com.example.gamesaveshelf.feature.spike.SpikeUiState
import com.example.gamesaveshelf.feature.spike.SpikeViewModel
import com.example.gamesaveshelf.feature.spike.report.ExportedReport
import com.example.gamesaveshelf.feature.spike.report.ReportFormatter

@Composable
fun SpikeRoute(viewModel: SpikeViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val shareTitle = stringResource(R.string.spike_share_chooser)

    // Grant for a specific candidate folder; the picker opens at that path via EXTRA_INITIAL_URI.
    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { viewModel.onTreeGranted(it.toString()) }
    }
    val customPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { viewModel.onCustomFolderPicked(it.toString()) }
    }
    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        viewModel.refresh()
    }
    val legacyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.refresh()
    }

    // Permissions can change while we're in the background (e.g. revoked in system settings).
    var resumedOnce by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (resumedOnce) viewModel.refresh() else resumedOnce = true
        onPauseOrDispose { }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is SpikeEvent.ShareReport -> context.startActivity(shareIntent(event.report, shareTitle))
                is SpikeEvent.Message -> snackbar.showSnackbar(event.text)
            }
        }
    }

    SpikeScreen(
        state = state,
        snackbar = snackbar,
        onRefresh = viewModel::refresh,
        onExport = viewModel::export,
        onGrantFolder = { path -> treePicker.launch(viewModel.safGrantsForUi.initialUriFor(path)) },
        onGrantAccess = { method ->
            when (method) {
                AccessMethod.SAF -> treePicker.launch(null)
                AccessMethod.ALL_FILES -> {
                    val intent = viewModel.allFilesPermission.permissionIntent()
                    if (intent != null) {
                        settingsLauncher.launch(intent)
                    } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                        legacyPermission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                    }
                }
                AccessMethod.SHIZUKU -> Unit
            }
        },
        onPickCustomFolder = { customPicker.launch(null) },
    )
}

private fun shareIntent(report: ExportedReport, title: String): Intent {
    val uris = arrayListOf(Uri.parse(report.markdownUri), Uri.parse(report.jsonUri))
    val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
        type = "text/plain"
        putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        putExtra(Intent.EXTRA_SUBJECT, report.fileBaseName)
        clipData = ClipData.newRawUri(report.fileBaseName, uris[0]).apply { addItem(ClipData.Item(uris[1])) }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return Intent.createChooser(send, title)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpikeScreen(
    state: SpikeUiState,
    snackbar: SnackbarHostState,
    onRefresh: () -> Unit,
    onExport: () -> Unit,
    onGrantFolder: (String) -> Unit,
    onGrantAccess: (AccessMethod) -> Unit,
    onPickCustomFolder: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.spike_title)) },
                actions = {
                    IconButton(onClick = onRefresh, enabled = !state.isScanning) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.spike_refresh))
                    }
                    IconButton(onClick = onExport) {
                        Icon(Icons.Default.Share, contentDescription = stringResource(R.string.spike_export))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.isScanning) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { DeviceCard(state, onGrantAccess) }
                state.error?.let { err ->
                    item { Text(err, color = MaterialTheme.colorScheme.error) }
                }
                item {
                    Text(
                        stringResource(R.string.spike_installed_header, state.emulators.size),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                if (state.emulators.isEmpty() && !state.isScanning) {
                    item { Text(stringResource(R.string.spike_none_installed), style = MaterialTheme.typography.bodyMedium) }
                }
                items(state.emulators, key = { it.installed.packageName }) { EmulatorCard(it, onGrantFolder) }
                item { CustomFolderCard(state.customScan, onPickCustomFolder) }
                if (state.notInstalled.isNotEmpty()) item { NotInstalledSection(state.notInstalled) }
            }
        }
    }
}

@Composable
private fun DeviceCard(state: SpikeUiState, onGrantAccess: (AccessMethod) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.spike_device), style = MaterialTheme.typography.titleMedium)
            val d = state.device
            Text(stringResource(R.string.spike_device_line, d.manufacturer, d.model, d.androidRelease, d.sdkInt))
            Text(
                stringResource(R.string.spike_build_line, state.build.versionName, state.build.flavor),
                style = MaterialTheme.typography.bodySmall,
            )
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Text(stringResource(R.string.spike_access_methods), style = MaterialTheme.typography.titleSmall)
            state.accesses.forEach { AccessRow(it, onGrantAccess) }
            Text(
                if (state.grantedSafPaths.isEmpty()) {
                    stringResource(R.string.spike_saf_none)
                } else {
                    stringResource(R.string.spike_saf_granted, state.grantedSafPaths.joinToString { "/" + it })
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun AccessRow(access: AccessUi, onGrantAccess: (AccessMethod) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(access.method.label(), Modifier.width(88.dp), fontWeight = FontWeight.Medium)
        val (text, canGrant) = when (val a = access.availability) {
            Availability.Available -> "✅ " + stringResource(R.string.spike_access_available) to false
            is Availability.NeedsPermission -> "🔒 " + a.hint to true
            is Availability.Unsupported -> "🚫 " + a.reason to false
        }
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        if (canGrant) TextButton(onClick = { onGrantAccess(access.method) }) { Text(stringResource(R.string.spike_grant)) }
    }
}

@Composable
private fun EmulatorCard(emulator: EmulatorUi, onGrantFolder: (String) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(emulator.installed.profile.displayName, style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.spike_package_line, emulator.installed.packageName, emulator.installed.versionName ?: "?"),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
            )
            emulator.configsRead.forEach {
                Text(stringResource(R.string.spike_config_read, it), style = MaterialTheme.typography.bodySmall)
            }
            emulator.installed.profile.notes?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            emulator.candidates.forEach {
                HorizontalDivider()
                CandidateRow(it, onGrantFolder)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CandidateRow(row: CandidateUi, onGrantFolder: (String) -> Unit) {
    val c = row.candidate
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("/" + c.path, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
        val tags = buildList {
            add(c.kind.name.lowercase())
            add(stringResource(if (c.root == StorageRoot.SHARED_STORAGE) R.string.spike_root_shared else R.string.spike_root_app))
            add(stringResource(if (c.verification == VerificationStatus.VERIFIED) R.string.spike_verified else R.string.spike_unverified))
            when (c.origin) {
                CandidateOrigin.CONFIG -> add(stringResource(R.string.spike_origin_config))
                CandidateOrigin.USER -> add(stringResource(R.string.spike_origin_user))
                CandidateOrigin.PROFILE -> Unit
            }
        }
        Text(tags.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        c.note?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AccessMethod.entries.forEach { method -> ResultChip(method, row.results[method]) }
        }
        val safDenied = row.results[AccessMethod.SAF]?.outcome == ProbeOutcome.PERMISSION_DENIED
        if (safDenied && c.root == StorageRoot.SHARED_STORAGE) {
            OutlinedButton(onClick = { onGrantFolder(c.path) }) { Text(stringResource(R.string.spike_grant_folder)) }
        }
    }
}

@Composable
private fun ResultChip(method: AccessMethod, result: ProbeResult?) {
    val label = when {
        result == null -> "${method.label()} …"
        else -> "${method.label()} ${result.shortLabel()}"
    }
    AssistChip(
        onClick = {},
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        leadingIcon = if (result == null) {
            { CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp) }
        } else {
            null
        },
        colors = when (result?.outcome) {
            ProbeOutcome.OK -> AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ProbeOutcome.ERROR, ProbeOutcome.PERMISSION_DENIED ->
                AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            else -> AssistChipDefaults.assistChipColors()
        },
    )
}

private fun ProbeResult.shortLabel(): String = when (outcome) {
    ProbeOutcome.OK -> "✓ $filesMatched${if (truncated) "+" else ""} · ${ReportFormatter.formatBytes(totalBytes)}"
    ProbeOutcome.EMPTY -> "✓ 0"
    ProbeOutcome.NOT_FOUND -> "— нема"
    ProbeOutcome.PERMISSION_DENIED -> "🔒"
    ProbeOutcome.UNSUPPORTED -> "🚫"
    ProbeOutcome.ERROR -> "✗ ${error.orEmpty().take(40)}"
}

private fun AccessMethod.label() = when (this) {
    AccessMethod.SAF -> "SAF"
    AccessMethod.ALL_FILES -> "All files"
    AccessMethod.SHIZUKU -> "Shizuku"
}

@Composable
private fun CustomFolderCard(scan: CustomScanUi?, onPick: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.spike_custom_header), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.spike_custom_hint), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = onPick) { Text(stringResource(R.string.spike_custom_pick)) }
            when {
                scan == null -> Unit
                scan.error != null -> Text(scan.error, color = MaterialTheme.colorScheme.error)
                scan.result == null -> Text(stringResource(R.string.spike_custom_scanning, scan.folderLabel))
                scan.result.totalMatched == 0 ->
                    Text(stringResource(R.string.spike_custom_nothing, scan.folderLabel, scan.result.scannedEntries))
                else -> {
                    Text(stringResource(R.string.spike_custom_result, scan.folderLabel, scan.result.totalMatched, scan.result.scannedEntries))
                    scan.result.byExtension.forEach { s ->
                        Text(
                            ".${s.extension} (${s.kind.name.lowercase()}): ${s.count} · ${ReportFormatter.formatBytes(s.bytes)} — ${s.samples.joinToString()}",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NotInstalledSection(profiles: List<EmulatorProfile>) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column {
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.spike_not_installed_header, profiles.size),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Icon(
                if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = stringResource(if (expanded) R.string.spike_cd_collapse else R.string.spike_cd_expand),
            )
        }
        if (expanded) {
            profiles.forEach { p ->
                Text("${p.displayName} — ${p.packages.joinToString()}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                Spacer(Modifier.size(4.dp))
            }
        }
    }
}
