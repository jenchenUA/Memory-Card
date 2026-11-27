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
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/** Grants of folder trees via the system picker (ACTION_OPEN_DOCUMENT_TREE). */
interface SafTreeGrants {
    /** URI to pass to `ActivityResultContracts.OpenDocumentTree` so the picker opens at [relativePath]. */
    fun initialUriFor(relativePath: String): Uri

    /** Persists the read grant returned by the picker. Returns a ref to the tree root. */
    suspend fun persist(treeUri: String): FileRef

    /** Relative paths (on primary storage) of all trees we hold a persisted grant for. */
    suspend fun grantedPaths(): List<String>

    /** "content://…/tree/primary%3APSP%2FSAVEDATA" → "PSP/SAVEDATA"; null for SD cards and other providers. */
    fun relativePathOf(treeUri: String): String?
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
        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val docUri = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        FileRef(method, docUri.toString())
    }

    override suspend fun grantedPaths(): List<String> = withContext(io) {
        grantedTrees().map { it.second.removePrefix(PRIMARY) }
    }

    override fun relativePathOf(treeUri: String): String? {
        val uri = Uri.parse(treeUri)
        if (uri.authority != EXTERNAL_STORAGE_AUTHORITY) return null
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
        return docId.takeIf { it.startsWith(PRIMARY) }?.removePrefix(PRIMARY)?.trim('/')
    }

    override suspend fun resolve(root: StorageRoot, relativePath: String): Resolution = withContext(io) {
        if (root == StorageRoot.APP_SPECIFIC_EXTERNAL && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return@withContext Resolution.Unsupported(
                "Android 11+ не дозволяє обрати Android/data у системному picker",
            )
        }
        val targetDocId = PRIMARY + relativePath.normalizedRelativePath()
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

    /** (treeUri, treeDocumentId) of persisted read grants on primary external storage. */
    private fun grantedTrees(): List<Pair<Uri, String>> =
        resolver.persistedUriPermissions
            .filter { it.isReadPermission && it.uri.authority == EXTERNAL_STORAGE_AUTHORITY }
            .mapNotNull { perm ->
                runCatching { perm.uri to DocumentsContract.getTreeDocumentId(perm.uri) }.getOrNull()
            }
            .filter { it.second.startsWith(PRIMARY) }

    companion object {
        const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
        const val PRIMARY = "primary:"

        /** True when the tree with id [treeDocId] contains (or is) the document [targetDocId]. */
        fun covers(treeDocId: String, targetDocId: String): Boolean =
            treeDocId == targetDocId ||
                treeDocId == PRIMARY ||
                targetDocId.startsWith("$treeDocId/")
    }
}
