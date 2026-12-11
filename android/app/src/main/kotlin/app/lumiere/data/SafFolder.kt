package app.lumiere.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import app.lumiere.core.backup.BackupFolder
import java.io.OutputStream

private const val ANY_FILE = "application/octet-stream"

/** A folder picked with the system's folder picker, on the phone or in a cloud drive. */
class SafFolder(
    private val resolver: ContentResolver,
    private val tree: Uri,
) : BackupFolder {
    private val id get() = DocumentsContract.getTreeDocumentId(tree)

    override fun names(): List<String> = files().keys.toList()

    override suspend fun create(
        name: String,
        write: suspend (OutputStream) -> Unit,
    ) {
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        val file = checkNotNull(DocumentsContract.createDocument(resolver, folder, ANY_FILE, name))
        checkNotNull(resolver.openOutputStream(file, "wt")).use { write(it) }
    }

    override fun delete(name: String) {
        files()[name]?.let { DocumentsContract.deleteDocument(resolver, it) }
    }

    // Each file's name and where it is.
    private fun files(): Map<String, Uri> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
        val columns = arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_DOCUMENT_ID)
        return buildMap {
            resolver.query(children, columns, null, null)?.use { rows ->
                val name = rows.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)
                val document = rows.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)
                while (rows.moveToNext()) {
                    put(rows.getString(name), DocumentsContract.buildDocumentUriUsingTree(tree, rows.getString(document)))
                }
            }
        }
    }
}
