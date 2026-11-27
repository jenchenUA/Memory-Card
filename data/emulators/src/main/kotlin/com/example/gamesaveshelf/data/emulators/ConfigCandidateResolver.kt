package com.example.gamesaveshelf.data.emulators

import com.example.gamesaveshelf.core.files.FileAccess
import com.example.gamesaveshelf.core.files.Resolution
import com.example.gamesaveshelf.core.model.AccessRequirement
import com.example.gamesaveshelf.core.model.CandidateOrigin
import com.example.gamesaveshelf.core.model.InstalledEmulator
import com.example.gamesaveshelf.core.model.SaveCandidate
import com.example.gamesaveshelf.core.model.StorageRoot
import com.example.gamesaveshelf.core.model.VerificationStatus
import javax.inject.Inject

/** Extra candidates read from emulator config files (design §4.4 step 3). */
class ConfigCandidateResolver @Inject constructor() {

    data class ConfigRead(val configPath: String, val candidates: List<SaveCandidate>)

    /** Tries every config hint with every access method; first readable config wins per hint. */
    suspend fun resolve(emulator: InstalledEmulator, accesses: List<FileAccess>): List<ConfigRead> =
        emulator.profile.configFiles.mapNotNull { hint ->
            if (hint.format != "retroarchCfg") return@mapNotNull null
            val text = accesses.firstNotNullOfOrNull { access ->
                val found = access.resolve(hint.root, hint.path) as? Resolution.Found ?: return@firstNotNullOfOrNull null
                if (found.isDirectory) return@firstNotNullOfOrNull null
                runCatching { access.openRead(found.ref).bufferedReader().use { it.readText() } }.getOrNull()
            } ?: return@mapNotNull null
            val values = RetroArchConfigParser.parse(text)
            val candidates = hint.keys.mapNotNull { key ->
                val rel = values[key.key]?.let(RetroArchConfigParser::toRelativeStoragePath) ?: return@mapNotNull null
                val root = if (rel.startsWith("Android/data/")) StorageRoot.APP_SPECIFIC_EXTERNAL else StorageRoot.SHARED_STORAGE
                SaveCandidate(
                    path = rel,
                    root = root,
                    kind = key.kind,
                    needs = if (root == StorageRoot.SHARED_STORAGE) AccessRequirement.SAF else AccessRequirement.SHIZUKU,
                    verification = VerificationStatus.UNVERIFIED,
                    origin = CandidateOrigin.CONFIG,
                    note = "${key.key} з ${hint.path}",
                )
            }
            ConfigRead(hint.path, candidates)
        }
}
