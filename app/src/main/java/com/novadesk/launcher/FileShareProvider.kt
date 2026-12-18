package com.novadesk.launcher

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException

/** Dosya Gezgini'nden başka uygulamalara (açma/paylaşma) salt okunur içerik URI'si verir. */
class FileShareProvider : ContentProvider() {

    private fun fileFor(uri: Uri): File? {
        val path = uri.path ?: return null
        if (path.startsWith("/u/")) {
            // Güncelleme APK'sı: yalnızca uygulamanın kendi önbelleğindeki update klasörü.
            val dir = File(context?.cacheDir ?: return null, "update").canonicalFile
            val f = File(dir, path.removePrefix("/u/")).canonicalFile
            return if (f.path.startsWith(dir.path + File.separator) && f.isFile) f else null
        }
        if (!path.startsWith("/f/")) return null
        val rel = path.removePrefix("/f/")
        val root = Environment.getExternalStorageDirectory().canonicalFile
        val f = File(root, rel).canonicalFile
        return if (f.path.startsWith(root.path + File.separator) && f.isFile) f else null
    }

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String? {
        val f = fileFor(uri) ?: return null
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "application/octet-stream"
    }

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?
    ): Cursor? {
        val f = fileFor(uri) ?: return null
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val c = MatrixCursor(cols)
        c.addRow(Array<Any?>(cols.size) {
            when (cols[it]) {
                OpenableColumns.DISPLAY_NAME -> f.name
                OpenableColumns.SIZE -> f.length()
                else -> null
            }
        })
        return c
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val f = fileFor(uri) ?: throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
