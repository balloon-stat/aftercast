package com.balloonstat.aftercast.download

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.balloonstat.aftercast.model.Episode
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** ダウンロードの結果。 */
enum class DownloadResult {
    SUCCESS,
    CANCELLED,
    FAILED,
}

/** ダウンロード中の進み具合。totalBytes が0以下なら全体の大きさは不明。 */
data class DownloadProgress(
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
) {
    val percent: Int get() = downloadPercent(downloadedBytes, totalBytes)
}

/**
 * エピソードのダウンロード本体。
 * 複数頼まれた場合は順番待ちにして1つずつダウンロードする
 * （通信と電池の負担を抑え、進み具合の表示も単純にするため）。
 * 手動で頼まれたものと、新着の自動ダウンロードのものは同じ待ち行列に入る。
 * 自動のものはWi-Fi接続時のみ始め、Wi-Fiでない間は待ちのままにしておく
 * （後ろにある手動のものは、Wi-Fiでなくても先に進む）。
 * 自動ダウンロードの途中でWi-Fiが切れた場合は、モバイル通信で続けずに
 * 中断して待ちの先頭に戻し、Wi-Fiにつながったら最初からやり直す。
 * 進み具合と結果は、ポーリングではなくここからの通知で画面へ伝える。
 * 画面を閉じても続けられるよう、動いている間は DownloadService
 * （フォアグラウンドサービス）がプロセスを保つ。
 */
class EpisodeDownloader(context: Context) {

    interface Listener {
        /** 進み具合が変わったとき（パーセントが変わったとき等）。 */
        fun onDownloadProgress(episodeId: String)

        /**
         * 1件終わったとき（成功・中止・失敗）。失敗時は理由が入る。
         * auto は自動ダウンロードのものかどうか
         * （知らせを出すかどうかの判定に使う）。
         */
        fun onDownloadFinished(
            episode: Episode,
            result: DownloadResult,
            sizeBytes: Long,
            error: String?,
            auto: Boolean,
        )

        /** 待ち行列の顔ぶれが変わったとき（開始・追加・中止・終了）。 */
        fun onDownloadQueueChanged()
    }

    var listener: Listener? = null

    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    /** 待ち行列の1件。auto は新着の自動ダウンロードかどうか。 */
    private class QueuedDownload(val episode: Episode, var auto: Boolean)

    // Wi-Fi接続の監視（自動ダウンロードはWi-Fi接続時のみ行う）。
    // 変化はコールバックで受け、ポーリングはしない。
    private val wifiWatcher = WifiWatcher(appContext) { connected ->
        onWifiChanged(connected)
    }

    // 待ち行列と状態。画面側（メインスレッド）とダウンロード側の両方から
    // 触るため、lock で守る。
    private val lock = Any()
    private val queue = ArrayDeque<QueuedDownload>()
    private var active: QueuedDownload? = null
    private var activeConnection: HttpURLConnection? = null
    private val cancelledIds = mutableSetOf<String>()
    // Wi-Fiが切れて中断する対象（待ちの先頭に戻して、つながったらやり直す）
    private val wifiPausedIds = mutableSetOf<String>()
    private val progressById = mutableMapOf<String, DownloadProgress>()
    private var workerRunning = false

    /** ダウンロード中または順番待ちかどうか。 */
    fun isActiveOrQueued(episodeId: String): Boolean = synchronized(lock) {
        active?.episode?.id == episodeId ||
            queue.any { it.episode.id == episodeId }
    }

    fun isActive(episodeId: String): Boolean = synchronized(lock) {
        active?.episode?.id == episodeId
    }

    fun isQueued(episodeId: String): Boolean = synchronized(lock) {
        queue.any { it.episode.id == episodeId }
    }

    /**
     * Wi-Fi接続待ちかどうか（自動ダウンロードのものが待ちにいて、
     * 今Wi-Fiにつながっていない場合）。ボタンの表示に使う。
     */
    fun isWaitingForWifi(episodeId: String): Boolean =
        !wifiWatcher.isWifiConnected() && synchronized(lock) {
            queue.any { it.episode.id == episodeId && it.auto }
        }

    /** Wi-Fi接続待ちの件数（通知表示用）。 */
    val waitingForWifiCount: Int
        get() = if (wifiWatcher.isWifiConnected()) 0 else synchronized(lock) {
            queue.count { it.auto }
        }

    /** ダウンロード中・待ちが1件でもあるかどうか。 */
    val hasWork: Boolean
        get() = synchronized(lock) { active != null || queue.isNotEmpty() }

    /** 今ダウンロードしているエピソード（無ければ null）。通知表示用。 */
    val activeEpisode: Episode?
        get() = synchronized(lock) { active?.episode }

    /** 順番待ちの先頭のエピソード（無ければ null）。通知表示用。 */
    val firstQueuedEpisode: Episode?
        get() = synchronized(lock) { queue.firstOrNull()?.episode }

    /** 順番待ちの件数（通知表示用）。 */
    val queuedCount: Int
        get() = synchronized(lock) { queue.size }

    /** そのエピソードの進み具合（対象でなければ null）。 */
    fun progressOf(episodeId: String): DownloadProgress? = synchronized(lock) {
        progressById[episodeId]
    }

    /**
     * ダウンロードを頼む。既にダウンロード中・待ちなら何もしない
     * （ただし自動ダウンロードのものが待ち・ダウンロード中で、
     * 手動で頼まれた場合は手動扱いに変えて、Wi-Fiでなくても進める）。
     * 頼めたら true。
     * @param auto 新着の自動ダウンロードかどうか（Wi-Fi接続時のみ始める）
     */
    fun enqueue(episode: Episode, auto: Boolean = false): Boolean {
        var accepted = false
        var startWorker = false
        synchronized(lock) {
            val queued = queue.firstOrNull { it.episode.id == episode.id }
            when {
                active?.episode?.id == episode.id -> {
                    if (!auto && active?.auto == true) {
                        // 手動扱いに変える（Wi-Fiが切れても中断しない）
                        active?.auto = false
                        wifiPausedIds.remove(episode.id)
                        accepted = true
                    }
                }
                queued != null -> {
                    if (!auto && queued.auto) {
                        queued.auto = false
                        accepted = true
                        startWorker = markWorkerToStartLocked()
                    }
                }
                else -> {
                    cancelledIds.remove(episode.id)
                    wifiPausedIds.remove(episode.id)
                    queue.addLast(QueuedDownload(episode, auto))
                    progressById[episode.id] = DownloadProgress()
                    accepted = true
                    startWorker = markWorkerToStartLocked()
                }
            }
        }
        if (accepted) {
            listener?.onDownloadQueueChanged()
            if (startWorker) executor.execute { runQueue() }
        }
        return accepted
    }

    /**
     * 始められるものがあり、作業スレッドが動いていなければ
     * 動いていることにして true を返す（lock の中で呼ぶ）。
     * 自動のものしか無くWi-Fiでない間は、スレッドを起こさず待ちのままにする。
     */
    private fun markWorkerToStartLocked(): Boolean {
        if (workerRunning) return false
        val index = nextDownloadIndex(
            queue.map { it.auto }, wifiWatcher.isWifiConnected()
        )
        if (index < 0) return false
        workerRunning = true
        return true
    }

    /** Wi-Fi接続が変わったとき（WifiWatcherのコールバック）。 */
    private fun onWifiChanged(connected: Boolean) {
        var startWorker = false
        var connectionToCut: HttpURLConnection? = null
        synchronized(lock) {
            if (connected) {
                startWorker = markWorkerToStartLocked()
            } else {
                // 自動ダウンロードの途中なら、モバイル通信で続けずに中断する
                val current = active
                if (current != null && current.auto) {
                    wifiPausedIds.add(current.episode.id)
                    connectionToCut = activeConnection
                }
            }
        }
        try {
            connectionToCut?.disconnect()
        } catch (e: Exception) {
            // 切れなくても、読み取りの合間の確認で止まる
        }
        // 「Wi-Fi待ち」の表示を合わせ、つながったら待ちを始める
        mainHandler.post { listener?.onDownloadQueueChanged() }
        if (startWorker) executor.execute { runQueue() }
    }

    /**
     * 1件を中止する。待ちのものは行列から外し、ダウンロード中のものは
     * 接続を切って止める。途中のファイルは残さない。
     * 中止の対象があったら true（結果の通知は onDownloadFinished で行う。
     * 待ちのものを外した場合はその場で通知する）。
     */
    fun cancel(episodeId: String): Boolean {
        var queuedItem: QueuedDownload? = null
        var connection: HttpURLConnection? = null
        synchronized(lock) {
            val queued = queue.firstOrNull { it.episode.id == episodeId }
            if (queued != null) {
                queue.remove(queued)
                progressById.remove(episodeId)
                queuedItem = queued
            } else if (active?.episode?.id == episodeId) {
                cancelledIds.add(episodeId)
                wifiPausedIds.remove(episodeId)
                connection = activeConnection
            } else {
                return false
            }
        }
        // 読み取り中の接続を切ると、ダウンロード側が例外で抜けて後始末をする
        try {
            connection?.disconnect()
        } catch (e: Exception) {
            // 切れなくても中止フラグで次の読み取り前に止まる
        }
        val item = queuedItem
        if (item != null) {
            listener?.onDownloadFinished(
                item.episode, DownloadResult.CANCELLED, 0L, null, item.auto
            )
            listener?.onDownloadQueueChanged()
        }
        return true
    }

    /** すべて中止する（通知の中止ボタン、タスクを消したとき）。 */
    fun cancelAll() {
        val ids = synchronized(lock) {
            val all = mutableListOf<String>()
            active?.let { all.add(it.episode.id) }
            queue.forEach { all.add(it.episode.id) }
            all
        }
        ids.forEach { cancel(it) }
    }

    /**
     * 自動ダウンロードのものだけ中止する
     * （自動ダウンロードをオフにしたとき。手動のものは続ける）。
     */
    fun cancelAutoDownloads() {
        val ids = synchronized(lock) {
            val all = mutableListOf<String>()
            active?.let { if (it.auto) all.add(it.episode.id) }
            queue.forEach { if (it.auto) all.add(it.episode.id) }
            all
        }
        ids.forEach { cancel(it) }
    }

    /**
     * 待ち行列を順に処理する（専用スレッド）。
     * 1つ終わったら次を始める。始められるものが無くなったら
     * （自動のものしか残っておらずWi-Fiでない場合を含む）スレッドを終える。
     * Wi-Fiにつながったときや手動で頼まれたときに、また起こされる。
     */
    private fun runQueue() {
        while (true) {
            val item: QueuedDownload
            synchronized(lock) {
                val index = nextDownloadIndex(
                    queue.map { it.auto }, wifiWatcher.isWifiConnected()
                )
                if (index < 0) {
                    active = null
                    workerRunning = false
                    return
                }
                item = queue.removeAt(index)
                active = item
            }
            mainHandler.post { listener?.onDownloadQueueChanged() }
            val outcome = download(item)
            var requeued = false
            synchronized(lock) {
                if (active === item) active = null
                activeConnection = null
                cancelledIds.remove(item.episode.id)
                if (outcome.pausedForWifi &&
                    item.auto &&
                    queue.none { it.episode.id == item.episode.id }
                ) {
                    // Wi-Fiが切れて中断した分は、待ちの先頭に戻して
                    // つながったら最初からやり直す
                    wifiPausedIds.remove(item.episode.id)
                    progressById[item.episode.id] = DownloadProgress()
                    queue.addFirst(item)
                    requeued = true
                } else {
                    wifiPausedIds.remove(item.episode.id)
                    progressById.remove(item.episode.id)
                }
            }
            if (requeued) {
                mainHandler.post { listener?.onDownloadQueueChanged() }
            } else {
                mainHandler.post {
                    listener?.onDownloadFinished(
                        item.episode, outcome.result, outcome.sizeBytes,
                        outcome.error, item.auto
                    )
                    listener?.onDownloadQueueChanged()
                }
            }
        }
    }

    private data class Outcome(
        val result: DownloadResult,
        val sizeBytes: Long = 0L,
        val error: String? = null,
        /** Wi-Fiが切れて中断した（待ちに戻してやり直す）かどうか。 */
        val pausedForWifi: Boolean = false,
    )

    private fun isCancelled(episodeId: String): Boolean = synchronized(lock) {
        cancelledIds.contains(episodeId)
    }

    private fun isWifiPaused(episodeId: String): Boolean = synchronized(lock) {
        wifiPausedIds.contains(episodeId)
    }

    /**
     * 1件をダウンロードする（専用スレッド）。
     * 途中ファイルに書き、最後まで受け取れたら本来の名前に変える。
     * 中止・失敗のときは途中ファイルを消す。
     */
    private fun download(item: QueuedDownload): Outcome {
        val episode = item.episode
        // 自動ダウンロードはWi-Fi接続時のみ始める
        if (item.auto && !wifiWatcher.isWifiConnected()) {
            return Outcome(DownloadResult.CANCELLED, pausedForWifi = true)
        }
        val partFile = DownloadFiles.partFileFor(appContext, episode.id)
        val finalFile = DownloadFiles.fileFor(appContext, episode.id)
        var connection: HttpURLConnection? = null
        try {
            connection = openFollowingRedirects(episode.audioUrl)
            synchronized(lock) { activeConnection = connection }
            val code = connection.responseCode
            if (code !in 200..299) {
                return Outcome(
                    DownloadResult.FAILED,
                    error = "ダウンロードできませんでした（HTTP $code）"
                )
            }
            val total = connection.contentLengthLong
            var downloaded = 0L
            var lastPercent: Int? = null
            var lastNotifyAtMs = 0L
            updateProgress(episode.id, DownloadProgress(0L, total))
            val input = connection.inputStream
            val output = FileOutputStream(partFile)
            var lastWifiCheckAtMs = System.currentTimeMillis()
            try {
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    if (isCancelled(episode.id)) {
                        return Outcome(DownloadResult.CANCELLED)
                    }
                    if (item.auto && isWifiPaused(episode.id)) {
                        return Outcome(
                            DownloadResult.CANCELLED, pausedForWifi = true
                        )
                    }
                    // 自動ダウンロードの途中でWi-Fiが切れたら、
                    // モバイル通信で続けずに中断する（確認は1秒に1回まで）
                    if (item.auto) {
                        val nowMs = System.currentTimeMillis()
                        if (nowMs - lastWifiCheckAtMs >= 1000) {
                            lastWifiCheckAtMs = nowMs
                            if (!wifiWatcher.isWifiConnected()) {
                                return Outcome(
                                    DownloadResult.CANCELLED,
                                    pausedForWifi = true
                                )
                            }
                        }
                    }
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    downloaded += read
                    val percent = downloadPercent(downloaded, total)
                    val now = System.currentTimeMillis()
                    // 通知はパーセントが変わったときだけ（不明なときは0.5秒ごと）。
                    // 画面の作り直しが頻繁にならないようにする。
                    if (percent != lastPercent ||
                        (percent < 0 && now - lastNotifyAtMs >= 500)
                    ) {
                        lastPercent = percent
                        lastNotifyAtMs = now
                        updateProgress(
                            episode.id, DownloadProgress(downloaded, total)
                        )
                    }
                }
            } finally {
                try {
                    output.close()
                } catch (e: Exception) {
                    // 何もしない
                }
                try {
                    input.close()
                } catch (e: Exception) {
                    // 何もしない
                }
            }
            if (isCancelled(episode.id)) {
                return Outcome(DownloadResult.CANCELLED)
            }
            if (item.auto && isWifiPaused(episode.id)) {
                return Outcome(DownloadResult.CANCELLED, pausedForWifi = true)
            }
            if (downloaded <= 0L || (total > 0 && downloaded != total)) {
                return Outcome(
                    DownloadResult.FAILED,
                    error = "ダウンロードできませんでした（接続を確認してください）"
                )
            }
            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                // 名前を変えられない場合はコピーしてから消す
                partFile.inputStream().use { partInput ->
                    FileOutputStream(finalFile).use { finalOutput ->
                        partInput.copyTo(finalOutput)
                    }
                }
                partFile.delete()
            }
            return Outcome(DownloadResult.SUCCESS, sizeBytes = finalFile.length())
        } catch (e: Exception) {
            if (isCancelled(episode.id)) {
                return Outcome(DownloadResult.CANCELLED)
            }
            // Wi-Fiが切れて接続が落ちた場合は、失敗にせず待ちに戻す
            if (item.auto &&
                (isWifiPaused(episode.id) || !wifiWatcher.isWifiConnected())
            ) {
                return Outcome(DownloadResult.CANCELLED, pausedForWifi = true)
            }
            return Outcome(
                DownloadResult.FAILED,
                error = if (isNoSpace(e)) {
                    "ダウンロードできませんでした（空き容量が不足しています）"
                } else {
                    "ダウンロードできませんでした（接続を確認してください）"
                }
            )
        } finally {
            try {
                connection?.disconnect()
            } catch (e: Exception) {
                // 何もしない
            }
            // 成功以外では途中ファイルを残さない
            if (partFile.exists()) {
                try {
                    partFile.delete()
                } catch (e: Exception) {
                    // 消せなくても起動時の食い違い直しで消える
                }
            }
        }
    }

    private fun updateProgress(episodeId: String, progress: DownloadProgress) {
        synchronized(lock) { progressById[episodeId] = progress }
        mainHandler.post { listener?.onDownloadProgress(episodeId) }
    }

    private fun isNoSpace(e: Exception): Boolean {
        var cause: Throwable? = e
        while (cause != null) {
            val message = cause.message ?: ""
            if (message.contains("No space", ignoreCase = true) ||
                message.contains("ENOSPC", ignoreCase = true)
            ) {
                return true
            }
            cause = cause.cause
        }
        return false
    }

    /**
     * リダイレクトをたどって開く。
     * HttpURLConnection は http→https のような別方式への転送を
     * 自動ではたどらないため、自分でたどる（最大5回）。
     */
    private fun openFollowingRedirects(rawUrl: String): HttpURLConnection {
        var url = rawUrl.trim()
        var redirects = 0
        while (true) {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", USER_AGENT)
            // 圧縮されると全体の大きさが分からなくなるため、そのまま受け取る
            connection.setRequestProperty("Accept-Encoding", "identity")
            val code = connection.responseCode
            if (code in REDIRECT_CODES) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank() || redirects >= MAX_REDIRECTS) {
                    throw IOException("redirect")
                }
                url = URL(URL(url), location).toString()
                redirects++
                continue
            }
            return connection
        }
    }

    companion object {
        private const val USER_AGENT = "aftercast/0.8 (Android podcast player)"
        private const val MAX_REDIRECTS = 5
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
