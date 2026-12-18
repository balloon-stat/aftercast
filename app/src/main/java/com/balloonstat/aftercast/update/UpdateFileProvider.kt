package com.balloonstat.aftercast.update

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/**
 * 更新用APKの写し（キャッシュ）をインストール画面へ渡すための部品。
 * 外部ライブラリ（AndroidXのFileProvider）を使わず、Android標準の
 * ContentProvider で同じ役割を持たせる。渡すのは
 * cacheDir/update/aftercast.apk の1ファイルだけ。
 */
class UpdateFileProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String? =
        if (isUpdateApk(uri)) AppUpdater.APK_MIME_TYPE else null

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (!isUpdateApk(uri)) throw FileNotFoundException(uri.toString())
        val file = updateFile()
        if (!file.isFile) throw FileNotFoundException(file.absolutePath)
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        if (!isUpdateApk(uri)) return null
        val file = updateFile()
        val columns = projection ?: arrayOf(
            OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE
        )
        val cursor = MatrixCursor(columns)
        val row = columns.map { column ->
            when (column) {
                OpenableColumns.DISPLAY_NAME -> UPDATE_APK_NAME
                OpenableColumns.SIZE -> if (file.isFile) file.length() else 0L
                else -> null
            }
        }
        cursor.addRow(row)
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    private fun isUpdateApk(uri: Uri): Boolean =
        uri.authority == AUTHORITY && uri.lastPathSegment == UPDATE_APK_NAME

    private fun updateFile(): File =
        File(File(context!!.cacheDir, "update"), UPDATE_APK_NAME)

    companion object {
        const val AUTHORITY = "com.balloonstat.aftercast.updatefiles"
    }
}
