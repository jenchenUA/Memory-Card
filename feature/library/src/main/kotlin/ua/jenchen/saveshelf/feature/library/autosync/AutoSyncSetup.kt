package ua.jenchen.saveshelf.feature.library.autosync

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import ua.jenchen.saveshelf.data.sync.AutoSyncPrefs
import ua.jenchen.saveshelf.data.sync.AutoSyncSettings
import ua.jenchen.saveshelf.feature.library.R
import ua.jenchen.saveshelf.feature.library.browser.CardPalette
import ua.jenchen.saveshelf.feature.library.browser.MemoryCardBackground
import javax.inject.Inject

@HiltViewModel
class AutoSyncSetupViewModel @Inject constructor(private val settings: AutoSyncSettings) : ViewModel() {
    fun save(prefs: AutoSyncPrefs) = settings.set(prefs)
}

/**
 * Wizard step after covers (first run only): automatic sync is suggested on, and one tap turns
 * either part off. It starts working once Google Drive is connected; ⋮ → Automatic sync changes it later.
 */
@Composable
fun AutoSyncSetupRoute(onDone: () -> Unit, viewModel: AutoSyncSetupViewModel = hiltViewModel()) {
    var onOpen by rememberSaveable { mutableStateOf(true) }
    var afterEmulator by rememberSaveable { mutableStateOf(true) }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onDone() }
    MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF8FB4FF), onPrimary = Color(0xFF0A1440))) {
        // No Surface here, so set the text colour for the switch rows explicitly (they were near-black).
        MemoryCardBackground(Modifier.fillMaxSize()) { CompositionLocalProvider(LocalContentColor provides CardPalette.Text) {
            // The text scrolls; "Continue" stays at the bottom, always in sight on short landscape screens.
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp)) {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).widthIn(max = 640.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(stringResource(R.string.autosync_title), color = CardPalette.Text, fontSize = 28.sp)
                    Text(stringResource(R.string.autosync_text), color = CardPalette.TextDim)
                    AutoSyncOptions(AutoSyncPrefs(onOpen, afterEmulator)) { onOpen = it.onAppOpen; afterEmulator = it.afterEmulator }
                    Text(stringResource(R.string.autosync_setup_note), color = CardPalette.TextDim, style = MaterialTheme.typography.bodySmall)
                }
                Button(
                    onClick = {
                        viewModel.save(AutoSyncPrefs(onOpen, afterEmulator))
                        // The watcher's results arrive as notifications: ask once here, then go on either way.
                        if (afterEmulator && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                            askForNotifications(notifications)
                        } else {
                            onDone()
                        }
                    },
                    modifier = Modifier.padding(top = 12.dp),
                ) { Text(stringResource(R.string.autosync_setup_continue)) }
            }
        } }
    }
}
