package com.balloonstat.aftercast.download

import android.content.Context
import java.io.File

/**
 * ダウンロードしたエピソードの保存場所。
 * アプリ専用の領域（filesDir/downloads）に置くので、他のアプリからは見えず、
 * アンインストールすると一緒に消える。
 * ファイル名は DownloadPolicy.downloadFileName で決める。
 */
object DownloadFiles {

    /** 保存フォルダ（無ければ作る）。 */
    fun dir(context: Context): File =
        File(context.filesDir, "downloads").apply { mkdirs() }

    /** そのエピソードのダウンロード済みファイル。 */
    fun fileFor(context: Context, episodeId: String): File =
        File(dir(context), downloadFileName(episodeId))

    /** ダウンロード途中のファイル（終わったら本来の名前に変える）。 */
    fun partFileFor(context: Context, episodeId: String): File =
        File(dir(context), partFileName(downloadFileName(episodeId)))

    /** ダウンロード済みファイルが実際にあって再生に使えるかどうか。 */
    fun exists(context: Context, episodeId: String): Boolean {
        val file = fileFor(context, episodeId)
        return file.isFile && file.length() > 0L
    }

    /** 保存フォルダ直下のファイル名と大きさの一覧（食い違い直し用）。 */
    fun listFiles(context: Context): Map<String, Long> {
        val files = dir(context).listFiles() ?: return emptyMap()
        return files.filter { it.isFile }.associate { it.name to it.length() }
    }

    /** ファイルを消す（無ければ何もしない）。 */
    fun delete(context: Context, episodeId: String) {
        try {
            fileFor(context, episodeId).delete()
        } catch (e: Exception) {
            // 消せなくても起動時の食い違い直しで消える
        }
        try {
            partFileFor(context, episodeId).delete()
        } catch (e: Exception) {
            // 同上
        }
    }

    /** 名前を指定して消す（食い違い直し用）。 */
    fun deleteByName(context: Context, fileName: String) {
        try {
            File(dir(context), fileName).delete()
        } catch (e: Exception) {
            // 消せなくても次回起動時にまた試みる
        }
    }
}
