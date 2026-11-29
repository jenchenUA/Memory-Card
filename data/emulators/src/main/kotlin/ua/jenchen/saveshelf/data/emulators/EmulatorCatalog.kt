package ua.jenchen.saveshelf.data.emulators

import android.content.Context
import ua.jenchen.saveshelf.core.files.IoDispatcher
import ua.jenchen.saveshelf.core.model.EmulatorCatalogFile
import ua.jenchen.saveshelf.core.model.EmulatorProfile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import javax.inject.Inject
import ua.jenchen.saveshelf.core.model.AppBuildInfo
import javax.inject.Singleton

/** Source of emulator profiles (design §4.3). A remote-updatable implementation comes in Phase 3. */
interface EmulatorCatalog {
    suspend fun profiles(): List<EmulatorProfile>

    /** Emulators this build leaves out: not detected, not offered, their folders not scanned. */
    val hidden: Set<String> get() = emptySet()
}

class InvalidCatalogException(message: String, cause: Throwable? = null) : Exception(message, cause)

object EmulatorCatalogParser {
    const val SUPPORTED_SCHEMA = 1

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): EmulatorCatalogFile {
        val file = try {
            json.decodeFromString(EmulatorCatalogFile.serializer(), text)
        } catch (e: SerializationException) {
            throw InvalidCatalogException("Emulator catalog is damaged: ${e.message}", e)
        } catch (e: IllegalArgumentException) {
            throw InvalidCatalogException("Emulator catalog is damaged: ${e.message}", e)
        }
        validate(file)
        return file
    }

    fun validate(file: EmulatorCatalogFile) {
        val problems = buildList {
            if (file.schemaVersion > SUPPORTED_SCHEMA) add("schemaVersion ${file.schemaVersion} is newer than supported $SUPPORTED_SCHEMA")
            file.profiles.groupBy { it.id }.filterValues { it.size > 1 }.keys.forEach { add("duplicate id '$it'") }
            file.profiles.flatMap { p -> p.packages.map { it to p.id } }
                .groupBy({ it.first }, { it.second }).filterValues { it.size > 1 }
                .forEach { (pkg, ids) -> add("package $pkg in several profiles: $ids") }
            file.profiles.forEach { p ->
                if (p.id.isBlank()) add("empty id")
                if (p.packages.isEmpty()) add("'${p.id}': no packages")
                if (p.saveCandidates.isEmpty()) add("'${p.id}': no saveCandidates")
                p.saveCandidates.filter { it.path.startsWith("/") }.forEach { add("'${p.id}': path must be relative: ${it.path}") }
                p.gameId.pattern?.let { runCatching { Regex(it) }.onFailure { e -> add("'${p.id}': invalid regex: ${e.message}") } }
            }
        }
        if (problems.isNotEmpty()) throw InvalidCatalogException("Emulator catalog is invalid: " + problems.joinToString("; "))
    }
}

@Singleton
class AssetEmulatorCatalog @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:IoDispatcher private val io: CoroutineDispatcher,
    build: AppBuildInfo,
) : EmulatorCatalog {
    override val hidden: Set<String> = if (build.debug) emptySet() else RELEASE_HIDDEN

    private val mutex = Mutex()
    private var cached: List<EmulatorProfile>? = null

    override suspend fun profiles(): List<EmulatorProfile> = mutex.withLock {
        cached ?: withContext(io) {
            val text = context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
            EmulatorCatalogParser.parse(text).profiles.filter { it.id !in hidden }
        }.also { cached = it }
    }

    companion object {
        const val ASSET_NAME = "emulator_profiles.json"

        /**
         * Not in release builds for now. DuckStation: on Android 11+ its files are readable by itself
         * only (checked on the AYN Odin3), so nothing could be synced; debug builds keep it for testing.
         */
        val RELEASE_HIDDEN = setOf("duckstation")
    }
}
