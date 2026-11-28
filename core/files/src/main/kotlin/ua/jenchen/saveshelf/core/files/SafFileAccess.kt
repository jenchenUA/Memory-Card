package ua.jenchen.saveshelf.core.files

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import ua.jenchen.saveshelf.core.model.AccessMethod
import ua.jenchen.saveshelf.core.model.StorageRoot
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/** Where a picked tree lives: [volume] = storage UUID (SD card), null = primary storage. */
data class TreeLocation(val volume: String?, val path: String)

/** Grants of folder trees via the system picker (ACTION_OPEN_DOCUMENT_TREE). */
interface SafTreeGrants {
    /** URI to pass to `ActivityResultContracts.OpenDocumentTree` so the picker opens at [relativePath]. */
    fun initialUriFor(relativePath: String): Uri

    /** Persists the read grant returned by the picker. Returns a ref to the tree root. */
    suspend fun persist(treeUri: String): FileRef

    /** Relative paths (on primary storage) of all trees we hold a persisted grant for. */
    suspend fun grantedPaths(): List<String>

    /**
     * "…/tree/primary%3APSP%2FSAVEDATA" → (null, "PSP/SAVEDATA"); "…/tree/7DFF-AB72%3AGames" → ("7DFF-AB72", "Games").
     * Null for other document providers (Drive, Downloads…).
     */
    fun locationOf(treeUri: String): TreeLocation?
}

/**
 * SAF access through ExternalStorageProvider. Grants are stored by the system
 * ([ContentResolver.getPersistedUriPermissions]), so we keep no copy of our own.
 */
@Singleton
class SafFileAccess @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:IoDispatcher private val io: CoroutineDispatcher,
) : FileAccess, SafTreeGrants {

    private val resolver: ContentResolver get() = context.contentResolver

    override val method = AccessMethod.SAF

    override suspend fun availability(): Availability = Availability.Available

    override fun initialUriFor(relativePath: String): Uri =
        DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, PRIMARY + relativePath.normalizedRelativePath())

    override suspend fun persist(treeUri: String): FileRef = withContext(io) {
        val uri = Uri.parse(treeUri)
        // Write is needed to apply cloud versions (stage 3+). The picker grants both; fall back to read-only.
        runCatching {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }.getOrElse { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val docUri = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        FileRef(method, docUri.toString())
    }

    override suspend fun grantedPaths(): List<String> = withContext(io) {
        grantedTrees().filter { it.second.startsWith(PRIMARY) }.map { it.second.removePrefix(PRIMARY) }
    }

    override fun locationOf(treeUri: String): TreeLocation? {
        val uri = Uri.parse(treeUri)
        if (uri.authority != EXTERNAL_STORAGE_AUTHORITY) return null
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
        return parseDocId(docId)
    }

    override suspend fun resolve(root: StorageRoot, relativePath: String, volume: String?): Resolution = withContext(io) {
        if (root == StorageRoot.APP_SPECIFIC_EXTERNAL && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return@withContext Resolution.Unsupported(
                "Android 11+ не дозволяє обрати Android/data у системному picker",
            )
        }
        val targetDocId = docIdOf(volume, relativePath)
        val tree = grantedTrees().firstOrNull { (_, treeDocId) -> covers(treeDocId, targetDocId) }
            ?: return@withContext Resolution.NoPermission("Немає SAF-доступу до теки, що містить $relativePath")
        val docUri = DocumentsContract.buildDocumentUriUsingTree(tree.first, targetDocId)
        try {
            resolver.query(docUri, arrayOf(Document.COLUMN_MIME_TYPE), null, null, null)?.use { c ->
                if (!c.moveToFirst()) return@withContext Resolution.NotFound
                Resolution.Found(FileRef(method, docUri.toString()), c.getString(0) == Document.MIME_TYPE_DIR)
            } ?: Resolution.NotFound
        } catch (_: FileNotFoundException) {
            Resolution.NotFound
        } catch (_: IllegalArgumentException) {
            Resolution.NotFound
        } catch (e: SecurityException) {
            Resolution.NoPermission(e.message ?: "SecurityException")
        }
    }

    override suspend fun list(dir: FileRef): List<FileEntry> = withContext(io) {
        val docUri = Uri.parse(dir.id)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(docUri, DocumentsContract.getDocumentId(docUri))
        val projection = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
        )
        // One query per folder — much faster than DocumentFile.listFiles() + per-file lookups.
        resolver.query(childrenUri, projection, null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(docUri, c.getString(0))
                    add(
                        FileEntry(
                            name = c.getString(1) ?: "",
                            isDirectory = c.getString(2) == Document.MIME_TYPE_DIR,
                            sizeBytes = if (c.isNull(3)) 0 else c.getLong(3),
                            lastModified = if (c.isNull(4)) 0 else c.getLong(4),
                            ref = FileRef(method, childUri.toString()),
                        ),
                    )
                }
            }
        } ?: emptyList()
    }

    override fun walk(dir: FileRef, maxDepth: Int): Flow<FileEntry> = walkByListing(dir, maxDepth).flowOn(io)

    override suspend fun openRead(file: FileRef): InputStream = withContext(io) {
        resolver.openInputStream(Uri.parse(file.id)) ?: throw FileNotFoundException(file.id)
    }

    override suspend fun createFile(dir: FileRef, name: String): FileRef = create(dir, name, "application/octet-stream")

    override suspend fun createDir(dir: FileRef, name: String): FileRef = create(dir, name, Document.MIME_TYPE_DIR)

    private suspend fun create(dir: FileRef, name: String, mime: String): FileRef = withContext(io) {
        if (child(dir, name) != null) throw IOException("$name вже існує")
        val uri = DocumentsContract.createDocument(resolver, Uri.parse(dir.id), mime, name)
            ?: throw IOException("Не вдалося створити $name (немає дозволу на запис?)")
        FileRef(method, uri.toString())
    }

    override suspend fun openWrite(file: FileRef): OutputStream = withContext(io) {
        resolver.openOutputStream(Uri.parse(file.id), "wt") ?: throw FileNotFoundException(file.id)
    }

    override suspend fun rename(ref: FileRef, newName: String): FileRef = withContext(io) {
        val uri = Uri.parse(ref.id)
        val renamed = DocumentsContract.renameDocument(resolver, uri, newName) ?: uri
        FileRef(method, renamed.toString())
    }

    override suspend fun delete(ref: FileRef): Unit = withContext(io) {
        if (!DocumentsContract.deleteDocument(resolver, Uri.parse(ref.id))) throw IOException("Не вдалося видалити ${ref.id}")
    }

    /** (treeUri, treeDocumentId) of persisted read grants on external storage volumes (primary and SD cards). */
    private fun grantedTrees(): List<Pair<Uri, String>> =
        resolver.persistedUriPermissions
            .filter { it.isReadPermission && it.uri.authority == EXTERNAL_STORAGE_AUTHORITY }
            .mapNotNull { perm ->
                runCatching { perm.uri to DocumentsContract.getTreeDocumentId(perm.uri) }.getOrNull()
            }

    companion object {
        const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
        const val PRIMARY = "primary:"

        /** ExternalStorageProvider document id: "primary:PSP/SAVEDATA" or "7DFF-AB72:Games /PSP ". */
        fun docIdOf(volume: String?, relativePath: String): String =
            (volume?.let { "$it:" } ?: PRIMARY) + relativePath.normalizedRelativePath()

        fun parseDocId(docId: String): TreeLocation? {
            val colon = docId.indexOf(':').takeIf { it > 0 } ?: return null
            val volume = docId.substring(0, colon).takeUnless { it == PRIMARY.dropLast(1) }
            return TreeLocation(volume, docId.substring(colon + 1).normalizedRelativePath())
        }

        /** True when the tree with id [treeDocId] contains (or is) the document [targetDocId]. */
        fun covers(treeDocId: String, targetDocId: String): Boolean =
            treeDocId == targetDocId ||
                (treeDocId.endsWith(":") && targetDocId.startsWith(treeDocId)) ||
                targetDocId.startsWith("$treeDocId/")
    }
}
