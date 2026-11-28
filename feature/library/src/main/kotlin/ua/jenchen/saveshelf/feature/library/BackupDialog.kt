package ua.jenchen.saveshelf.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ua.jenchen.saveshelf.data.sync.BackupPolicy
import ua.jenchen.saveshelf.data.sync.BackupUsage

/** Design §12: how many local backups to keep per save and for how long. */
@Composable
internal fun BackupDialog(current: BackupPolicy, usage: BackupUsage?, onSave: (BackupPolicy) -> Unit, onDismiss: () -> Unit) {
    var keep by remember { mutableStateOf(current.keepCount) }
    var days by remember { mutableStateOf(current.maxAgeDays) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backups_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.backups_text), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.backups_keep), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(3, 5, 10, 20).forEach { n -> FilterChip(selected = keep == n, onClick = { keep = n }, label = { Text("$n") }) }
                }
                Text(stringResource(R.string.backups_days), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(7, 30, 90, 365).forEach { n -> FilterChip(selected = days == n, onClick = { days = n }, label = { Text(stringResource(R.string.backups_days_value, n)) }) }
                }
                usage?.let {
                    Text(
                        stringResource(R.string.backups_usage, it.count, formatBytes(it.bytes)),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(BackupPolicy(keep, days)) }) { Text(stringResource(R.string.backups_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.delete_cancel)) } },
    )
}
