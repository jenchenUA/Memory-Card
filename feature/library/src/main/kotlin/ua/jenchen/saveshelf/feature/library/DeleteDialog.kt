package ua.jenchen.saveshelf.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ua.jenchen.saveshelf.core.model.LibraryEntry
import ua.jenchen.saveshelf.core.model.SyncStatus
import ua.jenchen.saveshelf.data.sync.DeleteMode

/**
 * Design §11: where to delete a save from. Each choice says what happens to the files; a choice
 * that cannot apply (not in the cloud, Drive not connected, no local file) is disabled.
 */
@Composable
internal fun DeleteDialog(entry: LibraryEntry, connected: Boolean, onDelete: (DeleteMode) -> Unit, onDismiss: () -> Unit) {
    val inCloud = connected && entry.unit.status in setOf(SyncStatus.SYNCED, SyncStatus.LOCAL_AHEAD, SyncStatus.REMOTE_AHEAD, SyncStatus.CONFLICT)
    // From this device is always possible: with the file already gone it just removes the entry from the list.
    val deviceText = if (entry.unit.presentLocally) R.string.delete_device_text else R.string.delete_device_missing_text
    val options = listOf(
        Triple(DeleteMode.DEVICE, R.string.delete_device, deviceText) to true,
        Triple(DeleteMode.CLOUD, R.string.delete_cloud, R.string.delete_cloud_text) to inCloud,
        Triple(DeleteMode.EVERYWHERE, R.string.delete_everywhere, R.string.delete_everywhere_text) to inCloud,
    )
    var choice by remember { mutableStateOf(options.firstOrNull { it.second }?.first?.first) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_title, entry.game.title)) },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // A game on a memory card: deleting removes the whole card file, with every save on it.
                cardNote(entry)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
                options.forEach { (option, enabled) ->
                    val (mode, title, text) = option
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = enabled) { choice = mode }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        RadioButton(selected = choice == mode, onClick = { choice = mode }, enabled = enabled)
                        Column(Modifier.padding(start = 4.dp, top = 10.dp)) {
                            val alpha = if (enabled) 1f else 0.4f
                            Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
                            Text(stringResource(text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { choice?.let(onDelete) },
                enabled = choice != null,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(stringResource(R.string.delete_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.delete_cancel)) } },
    )
}
