package ua.jenchen.saveshelf.feature.library.covers

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ua.jenchen.saveshelf.data.art.ArtResolver
import ua.jenchen.saveshelf.data.art.ArtSettings
import ua.jenchen.saveshelf.data.art.SteamGridDb
import ua.jenchen.saveshelf.feature.library.R
import ua.jenchen.saveshelf.feature.library.browser.CardPalette
import ua.jenchen.saveshelf.feature.library.browser.MemoryCardBackground
import javax.inject.Inject

/** Where SteamGridDB shows the user's API key (after signing in). */
const val STEAMGRIDDB_API_PAGE = "https://www.steamgriddb.com/profile/preferences/api"

data class CoversSetupState(val checking: Boolean = false, @StringRes val error: Int? = null)

@HiltViewModel
class CoversSetupViewModel @Inject constructor(
    private val settings: ArtSettings,
    private val steamGridDb: SteamGridDb,
    private val art: ArtResolver,
) : ViewModel() {
    private val _state = MutableStateFlow(CoversSetupState())
    val state: StateFlow<CoversSetupState> = _state.asStateFlow()
    private val _done = Channel<Unit>(Channel.CONFLATED)
    val done = _done.receiveAsFlow()

    /** A key from an earlier install or the menu: nothing to ask. */
    val alreadyHasKey: Boolean get() = settings.hasKey.value

    /** Checks the key with SteamGridDB before keeping it, so a typo is caught here and not later. */
    fun save(key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(checking = true, error = null) }
            try {
                if (steamGridDb.isValid(trimmed)) {
                    settings.setSteamGridDbKey(trimmed)
                    art.forgetAll() // search again with the key on the next library refresh
                    _done.send(Unit)
                } else {
                    _state.update { it.copy(error = R.string.covers_error_key) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = R.string.covers_error_network) }
            } finally {
                _state.update { it.copy(checking = false) }
            }
        }
    }
}

/**
 * Wizard step after the folders (first run only): offers to add the user's own SteamGridDB API key,
 * with the steps to get one and a QR code of the key page, so it can be done on a phone while the
 * handheld waits. Skipping is fine: covers then come from libretro-thumbnails only.
 */
@Composable
fun CoversSetupRoute(onDone: () -> Unit, viewModel: CoversSetupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        if (viewModel.alreadyHasKey) onDone() else viewModel.done.collect { onDone() }
    }
    CoversSetupScreen(state, onSave = viewModel::save, onSkip = onDone)
}

@Composable
fun CoversSetupScreen(state: CoversSetupState, onSave: (String) -> Unit, onSkip: () -> Unit) {
    var key by rememberSaveable { mutableStateOf("") }
    val uri = LocalUriHandler.current
    MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF8FB4FF), onPrimary = Color(0xFF0A1440))) {
        MemoryCardBackground(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp)) {
                val wide = maxWidth > maxHeight * 1.2f
                val form: @Composable (Modifier) -> Unit = { m ->
                    Column(m, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.covers_title), color = CardPalette.Text, fontSize = 28.sp)
                        Text(stringResource(R.string.covers_intro), color = CardPalette.TextDim)
                        listOf(R.string.covers_step1, R.string.covers_step2, R.string.covers_step3, R.string.covers_step4)
                            .forEachIndexed { i, step -> Step(i + 1, stringResource(step)) }
                        OutlinedButton(onClick = { uri.openUri(STEAMGRIDDB_API_PAGE) }) { Text(stringResource(R.string.covers_open_site)) }
                        OutlinedTextField(
                            value = key,
                            onValueChange = { key = it },
                            label = { Text(stringResource(R.string.covers_key_label)) },
                            singleLine = true,
                            isError = state.error != null,
                            supportingText = state.error?.let { { Text(stringResource(it)) } },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Button(onClick = { onSave(key) }, enabled = key.isNotBlank() && !state.checking) {
                                Text(stringResource(R.string.covers_save))
                            }
                            TextButton(onClick = onSkip, enabled = !state.checking) { Text(stringResource(R.string.covers_skip)) }
                            if (state.checking) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                        Text(stringResource(R.string.covers_note), color = CardPalette.TextDim, style = MaterialTheme.typography.bodySmall)
                    }
                }
                val qr: @Composable () -> Unit = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        QrCode(
                            STEAMGRIDDB_API_PAGE,
                            // Tapping (or A on a gamepad) opens the key page here; scanning opens it on a phone.
                            Modifier.size(200.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = stringResource(R.string.covers_open_site)) {
                                uri.openUri(STEAMGRIDDB_API_PAGE)
                            },
                        )
                        Text(
                            stringResource(R.string.covers_qr_hint),
                            color = CardPalette.TextDim,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.width(220.dp),
                        )
                    }
                }
                if (wide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                        form(Modifier.weight(1f).verticalScroll(rememberScrollState()))
                        Box(Modifier.align(Alignment.CenterVertically)) { qr() }
                    }
                } else {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        form(Modifier)
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { qr() }
                    }
                }
            }
        }
    }
}

@Composable
private fun Step(number: Int, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Box(
            Modifier.size(26.dp).background(CardPalette.Glow.copy(alpha = 0.25f), RoundedCornerShape(13.dp)),
            contentAlignment = Alignment.Center,
        ) { Text("$number", color = CardPalette.Text, fontSize = 14.sp) }
        Text(text, color = CardPalette.Text, modifier = Modifier.padding(top = 2.dp))
    }
}

/** A QR code drawn module by module on a white card (quiet zone included). */
@Composable
private fun QrCode(content: String, modifier: Modifier = Modifier) {
    val matrix: BitMatrix = remember(content) {
        QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 2))
    }
    Canvas(modifier.background(Color.White, RoundedCornerShape(12.dp))) {
        val cell = size.minDimension / matrix.width
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix[x, y]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
            }
        }
    }
}
