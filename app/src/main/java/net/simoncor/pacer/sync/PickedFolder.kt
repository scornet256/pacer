package net.simoncor.pacer.sync

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.IOException
import java.io.OutputStream

/** A folder from Android's own picker, which may also be one of another app, such as a cloud service. */
class PickedFolder(context: Context, private val tree: Uri) : BackupFolder {
    private val resolver = context.contentResolver
    private val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    override val remote = tree.authority != STORAGE

    /** Whether Pacer may still write there and the folder still exists. */
    fun reachable(): Boolean = resolver.persistedUriPermissions.any { it.uri == tree && it.isWritePermission } &&
        try {
            query(root, Document.COLUMN_DOCUMENT_ID).isNotEmpty()
        } catch (ignored: IOException) {
            false
        }

    /** What to call it on screen: with the folders above it, when Android tells. */
    fun title(): String {
        val path = DocumentsContract.getTreeDocumentId(tree)
        if (tree.authority == STORAGE) {
            path.substringAfter(':').takeIf { it.isNotEmpty() }?.let { return it }
        }
        return try {
            query(root, Document.COLUMN_DISPLAY_NAME).firstOrNull()?.first().orEmpty()
        } catch (ignored: IOException) {
            ""
        }
    }

    override fun files(): List<BackupFolder.Entry> {
        val children =
            DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_DOCUMENT_ID)
        return (if (remote) settled(children, columns) else query(children, *columns))
            .map { (name, id) -> BackupFolder.Entry(name, id) }
    }

    /**
     * An app with a server first answers with what it knew, and asks its server meanwhile. The first answer stays open,
     * because closing it can make the app stop asking.
     */
    private fun settled(children: Uri, columns: Array<String>): List<List<String>> = reaching {
        resolver.query(children, columns, null, null, null)?.use { first ->
            var loading = first.extras.getBoolean(DocumentsContract.EXTRA_LOADING)
            var tries = 0
            while (loading && tries++ < TRIES) {
                Thread.sleep(PAUSE_MS)
                loading = resolver.query(children, columns, null, null, null)?.use {
                    it.extras.getBoolean(DocumentsContract.EXTRA_LOADING)
                } ?: false
            }
        }
        query(children, *columns)
    }

    fun uri(file: BackupFolder.Entry): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, file.id)

    // Not as gzip: Android would add an extension to a name that does not end in .gz.
    override fun create(name: String): BackupFolder.Entry = reaching {
        val made = DocumentsContract.createDocument(resolver, root, "application/octet-stream", name)
            ?: throw IOException("could not make $name")
        BackupFolder.Entry(name, DocumentsContract.getDocumentId(made))
    }

    // "wt" also empties the file.
    override fun open(file: BackupFolder.Entry): OutputStream =
        reaching { resolver.openOutputStream(uri(file), "wt") ?: throw IOException("no output stream") }

    override fun rename(file: BackupFolder.Entry, name: String): Boolean = try {
        // Null means it was renamed without getting another address.
        DocumentsContract.renameDocument(resolver, uri(file), name)
        true
    } catch (ignored: UnsupportedOperationException) {
        false
    } catch (e: SecurityException) {
        throw IOException(e)
    } catch (e: IllegalStateException) {
        throw IOException(e)
    }

    override fun delete(file: BackupFolder.Entry) = reaching {
        if (!DocumentsContract.deleteDocument(resolver, uri(file))) throw IOException("could not delete ${file.name}")
    }

    private fun query(uri: Uri, vararg columns: String): List<List<String>> = reaching {
        resolver.query(uri, columns, null, null, null)?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(columns.indices.map { cursor.getString(it).orEmpty() })
            }
        } ?: throw IOException("no answer from the folder")
    }

    companion object {
        private const val STORAGE = "com.android.externalstorage.documents"
        private const val TRIES = 10
        private const val PAUSE_MS = 500L

        /** Where the picker opens the first time: Android does not allow the top of the storage. */
        val start: Uri = DocumentsContract.buildDocumentUri(STORAGE, "primary:Documents")
    }

    /** Other apps answer here, and they report trouble in many ways. */
    private fun <T> reaching(work: () -> T): T = try {
        work()
    } catch (e: SecurityException) {
        throw IOException(e)
    } catch (e: IllegalArgumentException) {
        throw IOException(e)
    } catch (e: IllegalStateException) {
        throw IOException(e)
    } catch (e: UnsupportedOperationException) {
        throw IOException(e)
    }
}
