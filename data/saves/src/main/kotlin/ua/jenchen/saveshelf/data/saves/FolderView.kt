package ua.jenchen.saveshelf.data.saves

import ua.jenchen.saveshelf.core.files.FileAccess
import ua.jenchen.saveshelf.core.files.Resolution
import ua.jenchen.saveshelf.core.model.SaveCandidate
import ua.jenchen.saveshelf.data.saves.identify.readUpTo

/**
 * How a folder save looks in the cloud versus on this device. The scanner hashes and the packager
 * packs the cloud view; unpacking turns it back into local paths. Files outside the view stay as
 * they are on disk. For almost every emulator both views are the same ([Identity]).
 */
interface FolderView {
    /** The path inside the save as stored in the cloud, or null when the file is not part of it. */
    fun toCloud(localPath: String): String?

    /** Where a cloud path goes on this device. */
    fun toLocal(cloudPath: String): String

    object Identity : FolderView {
        override fun toCloud(localPath: String) = localPath
        override fun toLocal(cloudPath: String) = cloudPath
    }
}

/**
 * A Wii U save in Cemu (mlc01/usr/save/00050000/<title>): meta/, user/common/ and one folder per
 * account, user/<persistent id>. Cemu installs pick their own account ids (80000001 on one device,
 * 80000002 on another), so the active account's folder travels as "user/account" and lands in the
 * active account of the device that downloads it. Other accounts' folders are left alone.
 */
class CemuAccountView(private val account: String) : FolderView {
    override fun toCloud(localPath: String): String? {
        val parts = localPath.split('/')
        if (parts.size < 2 || !parts[0].equals("user", ignoreCase = true)) return localPath // meta/…
        return when {
            parts[1].equals("common", ignoreCase = true) -> localPath
            parts[1].equals(account, ignoreCase = true) -> (listOf("user", ACCOUNT) + parts.drop(2)).joinToString("/")
            ACCOUNT_ID.matches(parts[1]) -> null // another account on this device
            else -> localPath
        }
    }

    override fun toLocal(cloudPath: String): String {
        val parts = cloudPath.split('/')
        return if (parts.size >= 2 && parts[0] == "user" && parts[1] == ACCOUNT) (listOf("user", account) + parts.drop(2)).joinToString("/") else cloudPath
    }

    companion object {
        const val ACCOUNT = "account"
        private val ACCOUNT_ID = Regex("^[0-9a-fA-F]{8}$")
        private val PERSISTENT_ID = Regex("""<PersistentId>\s*(\d+)\s*</PersistentId>""")

        /** "2147483650" from Cemu's settings.xml → "80000002"; null when there is none. */
        fun accountFromSettings(xml: String): String? =
            PERSISTENT_ID.find(xml)?.groupValues?.get(1)?.toLongOrNull()?.let { "%08x".format(it) }
    }
}

object FolderViews {
    /**
     * The view for a source. Cemu: the active account from its settings.xml next to mlc01 (readable
     * where the saves are); without it, 80000001, Cemu's first account.
     */
    suspend fun forSource(access: FileAccess, emulatorId: String, c: SaveCandidate): FolderView {
        if (emulatorId != "cemu") return FolderView.Identity
        val base = c.path.trim('/').substringBefore("/mlc01", missingDelimiterValue = "")
        val account = base.takeIf { it.isNotEmpty() }?.let { b ->
            runCatching {
                (access.resolve(c.root, "$b/settings.xml", c.volume) as? Resolution.Found)?.takeIf { !it.isDirectory }
                    ?.let { f -> access.openRead(f.ref).use { it.readUpTo(256 * 1024) }.toString(Charsets.UTF_8) }
                    ?.let(CemuAccountView::accountFromSettings)
            }.getOrNull()
        }
        return CemuAccountView(account ?: "80000001")
    }
}
