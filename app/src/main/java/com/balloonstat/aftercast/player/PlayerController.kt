package com.balloonstat.aftercast.player

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.net.Uri
import com.balloonstat.aftercast.model.Episode
import com.balloonstat.aftercast.model.LibraryFile

/**
 * 音声の再生（MediaPlayer）。
 * ポッドキャストのエピソード（ストリーミング）と、ライブラリのファイル
 * （選んだフォルダ直下のMP3・m4a）の両方を、同じ仕組みで再生する。
 * バックグラウンド再生・通知・Bluetooth操作は第5段階のため、ここでは扱わない。
 * 画面を離れても、アプリのプロセスが生きている間は再生が続く。
 */
class PlayerController {

    interface Listener {
        /** 再生／一時停止／読み込み中などの状態が変わったとき。 */
        fun onPlayerStateChanged()
        /** エピソードを最後まで再生し終えたとき。 */
        fun onPlayerCompleted(episode: Episode)
        /** エピソードの再生に失敗したとき。 */
        fun onPlayerError(episode: Episode, message: String)
        /** ライブラリのファイルを最後まで再生し終えたとき。 */
        fun onLibraryCompleted(file: LibraryFile) {}
        /** ライブラリのファイルの再生に失敗したとき。 */
        fun onLibraryError(file: LibraryFile, message: String) {}
    }

    var listener: Listener? = null

    private var player: MediaPlayer? = null

    var currentEpisode: Episode? = null
        private set
    var currentLibraryFile: LibraryFile? = null
        private set
    var isPlaying: Boolean = false
        private set
    var isBuffering: Boolean = false
        private set
    var speed: Float = 1.0f
        private set

    // ライブラリのファイルを読み直すとき（準備に失敗した後の再開など）に使う
    private var libraryContext: Context? = null

    // 準備完了前に受けた開始位置（秒）と、長さの見込み（秒）
    private var pendingSeekSec: Int = 0
    private var durationHintSec: Int = 0
    private var prepared: Boolean = false

    val positionSec: Int
        get() = try {
            if (prepared) (player?.currentPosition ?: 0) / 1000 else pendingSeekSec
        } catch (e: IllegalStateException) {
            pendingSeekSec
        }

    val durationSec: Int
        get() = try {
            val duration = if (prepared) player?.duration ?: -1 else -1
            if (duration > 0) duration / 1000 else durationHintSec
        } catch (e: IllegalStateException) {
            durationHintSec
        }

    fun isCurrent(episode: Episode): Boolean = currentEpisode?.id == episode.id

    fun isCurrentLibrary(file: LibraryFile): Boolean =
        currentLibraryFile?.uri == file.uri

    /** エピソードを最初から、または保存された位置から再生する。 */
    fun play(episode: Episode, startPositionSec: Int) {
        currentEpisode = episode
        currentLibraryFile = null
        start(startPositionSec, episode.durationSec) { mediaPlayer ->
            mediaPlayer.setDataSource(episode.audioUrl)
        }
    }

    /** ライブラリのファイルを最初から、または保存された位置から再生する。 */
    fun playLibrary(
        context: Context,
        file: LibraryFile,
        startPositionSec: Int,
        durationHintSec: Int = 0
    ) {
        libraryContext = context.applicationContext
        currentEpisode = null
        currentLibraryFile = file
        start(startPositionSec, durationHintSec) { mediaPlayer ->
            mediaPlayer.setDataSource(context, Uri.parse(file.uri))
        }
    }

    private fun start(
        startPositionSec: Int,
        durationHint: Int,
        setSource: (MediaPlayer) -> Unit
    ) {
        releasePlayer()
        pendingSeekSec = maxOf(0, startPositionSec)
        durationHintSec = maxOf(0, durationHint)
        prepared = false
        isPlaying = true
        isBuffering = true

        val mediaPlayer = MediaPlayer()
        player = mediaPlayer
        try {
            mediaPlayer.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            setSource(mediaPlayer)
            mediaPlayer.setOnPreparedListener { mp ->
                if (player !== mp) return@setOnPreparedListener
                prepared = true
                isBuffering = false
                applySpeed(mp)
                if (pendingSeekSec > 0) {
                    mp.seekTo(pendingSeekSec * 1000)
                }
                if (isPlaying) mp.start()
                listener?.onPlayerStateChanged()
            }
            mediaPlayer.setOnInfoListener { _, what, _ ->
                when (what) {
                    MediaPlayer.MEDIA_INFO_BUFFERING_START -> {
                        isBuffering = true
                        listener?.onPlayerStateChanged()
                    }
                    MediaPlayer.MEDIA_INFO_BUFFERING_END -> {
                        isBuffering = false
                        listener?.onPlayerStateChanged()
                    }
                }
                true
            }
            mediaPlayer.setOnCompletionListener { mp ->
                if (player !== mp) return@setOnCompletionListener
                isPlaying = false
                isBuffering = false
                val finishedEpisode = currentEpisode
                val finishedFile = currentLibraryFile
                when {
                    finishedEpisode != null -> listener?.onPlayerCompleted(finishedEpisode)
                    finishedFile != null -> listener?.onLibraryCompleted(finishedFile)
                }
                listener?.onPlayerStateChanged()
            }
            mediaPlayer.setOnErrorListener { mp, _, _ ->
                if (player === mp) {
                    isPlaying = false
                    isBuffering = false
                    prepared = false
                    notifyError()
                    listener?.onPlayerStateChanged()
                }
                true
            }
            mediaPlayer.prepareAsync()
        } catch (e: Exception) {
            isPlaying = false
            isBuffering = false
            notifyError()
        }
        listener?.onPlayerStateChanged()
    }

    private fun notifyError() {
        val failedEpisode = currentEpisode
        val failedFile = currentLibraryFile
        when {
            failedEpisode != null -> listener?.onPlayerError(
                failedEpisode, "再生できませんでした（接続を確認してください）"
            )
            failedFile != null -> listener?.onLibraryError(
                failedFile, "再生できませんでした（ファイルを確認してください）"
            )
        }
    }

    fun pause() {
        if (!isPlaying) return
        isPlaying = false
        try {
            if (prepared && player?.isPlaying == true) player?.pause()
        } catch (e: IllegalStateException) {
            // 状態が変わっていたら何もしない
        }
        listener?.onPlayerStateChanged()
    }

    fun resume() {
        if (currentEpisode == null && currentLibraryFile == null) return
        if (player == null || !prepared && !isBuffering) {
            // 準備に失敗した後などは、保存位置から読み直す
            restartFromPending()
            return
        }
        isPlaying = true
        try {
            if (prepared) player?.start()
        } catch (e: IllegalStateException) {
            restartFromPending()
            return
        }
        listener?.onPlayerStateChanged()
    }

    private fun restartFromPending() {
        val episode = currentEpisode
        val file = currentLibraryFile
        val context = libraryContext
        when {
            episode != null -> play(episode, pendingSeekSec)
            file != null && context != null ->
                playLibrary(context, file, pendingSeekSec, durationHintSec)
        }
    }

    fun toggle() {
        if (isPlaying) pause() else resume()
    }

    fun seekTo(positionSec: Int) {
        val target = maxOf(0, positionSec)
        pendingSeekSec = target
        try {
            if (prepared) player?.seekTo(target * 1000)
        } catch (e: IllegalStateException) {
            // 何もしない
        }
        listener?.onPlayerStateChanged()
    }

    fun skipBy(deltaSec: Int) {
        val duration = durationSec
        var target = positionSec + deltaSec
        if (duration > 0) target = minOf(target, duration)
        seekTo(maxOf(0, target))
    }

    fun setSpeed(newSpeed: Float) {
        speed = newSpeed
        player?.let { if (prepared) applySpeed(it) }
    }

    private fun applySpeed(mediaPlayer: MediaPlayer) {
        try {
            mediaPlayer.playbackParams = PlaybackParams().setSpeed(speed)
        } catch (e: Exception) {
            // 速度変更に対応していない場合はそのまま再生する
        }
    }

    /** 再生を止めて解放する（アプリを閉じるとき、フォルダを変えるときなど）。 */
    fun stop() {
        releasePlayer()
        isPlaying = false
        isBuffering = false
        listener?.onPlayerStateChanged()
    }

    private fun releasePlayer() {
        try {
            player?.release()
        } catch (e: Exception) {
            // 何もしない
        }
        player = null
        prepared = false
    }
}
