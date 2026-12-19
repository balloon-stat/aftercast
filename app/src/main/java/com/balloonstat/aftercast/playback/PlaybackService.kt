package com.balloonstat.aftercast.playback

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import com.balloonstat.aftercast.MainActivity
import com.balloonstat.aftercast.data.ArtworkCache
import com.balloonstat.aftercast.ui.AppState
import com.balloonstat.aftercast.ui.Source

/**
 * バックグラウンド再生のフォアグラウンドサービス。
 *
 * - 画面を閉じても・他のアプリを開いても再生を続ける
 * - 通知にエピソード名・番組名・アートワーク（ライブラリ再生中はファイル名・
 *   フォルダ名）を出し、10秒戻る／再生・一時停止／30秒進むを操作できる。
 *   通知を押すと再生画面が開く。一時停止中はスワイプで消せて、
 *   消したら再生を終了して位置を記憶する（再生中は消せない）
 * - メディアセッション経由でBluetoothスピーカーや車のナビ・ハンドルから
 *   操作できる。「次へ／早送り」は30秒進む、「前へ／巻き戻し」は10秒戻る
 *   （押し続けたら繰り返す）。ナビ側にはエピソード名、番組名、アートワーク、
 *   再生位置・長さ・再生状態を表示する
 * - 電話や他のアプリの音では一時停止して終わったら再開し、
 *   短い割り込みでは音量を下げるだけにする（AudioFocusController）
 * - 最近のアプリ一覧からスワイプで消したら再生を止めて位置を記憶する
 *
 * 再生そのものと待ちの順序は AppState / PlayerController が担い、
 * ここは通知・メディアセッション・フォーカスを状態に合わせるだけにする。
 */
class PlaybackService : Service() {

    private lateinit var state: AppState
    private lateinit var session: MediaSession
    private lateinit var focusController: AudioFocusController
    private val handler = Handler(Looper.getMainLooper())

    // フォアグラウンド表示中かどうか（一時停止で通知を消せる形に切り替えるため）
    private var foreground: Boolean = false

    // 終了処理中かどうか（状態変化の通知で通知を出し直さないため）
    private var shuttingDown: Boolean = false

    // Bluetoothの音声プロファイル接続待ちの後始末を予約済みかどうか
    private var autoPlayWaitScheduled: Boolean = false

    // アートワーク（取得済みのURLと画像。無ければ仮表示を作る）
    private var artworkUrl: String? = null
    private var artworkBitmap: Bitmap? = null
    private var artworkLoadingUrl: String? = null
    private var placeholderKey: String? = null
    private var placeholderBitmap: Bitmap? = null

    // 再生位置の定期保存（5秒ごと。ポーリングではなく保存だけ）
    private val saveTicker = object : Runnable {
        override fun run() {
            if (::state.isInitialized && state.isPlaying) {
                state.saveCurrentPosition()
                updateSessionState()
            }
            handler.postDelayed(this, 5_000)
        }
    }

    // MediaSessionのフラグとメディアボタン受信部品の指定は非推奨だが、
    // セッションが動いていないときのメディアボタン受け取りに使うため残す
    @Suppress("DEPRECATION")
    override fun onCreate() {
        super.onCreate()
        state = AppState.get(this)
        MediaNotification.ensureChannel(this)
        session = MediaSession(this, "aftercast").apply {
            setCallback(sessionCallback, handler)
            setFlags(
                MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or
                    MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS
            )
            setMediaButtonReceiver(
                PendingIntent.getBroadcast(
                    this@PlaybackService,
                    REQUEST_MEDIA_BUTTON,
                    Intent(this@PlaybackService, MediaButtonReceiver::class.java)
                        .setAction(Intent.ACTION_MEDIA_BUTTON),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
        }
        focusController = AudioFocusController(
            context = this,
            isPlaying = { state.isPlaying },
            onPauseForFocus = { state.pausePlayback() },
            onResumeAfterFocus = {
                if (!state.isPlaying && state.hasCurrent) state.playForAutoPlay()
            },
            onDuck = { state.player.setVolume(DUCK_VOLUME) },
            onUnduck = { state.player.setVolume(1.0f) },
        )
        state.onPlaybackChanged = { update() }
        handler.post(saveTicker)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // フォアグラウンドサービスとして起こされるため、まず通知を出して
        // 要件を満たしてから各操作を処理する（再生するものが無ければ仮の通知。
        // 一時停止や終了の場合は処理の中で消せる形・削除に切り替える）
        startForegroundWith(currentNotificationOrPlaceholder())
        when (intent?.action) {
            ACTION_UPDATE -> update()
            ACTION_AUTO_PLAY -> {
                if (state.playForAutoPlay(restartLibraryFromStart = true)) {
                    update()
                } else {
                    // 再生するものが無ければ通知を出さずに終わる
                    shutdown()
                }
            }
            ACTION_AUTO_PLAY_WHEN_READY -> {
                // Bluetoothの音声プロファイル接続待ち。接続したら機器監視が
                // 自動再生を始めるのが基本だが、機器監視が取りこぼす場合がある
                // （プロセス起動時点で既に接続済みとして覚えてしまった場合など）。
                // そのため、待ちの途中で一度だけ出力先を確認し、Bluetooth音声
                // 出力が現れていてまだ再生していなければ、ここから自動再生する。
                // 一定時間たっても現れなければ、この待ちのために起こした場合
                // だけ終わる（もともと通知が出ていた場合はそのまま残す）。
                val wasActive = session.isActive
                update()
                if (!autoPlayWaitScheduled) {
                    autoPlayWaitScheduled = true
                    handler.postDelayed(
                        { checkAutoPlayWait(wasActive, isFinal = false) },
                        AUTO_PLAY_CHECK_MS
                    )
                }
            }
            ACTION_PLAY -> {
                state.playForAutoPlay()
                update()
            }
            ACTION_PAUSE -> userPause()
            ACTION_PLAY_PAUSE -> {
                if (state.isPlaying) userPause() else state.playForAutoPlay()
                update()
            }
            ACTION_SKIP_BACK -> {
                state.skipBy(-10)
                update()
            }
            ACTION_SKIP_FORWARD -> {
                state.skipBy(30)
                update()
            }
            ACTION_STOP, ACTION_DISMISS -> shutdown()
            ACTION_MEDIA_BUTTON -> {
                @Suppress("DEPRECATION")
                val mediaIntent = intent.getParcelableExtra<Intent>(EXTRA_MEDIA_INTENT)
                @Suppress("DEPRECATION")
                val keyEvent =
                    mediaIntent?.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
                if (keyEvent == null ||
                    !session.controller.dispatchMediaButtonEvent(keyEvent)
                ) {
                    update()
                }
            }
            else -> update()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 最近のアプリ一覧からスワイプで消したら止めて位置を記憶する。
        // 戻る操作で画面を閉じた直後の場合は、画面を閉じただけなので続ける。
        if (shouldStopOnTaskRemoved(
                System.currentTimeMillis(), state.lastNormalFinishAtMs
            )
        ) {
            shutdown()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        handler.removeCallbacks(saveTicker)
        if (::state.isInitialized) {
            state.saveCurrentPosition()
            if (state.onPlaybackChanged != null) state.onPlaybackChanged = null
        }
        if (::focusController.isInitialized) focusController.abandonFocus()
        if (::session.isInitialized) {
            session.isActive = false
            session.release()
        }
        super.onDestroy()
    }

    /**
     * Bluetoothの音声プロファイル接続待ちの確認（待ちの途中と最後に1回ずつ）。
     * Bluetooth音声出力が現れていてまだ再生していなければ自動再生する。
     * 機器監視（DeviceConnectionWatcher）が接続を取りこぼした場合の受け皿で、
     * ポーリングはしない。
     */
    private fun checkAutoPlayWait(wasActive: Boolean, isFinal: Boolean) {
        if (shuttingDown || state.isPlaying) {
            autoPlayWaitScheduled = false
            return
        }
        if (DeviceConnectionWatcher.hasBluetoothAudioOutput(this)) {
            autoPlayWaitScheduled = false
            if (state.playForAutoPlay(restartLibraryFromStart = true)) {
                update()
            } else if (!wasActive) {
                shutdown()
            }
            return
        }
        if (isFinal) {
            autoPlayWaitScheduled = false
            if (!wasActive) shutdown()
        } else {
            handler.postDelayed(
                { checkAutoPlayWait(wasActive, isFinal = true) },
                AUTO_PLAY_WAIT_MS - AUTO_PLAY_CHECK_MS
            )
        }
    }

    /** ユーザーが自分で一時停止したとき（フォーカスが戻っても再開しない）。 */
    private fun userPause() {
        focusController.onUserPaused()
        state.pausePlayback()
        update()
    }

    /**
     * 再生を終了してサービスを止める（通知を消したとき、停止操作、
     * 最近のアプリ一覧から消したとき）。位置は保存される。
     */
    private fun shutdown() {
        if (shuttingDown) return
        shuttingDown = true
        focusController.abandonFocus()
        state.stopPlayback()
        val manager =
            getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(MediaNotification.NOTIFICATION_ID)
        stopForeground(STOP_FOREGROUND_REMOVE)
        foreground = false
        session.isActive = false
        stopSelf()
    }

    /** 通知とメディアセッションを現在の再生状態に合わせる。 */
    private fun update() {
        if (shuttingDown || !::state.isInitialized) return
        when (notificationMode(state.hasCurrent, state.isPlaying)) {
            NotificationMode.HIDDEN -> {
                // 再生するものが無ければ通知もサービスも残さない
                if (foreground || session.isActive) shutdown()
                return
            }
            NotificationMode.FOREGROUND -> {
                if (!focusController.requestFocus()) {
                    // 電話中などでフォーカスを取得できない間は止めておき、
                    // 許可が下りたら自動で始める
                    state.pausePlayback()
                    showDismissibleNotification()
                    return
                }
                updateSession()
                startForegroundWith(buildNotification())
            }
            NotificationMode.DISMISSIBLE -> {
                // 一時的な割り込みで止めている間はフォーカスを保持し続け、
                // 戻ったら再開する。ユーザーが止めた場合は解放する。
                if (!focusController.resumeOnGain) focusController.abandonFocus()
                showDismissibleNotification()
            }
        }
    }

    /** 一時停止中の通知（スワイプで消せる形）を出す。 */
    private fun showDismissibleNotification() {
        updateSession()
        if (foreground) {
            stopForeground(STOP_FOREGROUND_DETACH)
            foreground = false
        }
        val manager =
            getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(MediaNotification.NOTIFICATION_ID, buildNotification())
    }

    private fun startForegroundWith(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                MediaNotification.NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(MediaNotification.NOTIFICATION_ID, notification)
        }
        foreground = true
    }

    private fun currentNotificationOrPlaceholder(): android.app.Notification =
        if (::state.isInitialized && state.hasCurrent) {
            buildNotification()
        } else {
            MediaNotification.buildPlaceholder(this)
        }

    private fun buildNotification(): android.app.Notification =
        MediaNotification.build(
            context = this,
            title = state.currentTitle,
            text = state.currentShowName,
            artwork = currentArtwork(),
            isPlaying = state.isPlaying,
            sessionToken = session.sessionToken,
            contentIntent = PendingIntent.getActivity(
                this,
                REQUEST_OPEN_PLAYER,
                Intent(this, MainActivity::class.java).apply {
                    putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            ),
            deleteIntent = servicePendingIntent(ACTION_DISMISS, REQUEST_DISMISS),
            skipBackIntent = servicePendingIntent(ACTION_SKIP_BACK, REQUEST_SKIP_BACK),
            playPauseIntent = servicePendingIntent(ACTION_PLAY_PAUSE, REQUEST_PLAY_PAUSE),
            skipForwardIntent = servicePendingIntent(
                ACTION_SKIP_FORWARD, REQUEST_SKIP_FORWARD
            ),
        )

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getForegroundService(
            this,
            requestCode,
            Intent(this, PlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    /** メディアセッションのメタデータと再生状態を合わせる（ナビ側の表示）。 */
    private fun updateSession() {
        session.isActive = state.hasCurrent
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, state.currentTitle)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, state.currentTitle)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, state.currentShowName)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, state.currentShowName)
            .putString(
                MediaMetadata.METADATA_KEY_MEDIA_ID,
                if (state.source == Source.LIBRARY) {
                    state.libraryCurrentFile?.uri ?: ""
                } else {
                    state.currentEpisode?.id ?: ""
                }
            )
            .putLong(
                MediaMetadata.METADATA_KEY_DURATION,
                state.durationSec * 1000L
            )
        currentArtwork()?.let { bitmap ->
            metadata.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, bitmap)
            metadata.putBitmap(MediaMetadata.METADATA_KEY_ART, bitmap)
        }
        session.setMetadata(metadata.build())
        updateSessionState()
    }

    private fun updateSessionState() {
        if (!::session.isInitialized) return
        val playbackState = when {
            state.isBuffering -> PlaybackState.STATE_BUFFERING
            state.isPlaying -> PlaybackState.STATE_PLAYING
            state.hasCurrent -> PlaybackState.STATE_PAUSED
            else -> PlaybackState.STATE_STOPPED
        }
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or
                        PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_STOP or
                        PlaybackState.ACTION_SKIP_TO_NEXT or
                        PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackState.ACTION_FAST_FORWARD or
                        PlaybackState.ACTION_REWIND or
                        PlaybackState.ACTION_SEEK_TO
                )
                .setState(
                    playbackState,
                    state.positionSec * 1000L,
                    if (state.isPlaying) state.playbackSpeed else 0f,
                    SystemClock.elapsedRealtime()
                )
                .build()
        )
    }

    /**
     * 現在のアートワーク。取得済みならそれを、無ければ仮表示を返し、
     * 画像の取得が終わったら通知とメタデータを合わせ直す。
     */
    private fun currentArtwork(): Bitmap? {
        val url = state.currentArtworkUrl
        if (url.isBlank()) return placeholderArtwork()
        if (artworkUrl == url && artworkBitmap != null) return artworkBitmap
        if (artworkLoadingUrl != url) {
            artworkLoadingUrl = url
            ArtworkCache.load(this, url) { bitmap ->
                if (state.currentArtworkUrl == url) {
                    artworkUrl = url
                    artworkBitmap = bitmap
                    update()
                }
            }
        }
        return placeholderArtwork()
    }

    /** アートワークが無いときの仮表示（番組の色と頭文字、ライブラリは音符）。 */
    private fun placeholderArtwork(): Bitmap {
        val show = state.currentArtShow
        val key = "${show.id}:${show.artStart}:${show.artLabel}"
        placeholderBitmap?.let { if (placeholderKey == key) return it }
        val size = 512
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(show.artStart)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textAlign = Paint.Align.CENTER
            textSize = size * 0.42f
            isFakeBoldText = true
        }
        val label = show.artLabel.trim().take(1).ifBlank { "♪" }
        val baseline = size / 2f - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(label, size / 2f, baseline, paint)
        placeholderKey = key
        placeholderBitmap = bitmap
        return bitmap
    }

    private val sessionCallback = object : MediaSession.Callback() {
        override fun onPlay() {
            state.playForAutoPlay()
            update()
        }

        override fun onPause() {
            userPause()
        }

        override fun onStop() {
            shutdown()
        }

        // 「次へ」は次のエピソードではなく30秒進む
        override fun onSkipToNext() {
            state.skipBy(skipSecondsFor(MediaCommand.SKIP_FORWARD))
            update()
        }

        // 「前へ」は前のエピソードではなく10秒戻る
        override fun onSkipToPrevious() {
            state.skipBy(skipSecondsFor(MediaCommand.SKIP_BACK))
            update()
        }

        override fun onFastForward() {
            state.skipBy(skipSecondsFor(MediaCommand.SKIP_FORWARD))
            update()
        }

        override fun onRewind() {
            state.skipBy(skipSecondsFor(MediaCommand.SKIP_BACK))
            update()
        }

        override fun onSeekTo(pos: Long) {
            state.seekTo((pos / 1000).toInt())
            update()
        }

        override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
            @Suppress("DEPRECATION")
            val keyEvent =
                mediaButtonIntent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
            if (keyEvent != null && keyEvent.action == KeyEvent.ACTION_DOWN) {
                val command = mediaCommandForKeyCode(keyEvent.keyCode)
                // 「次へ／前へ／早送り／巻き戻し」はキーイベントで直接処理する。
                // 押し続けると繰り返し届くので、そのたびにスキップする。
                if (command == MediaCommand.SKIP_FORWARD ||
                    command == MediaCommand.SKIP_BACK
                ) {
                    state.skipBy(skipSecondsFor(command))
                    update()
                    return true
                }
            }
            return super.onMediaButtonEvent(mediaButtonIntent)
        }
    }

    companion object {
        private const val ACTION_UPDATE = "com.balloonstat.aftercast.action.UPDATE"
        private const val ACTION_AUTO_PLAY = "com.balloonstat.aftercast.action.AUTO_PLAY"
        private const val ACTION_AUTO_PLAY_WHEN_READY =
            "com.balloonstat.aftercast.action.AUTO_PLAY_WHEN_READY"
        private const val ACTION_PLAY = "com.balloonstat.aftercast.action.PLAY"
        private const val ACTION_PAUSE = "com.balloonstat.aftercast.action.PAUSE"
        private const val ACTION_PLAY_PAUSE =
            "com.balloonstat.aftercast.action.PLAY_PAUSE"
        private const val ACTION_SKIP_BACK = "com.balloonstat.aftercast.action.SKIP_BACK"
        private const val ACTION_SKIP_FORWARD =
            "com.balloonstat.aftercast.action.SKIP_FORWARD"
        private const val ACTION_STOP = "com.balloonstat.aftercast.action.STOP"
        private const val ACTION_DISMISS = "com.balloonstat.aftercast.action.DISMISS"
        private const val ACTION_MEDIA_BUTTON =
            "com.balloonstat.aftercast.action.MEDIA_BUTTON"
        private const val EXTRA_MEDIA_INTENT = "media_intent"

        private const val REQUEST_OPEN_PLAYER = 2001
        private const val REQUEST_DISMISS = 2002
        private const val REQUEST_SKIP_BACK = 2003
        private const val REQUEST_PLAY_PAUSE = 2004
        private const val REQUEST_SKIP_FORWARD = 2005
        private const val REQUEST_MEDIA_BUTTON = 2006

        private const val DUCK_VOLUME = 0.2f
        private const val AUTO_PLAY_WAIT_MS = 15_000L

        // 音声プロファイル接続待ちの途中で出力先を確認するまでの時間
        private const val AUTO_PLAY_CHECK_MS = 3_000L

        /**
         * 再生が始まったときにサービスを起こす（AppStateから呼ばれる）。
         * バックグラウンドからの起動が制限される場合は、再生自体は止めずに
         * できる範囲で試みる。
         */
        fun ensureRunning(context: Context) {
            val intent = Intent(context, PlaybackService::class.java)
                .setAction(ACTION_UPDATE)
            try {
                context.startForegroundService(intent)
            } catch (e: Exception) {
                try {
                    context.startService(intent)
                } catch (e2: Exception) {
                    // 起こせなくても再生は続ける（画面が前面にある間など）
                }
            }
        }

        /** Bluetooth接続時の自動再生をサービス経由で始める。 */
        fun requestAutoPlay(context: Context) {
            val intent = Intent(context, PlaybackService::class.java)
                .setAction(ACTION_AUTO_PLAY)
            try {
                context.startForegroundService(intent)
            } catch (e: Exception) {
                // 起動が制限された場合は直接再生を試みる
                if (AppState.get(context).playForAutoPlay(
                        restartLibraryFromStart = true
                    )
                ) ensureRunning(context)
            }
        }

        /**
         * Bluetoothの音声プロファイル接続を待つためにサービスだけ起こす。
         * 接続が済んだら機器監視が自動再生を始める。
         */
        fun requestAutoPlayWhenReady(context: Context) {
            val intent = Intent(context, PlaybackService::class.java)
                .setAction(ACTION_AUTO_PLAY_WHEN_READY)
            try {
                context.startForegroundService(intent)
            } catch (e: Exception) {
                // 起こせない場合は、プロセスが生きている間の機器監視に任せる
            }
        }

        /** メディアボタンをサービスへ渡す。渡せたら true。 */
        fun requestMediaButton(context: Context, mediaIntent: Intent): Boolean {
            val intent = Intent(context, PlaybackService::class.java)
                .setAction(ACTION_MEDIA_BUTTON)
                .putExtra(EXTRA_MEDIA_INTENT, mediaIntent)
            return try {
                context.startForegroundService(intent)
                true
            } catch (e: Exception) {
                false
            }
        }
    }
}
