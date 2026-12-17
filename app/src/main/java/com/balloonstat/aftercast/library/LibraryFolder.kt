package com.balloonstat.aftercast.library

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.balloonstat.aftercast.model.LibraryFile

/**
 * 選んだフォルダ（Storage Access Framework）の直下にある
 * MP3・m4aファイルの一覧を読む。サブフォルダの中は含めない。
 * フォルダへのアクセス許可はMainActivityが保持し（takePersistableUriPermission）、
 * ここでは保持済みの許可で読むだけ。ポーリングはせず、
 * ライブラリタブを開いたとき等に読み直す。
 */
object LibraryFolder {

    /** フォルダの読み取り結果。 */
    data class Listing(
        val folderName: String?,
        val files: List<LibraryFile>,
    )

    /**
     * フォルダ直下の対象ファイルをファイル名の自然順で返す。
     * フォルダが消えた・許可が失われた等で読めない場合は例外を投げる
     * （呼び出し側で「開けない」表示にする）。
     */
    fun list(context: Context, treeUri: Uri): Listing {
        val resolver = context.contentResolver
        val treeDocumentId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri, treeDocumentId
        )
        val files = mutableListOf<LibraryFile>()
        resolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            ),
            null, null, null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val documentId = cursor.getString(0) ?: continue
                val name = cursor.getString(1) ?: continue
                val mimeType = cursor.getString(2)
                if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) continue
                if (!isSupportedLibraryFile(name)) continue
                val documentUri = DocumentsContract.buildDocumentUriUsingTree(
                    treeUri, documentId
                )
                files.add(LibraryFile(name = name, uri = documentUri.toString()))
            }
        } ?: throw IllegalStateException("フォルダを開けませんでした")
        return Listing(
            folderName = folderName(context, treeUri, treeDocumentId),
            files = sortedLibraryFiles(files),
        )
    }

    /** フォルダ名（表示用。取れなければ null）。 */
    private fun folderName(context: Context, treeUri: Uri, treeDocumentId: String): String? {
        val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocumentId)
        return try {
            context.contentResolver.query(
                documentUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (e: Exception) {
            null
        }
    }
}
