package ua.jenchen.saveshelf

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ua.jenchen.saveshelf.data.saves.SaveLibrary
import javax.inject.Inject

/** Decides the start screen once: the setup wizard until at least one folder is tracked. */
@HiltViewModel
class MainViewModel @Inject constructor(library: SaveLibrary) : ViewModel() {
    private val _start = MutableStateFlow<String?>(null)
    val startDestination: StateFlow<String?> = _start.asStateFlow()

    init {
        viewModelScope.launch {
            _start.value = if (library.hasSources.first()) Routes.LIBRARY else Routes.SETUP
        }
    }
}
