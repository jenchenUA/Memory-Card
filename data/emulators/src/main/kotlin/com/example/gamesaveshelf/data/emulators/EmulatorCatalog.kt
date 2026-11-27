package com.example.gamesaveshelf.data.emulators

import android.content.Context
import com.example.gamesaveshelf.core.files.IoDispatcher
import com.example.gamesaveshelf.core.model.EmulatorCatalogFile
import com.example.gamesaveshelf.core.model.EmulatorProfile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/** Source of emulator profiles (design §4.3). A remote-updatable implementation comes in Phase 3. */
interface EmulatorCatalog {
    suspend fun profiles(): List<EmulatorProfile>
}

class InvalidCatalogException(message: String, cause: Throwable? = null) : Exception(message, cause)

object EmulatorCatalogParser {
    const val SUPPORTED_SCHEMA = 1

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): EmulatorCatalogFile {
        val file = try {
            json.decodeFromString(EmulatorCatalogFile.serializer(), text)
        } catch (e: SerializationException) {
            throw InvalidCatalogException("Каталог емуляторів пошкоджено: ${e.message}", e)
        } catch (e: IllegalArgumentException) {
            throw InvalidCatalogException("Каталог емуляторів пошкоджено: ${e.message}", e)
        }
        validate(file)
        return file
    }

    fun validate(file: EmulatorCatalogFile) {
        val problems = buildList {
            if (file.schemaVersion > SUPPORTED_SCHEMA) add("schemaVersion ${file.schemaVersion} новіша за підтримувану $SUPPORTED_SCHEMA")
            file.profiles.groupBy { it.id }.filterValues { it.size > 1 }.keys.forEach { add("дубль id '$it'") }
            file.profiles.flatMap { p -> p.packages.map { it to p.id } }
                .groupBy({ it.first }, { it.second }).filterValues { it.size > 1 }
                .forEach { (pkg, ids) -> add("пакет $pkg у кількох профілях: $ids") }
            file.profiles.forEach { p ->
                if (p.id.isBlank()) add("порожній id")
                if (p.packages.isEmpty()) add("'${p.id}': немає packages")
                if (p.saveCandidates.isEmpty()) add("'${p.id}': немає saveCandidates")
                p.saveCandidates.filter { it.path.startsWith("/") }.forEach { add("'${p.id}': шлях має бути відносним: ${it.path}") }
                p.gameId.pattern?.let { runCatching { Regex(it) }.onFailure { e -> add("'${p.id}': некоректний regex: ${e.message}") } }
            }
        }
        if (problems.isNotEmpty()) throw InvalidCatalogException("Каталог емуляторів невалідний: " + problems.joinToString("; "))
    }
}

@Singleton
class AssetEmulatorCatalog @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) : EmulatorCatalog {
    private val mutex = Mutex()
    private var cached: List<EmulatorProfile>? = null

    override suspend fun profiles(): List<EmulatorProfile> = mutex.withLock {
        cached ?: withContext(io) {
            val text = context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
            EmulatorCatalogParser.parse(text).profiles
        }.also { cached = it }
    }

    companion object {
        const val ASSET_NAME = "emulator_profiles.json"
    }
}
