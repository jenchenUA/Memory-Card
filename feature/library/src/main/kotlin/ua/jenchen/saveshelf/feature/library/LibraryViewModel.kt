package ua.jenchen.saveshelf.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ua.jenchen.saveshelf.data.saves.SaveLibrary
import ua.jenchen.saveshelf.data.saves.ScanReport
import javax.inject.Inject

data class LibraryUiState(
    val loaded: Boolean = false,
    val shelves: List<ConsoleShelf> = emptyList(),
    val isScanning: Boolean = false,
    val lastReport: ScanReport? = null,
) {
    val gameCount: Int get() = shelves.sumOf { it.games.size }
    val saveCount: Int get() = shelves.sumOf { s -> s.games.sumOf { it.entries.size } }
}

@HiltViewModel
class LibraryViewModel @Inject constructor(private val library: SaveLibrary) : ViewModel() {

    val state: StateFlow<LibraryUiState> =
        combine(library.library, library.isScanning, library.lastReport) { entries, scanning, report ->
            LibraryUiState(loaded = true, shelves = LibraryGrouping.group(entries), isScanning = scanning, lastReport = report)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    init { scan() }

    fun scan() {
        viewModelScope.launch {
            val report = runCatching { library.scan() }.getOrElse {
                _messages.send("Сканування не вдалося: ${it.message}")
                return@launch
            }
            report.errors.forEach { _messages.send("${it.emulatorId} /${it.path}: ${it.error}") }
        }
    }
}
