package com.balloonstat.aftercast.download

import java.security.MessageDigest
import java.util.Locale

/**
 * エピソードのダウンロードに関する判定（Android非依存の純粋ロジック）。
 * 容量表示の書式、進み具合のパーセント、保存ファイル名、
 * 起動時の食い違い直しの判定をここに分離する。
 */

/** ダウンロードの状態（ボタンの見た目と押したときの動きを決める）。 */
enum class DownloadState {
    /** 未ダウンロード。押すとダウンロードを始める。 */
    NONE,

    /** ダウンロード待ち（順番待ち）。押すと中止する。 */
    QUEUED,

    /** ダウンロード中。押すと中止する。 */
    DOWNLOADING,

    /** ダウンロード済み。押すと削除の確認を出す。 */
    DOWNLOADED,
}

/** ボタンの状態を決める。ダウンロード中・待ちは済み表示より優先する。 */
fun downloadStateOf(
    downloaded: Boolean,
    isActive: Boolean,
    isQueued: Boolean,
): DownloadState = when {
    isActive -> DownloadState.DOWNLOADING
    isQueued -> DownloadState.QUEUED
    downloaded -> DownloadState.DOWNLOADED
    else -> DownloadState.NONE
}

/**
 * 進み具合のパーセント（0〜100）。
 * 全体の大きさが分からないときは -1（数字を出さず「…」表示にする）。
 */
fun downloadPercent(downloadedBytes: Long, totalBytes: Long): Int {
    if (totalBytes <= 0L) return -1
    if (downloadedBytes <= 0L) return 0
    val percent = downloadedBytes * 100 / totalBytes
    return percent.coerceIn(0L, 100L).toInt()
}

/**
 * 容量の表示（例：512B、850KB、12.3MB、128MB、1.2GB）。
 * 1024進みで、100以上は整数、10以上は小数1桁（末尾の0は落とす）、
 * 10未満も小数1桁。0は「0MB」とする（合計表示で使うため）。
 */
fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0MB"
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024.0 && unit < units.size - 1) {
        value /= 1024.0
        unit++
    }
    if (unit == 0) return "${bytes}B"
    val text = if (value >= 100.0) {
        String.format(Locale.US, "%.0f", value)
    } else {
        String.format(Locale.US, "%.1f", value).removeSuffix(".0")
    }
    return text + units[unit]
}

/** ホームの「ダウンロード」絞り込みで出す合計表示（例：「3件 ・ 128MB」）。 */
fun downloadedSummaryLabel(count: Int, totalBytes: Long): String =
    "${count}件 ・ ${formatBytes(totalBytes)}"

/**
 * 保存ファイル名。エピソードid（フィードURL＋GUIDで長く、記号も含む）を
 * SHA-256の16進に変えて使う。拡張子は付けず、再生は中身で判定される。
 */
fun downloadFileName(episodeId: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(episodeId.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) } + ".audio"
}

/** ダウンロード途中のファイル名（終わったら本来の名前に変える）。 */
fun partFileName(fileName: String): String = "$fileName.part"

/** 途中のファイルかどうか。 */
fun isPartFileName(fileName: String): Boolean = fileName.endsWith(".part")

/** 途中のファイル名から本来のファイル名に戻す。 */
fun finalFileNameOf(partFileName: String): String =
    partFileName.removeSuffix(".part")

/**
 * 起動時の食い違い直しの結果。
 * 実ファイルに合わせてDBのダウンロード済みフラグと容量を直すために使う。
 */
data class DownloadReconcileResult(
    /** ダウンロード済みにして容量を記録するもの（id → ファイルの大きさ）。 */
    val markDownloaded: Map<String, Long>,
    /** 未ダウンロードに戻すもの（ファイルが無い、または再生済みで消すもの）。 */
    val clearDownloaded: Set<String>,
    /** 消すファイル名（途中ファイル、対応するエピソードが無いもの等）。 */
    val deleteFileNames: Set<String>,
)

/**
 * DBの状態と実ファイルの一覧を比べて、直し方を決める。
 *
 * @param episodeStates 全エピソードの id → (ダウンロード済みフラグ, 再生済みかどうか)
 * @param files 保存フォルダ直下のファイル名 → 大きさ
 *
 * 決め方：
 * - 途中のファイル（.part）はすべて消す（起動時点ではダウンロードは動いていない）
 * - 対応するエピソードが無いファイルは消す
 * - 再生済みのエピソードのファイルは消して未ダウンロードに戻す
 *   （最後まで聞いたら消す仕様の取りこぼしを直す）
 * - ファイルがあるのにフラグが立っていないものは、ダウンロード済みにして容量を記録する
 *   （保存直後にアプリが落ちた場合など）
 * - フラグが立っているのにファイルが無い（または空）ものは未ダウンロードに戻す
 * - 大きさが0のファイルは壊れているものとして消す
 */
fun reconcileDownloads(
    episodeStates: Map<String, Pair<Boolean, Boolean>>,
    files: Map<String, Long>,
): DownloadReconcileResult {
    val fileNameById = episodeStates.keys.associateWith { downloadFileName(it) }
    val idByFileName = fileNameById.entries.associate { (id, name) -> name to id }

    val mark = mutableMapOf<String, Long>()
    val clear = mutableSetOf<String>()
    val delete = mutableSetOf<String>()

    for ((name, size) in files) {
        if (isPartFileName(name)) {
            delete.add(name)
            continue
        }
        val episodeId = idByFileName[name]
        if (episodeId == null || size <= 0L) {
            delete.add(name)
            continue
        }
        val (downloaded, played) = episodeStates.getValue(episodeId)
        if (played) {
            // 再生済みになったら消す仕様。残っていたらここで消す
            delete.add(name)
            if (downloaded) clear.add(episodeId)
        } else {
            // 実ファイルがあるものはダウンロード済みとして容量も合わせる
            mark[episodeId] = size
        }
    }
    for ((episodeId, state) in episodeStates) {
        val (downloaded, _) = state
        if (downloaded && episodeId !in mark) {
            // ファイルが無い（または消す対象）のに済みになっているもの
            clear.add(episodeId)
        }
    }
    return DownloadReconcileResult(mark, clear, delete)
}

/**
 * 新着を自動ダウンロードの待ちに入れるかどうか。
 * 設定がオンで、再生済みでなく、ダウンロード済みでも
 * ダウンロード中・待ちでもないものだけが対象。
 * （「新しく見つかった新着だけ」という対象の絞り込みは呼び出し側で行う）
 */
fun shouldAutoDownload(
    autoDownloadEnabled: Boolean,
    played: Boolean,
    downloaded: Boolean,
    activeOrQueued: Boolean,
): Boolean =
    autoDownloadEnabled && !played && !downloaded && !activeOrQueued

/**
 * 待ちのものを今始められるかどうか。
 * 手動で頼まれたものは通信の種類によらず始められ、
 * 自動ダウンロードのものはWi-Fi接続時のみ始める。
 */
fun canStartDownload(auto: Boolean, wifiConnected: Boolean): Boolean =
    !auto || wifiConnected

/**
 * 待ち行列の中で次に始めるものの位置（無ければ -1）。
 * 手動のものはWi-Fiでなくても進み、自動のものはWi-Fiになるまで待つため、
 * 自動のものが前にいても、後ろの手動のものを先に始める。
 *
 * @param autoFlags 待ち行列の順に、自動ダウンロードかどうか
 */
fun nextDownloadIndex(autoFlags: List<Boolean>, wifiConnected: Boolean): Int =
    autoFlags.indexOfFirst { auto -> canStartDownload(auto, wifiConnected) }

/** カードのメニューのダウンロード項目。 */
enum class DownloadMenuItem {
    /** 「ダウンロードする」を出す。 */
    START,

    /** 「ダウンロードを削除」を出す。 */
    DELETE,

    /** 出さない。 */
    NONE,
}

/**
 * カードのメニューのダウンロード項目の出し分け。
 * ダウンロード済みのときだけ「ダウンロードを削除」、
 * 未ダウンロードでダウンロードできるときだけ「ダウンロードする」を出す。
 * ダウンロード中・待ち（Wi-Fi待ちを含む）のときは出さない
 * （中止はダウンロードボタンでできる）。
 * 再生済みのときも出さない（再生済みではダウンロード無効のため）。
 */
fun downloadMenuItem(state: DownloadState, played: Boolean): DownloadMenuItem = when {
    state == DownloadState.DOWNLOADED -> DownloadMenuItem.DELETE
    state == DownloadState.NONE && !played -> DownloadMenuItem.START
    else -> DownloadMenuItem.NONE
}
