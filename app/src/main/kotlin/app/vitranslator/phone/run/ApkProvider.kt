package app.vitranslator.phone.run

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File

/**
 * gamefa (owner 2026-11-22: "a download that sticks needs a button that carries it on"): the app downloads
 * its update itself (resuming where it stopped), so Android's installer reads the APK from here:
 * content://<package>.apk/Gamefa-<version>.apk, read only, only that file name, only with the grant the
 * app gives the installer.
 */
class ApkProvider : ContentProvider() {
    private fun file(uri: Uri): File? {
        val name = uri.lastPathSegment ?: return null
        if (!NAME.matches(name)) return null
        val dir = context?.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return null
        return File(dir, name).takeIf { it.isFile }
    }

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? =
        file(uri)?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }

    override fun getType(uri: Uri) = "application/vnd.android.package-archive"

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        val f = file(uri) ?: return null
        return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf<Any>(f.name, f.length())) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        // (2026-11-27: and Gamefa Test's Gamefa-0.4.91-b140.apk: without "-b<build>" the installer got nothing and
        // said "There was a problem parsing the package")
        private val NAME = Regex("^(Gamefa|testgamefa)-[0-9.]+(-b[0-9]+)?\\.apk$")
        fun uri(pkg: String, name: String): Uri = Uri.parse("content://$pkg.apk/$name")
    }
}
