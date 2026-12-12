package app.lumiere

import android.Manifest
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsProvider
import org.robolectric.Robolectric
import java.io.File
import java.io.FileNotFoundException

private const val AUTHORITY = "app.lumiere.test.documents"
private const val ROOT = "root"
private val COLUMNS = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)

/**
 * The phone's files as the system picker hands them out: one folder, reached
 * only through the content resolver, like Downloads or a cloud drive.
 */
class FakeDocuments : DocumentsProvider() {
    /** As when the drive is full or the permission has been taken back. */
    var broken = false

    val folder: File get() = File(context!!.filesDir, "documents").apply { mkdirs() }

    private fun file(id: String) = if (id == ROOT) folder else File(folder, id.removePrefix("$ROOT/"))

    override fun onCreate() = true

    override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(COLUMNS)

    override fun queryDocument(
        documentId: String,
        projection: Array<out String>?,
    ): Cursor = rows(listOf(documentId))

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?,
    ): Cursor = rows(file(parentDocumentId).list().orEmpty().map { "$ROOT/$it" })

    // What the system would say each file is; only pictures are told apart.
    private fun mime(
        id: String,
        name: String,
    ) = when {
        id == ROOT -> Document.MIME_TYPE_DIR
        name.endsWith(".png") -> "image/png"
        else -> "application/octet-stream"
    }

    private fun rows(ids: List<String>) =
        MatrixCursor(COLUMNS).apply {
            ids.forEach { id ->
                val name = if (id == ROOT) "My backups" else file(id).name
                addRow(arrayOf(id, name, mime(id, name)))
            }
        }

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?,
    ): ParcelFileDescriptor {
        if (broken) throw FileNotFoundException("broken")
        return ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.parseMode(mode))
    }

    override fun createDocument(
        parentDocumentId: String,
        mimeType: String,
        displayName: String,
    ): String {
        if (broken) throw FileNotFoundException("broken")
        File(folder, displayName).createNewFile()
        return "$ROOT/$displayName"
    }

    override fun deleteDocument(documentId: String) {
        file(documentId).delete()
    }

    override fun isChildDocument(
        parentDocumentId: String,
        documentId: String,
    ) = true

    /** The folder, as the folder picker returns it. */
    val tree: Uri get() = DocumentsContract.buildTreeDocumentUri(AUTHORITY, ROOT)

    /** A file in it, as the file picker returns one; it is made, empty, if it is not there. */
    fun document(name: String): Uri {
        File(folder, name).createNewFile()
        return DocumentsContract.buildDocumentUri(AUTHORITY, "$ROOT/$name")
    }

    fun names(): List<String> = folder.list().orEmpty().sorted()
}

/** Installs the provider, as the system has it installed. */
fun fakeDocuments(): FakeDocuments {
    val info =
        ProviderInfo().apply {
            authority = AUTHORITY
            exported = true
            grantUriPermissions = true
            readPermission = Manifest.permission.MANAGE_DOCUMENTS
            writePermission = Manifest.permission.MANAGE_DOCUMENTS
        }
    return Robolectric.buildContentProvider(FakeDocuments::class.java).create(info).get()
}
