package ua.jenchen.saveshelf.feature.library.autosync

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import ua.jenchen.saveshelf.data.sync.AutoSyncPrefs
import ua.jenchen.saveshelf.feature.library.R

/** ⋮ → Automatic sync: when the app opens, after an emulator closes (needs Usage access), on a schedule. */
@Composable
internal fun AutoSyncDialog(prefs: AutoSyncPrefs, driveConnected: Boolean, onChange: (AutoSyncPrefs) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.autosync_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.autosync_text), style = MaterialTheme.typography.bodyMedium)
                if (!driveConnected) {
                    Text(stringResource(R.string.autosync_needs_drive), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                AutoSyncOptions(prefs, onChange)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.autosync_done_button)) } },
    )
}

/**
 * The two switches, shared by the menu dialog and the first-run step. Turning on "after an emulator
 * closes" asks for notifications (Android 13+) and offers to grant Usage access until it is granted.
 */
@Composable
internal fun AutoSyncOptions(prefs: AutoSyncPrefs, onChange: (AutoSyncPrefs) -> Unit) {
    val context = LocalContext.current
    var usageGranted by remember { mutableStateOf(UsageAccess.granted(context)) }
    LifecycleResumeEffect(Unit) {
        usageGranted = UsageAccess.granted(context) // back from system settings
        onPauseOrDispose { }
    }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val usageSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        usageGranted = UsageAccess.granted(context)
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // First while it is missing: on short landscape screens (Odin3) anything below the switches was
        // out of sight, and without Usage access "after an emulator closes" silently does nothing.
        if (prefs.afterEmulator && !usageGranted) {
            Text(stringResource(R.string.autosync_usage_needed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            Button(onClick = {
                runCatching { usageSettings.launch(UsageAccess.settingsIntent(context)) }
                    .onFailure { usageSettings.launch(UsageAccess.fallbackIntent()) }
            }) { Text(stringResource(R.string.autosync_usage_grant)) }
        }
        SwitchRow(
            title = stringResource(R.string.autosync_on_open),
            subtitle = stringResource(R.string.autosync_on_open_text),
            checked = prefs.onAppOpen,
            onChange = { onChange(prefs.copy(onAppOpen = it)) },
        )
        SwitchRow(
            title = stringResource(R.string.autosync_after_emulator),
            subtitle = stringResource(R.string.autosync_after_emulator_text),
            checked = prefs.afterEmulator,
            onChange = { on ->
                onChange(prefs.copy(afterEmulator = on))
                if (on) askForNotifications(notifications)
            },
        )
        IntervalRow(prefs.intervalMinutes) { minutes ->
            onChange(prefs.copy(intervalMinutes = minutes))
            if (minutes > 0) askForNotifications(notifications)
        }
    }
}

/** "On a schedule": off, every 15 minutes, or every 1–24 hours, as chips (a gamepad moves across them like buttons). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IntervalRow(minutes: Int, onChange: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.autosync_periodic), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.autosync_periodic_text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AutoSyncPrefs.INTERVALS.forEach { option ->
                FilterChip(
                    selected = minutes == option,
                    onClick = { onChange(option) },
                    label = {
                        Text(
                            when {
                                option == 0 -> stringResource(R.string.autosync_periodic_off)
                                option < 60 -> stringResource(R.string.autosync_minutes, option)
                                else -> stringResource(R.string.autosync_hours, option / 60)
                            },
                        )
                    },
                )
            }
        }
    }
}

internal fun askForNotifications(launcher: androidx.activity.result.ActivityResultLauncher<String>) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
