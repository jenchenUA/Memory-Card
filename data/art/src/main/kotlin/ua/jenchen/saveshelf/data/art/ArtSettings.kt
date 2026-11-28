package ua.jenchen.saveshelf.data.art

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** The user's own SteamGridDB API key, kept in the app's private storage only. */
@Singleton
class ArtSettings @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("memorycard_art", Context.MODE_PRIVATE)
    private val _hasKey = MutableStateFlow(prefs.getString(KEY, null) != null)
    val hasKey: StateFlow<Boolean> = _hasKey.asStateFlow()

    fun steamGridDbKey(): String? = prefs.getString(KEY, null)

    fun setSteamGridDbKey(key: String?) {
        prefs.edit().apply { if (key.isNullOrBlank()) remove(KEY) else putString(KEY, key.trim()) }.apply()
        _hasKey.value = !key.isNullOrBlank()
    }

    /** Version of the cover-picking rules the stored covers were found with. */
    fun artVersion(): Int = prefs.getInt(VERSION, 1)

    fun setArtVersion(version: Int) = prefs.edit().putInt(VERSION, version).apply()

    private companion object {
        const val KEY = "steamgriddb_api_key"
        const val VERSION = "art_rules_version"
    }
}
