package com.balloonstat.aftercast.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import com.balloonstat.aftercast.MainActivity
import com.balloonstat.aftercast.R
import com.balloonstat.aftercast.playback.shouldStopOnTaskRemoved
import com.balloonstat.aftercast.ui.AppState

/**
 * ダウンロード中のフォアグラウンドサービス。
 *
 * 画面を閉じても・他のアプリを開いてもダウンロードが続くよう、
 * 動いている間だけプロセスを保ち、進み具合を通知に出す。
 * 再生のサービス（playback/PlaybackService）とは別に置くので、
 * 再生していないときにダウンロードだけ続く場合も、再生と同時の場合も
 * それぞれの通知で扱える。ダウンロードが全部終わったら自動で止まる。
 * 最近のアプリ一覧からスワイプで消した場合は中止して止まる
 * （戻る操作で画面を閉じた直後は、画面を閉じただけなので続ける）。
 *
 * ダウンロードそのものは EpisodeDownloader が行い、
 * ここは通知とサービスの寿命だけを扱う。
 */
class DownloadService : Service() {

    private lateinit var state: AppState
    private var foreground: Boolean = false

    override fun onCreate() {
        super.onCreate()
        state = AppState.get(this)
        ensureChannel(this)
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // フォアグラウンドサービスとして起こされるため、まず通知を出す
        startForegroundWith(buildNotification())
        when (intent?.action) {
            ACTION_CANCEL_ALL -> {
                state.cancelAllDownloads()
                // 終了の通知（onDownloadQueueChanged）で止まるが、
                // 念のためここでも現在の状態に合わせる
                updateOrStop()
            }
            ACTION_STOP -> stopService()
            else -> updateOrStop()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (::state.isInitialized &&
            shouldStopOnTaskRemoved(
                System.currentTimeMillis(), state.lastNormalFinishAtMs
            )
        ) {
            state.cancelAllDownloads()
            stopService()
        }
        super.onTaskRemoved(rootIntent)
    }

    /** 進み具合の通知を現在の状態に合わせる（AppStateから呼ばれる）。 */
    private fun updateOrStop() {
        if (!::state.isInitialized) return
        if (!state.hasDownloadWork) {
            stopService()
            return
        }
        startForegroundWith(buildNotification())
    }

    private fun stopService() {
        val manager =
            getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(NOTIFICATION_ID)
        if (foreground) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foreground = false
        }
        stopSelf()
    }

    private fun startForegroundWith(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        foreground = true
    }

    private fun buildNotification(): Notification {
        val downloader = state.downloader
        val active = downloader.activeEpisode
        val progress = active?.let { downloader.progressOf(it.id) }
        val percent = progress?.percent ?: -1
        val queued = downloader.queuedCount
        val waitingForWifi = downloader.waitingForWifiCount
        // 自動ダウンロードがWi-Fi接続を待っているだけの場合は、その旨を出す
        val onlyWaitingForWifi = active == null && waitingForWifi > 0
        val text = if (onlyWaitingForWifi) {
            "自動ダウンロードのWi-Fi接続待ち（${waitingForWifi}件）"
        } else {
            buildString {
                append("ダウンロード中")
                if (percent >= 0) append(" $percent%")
                if (queued > 0) append("（残り${queued}件）")
            }
        }
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(
                active?.title ?: downloader.firstQueuedEpisode?.title ?: "aftercast"
            )
            .setContentText(text)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    REQUEST_OPEN_APP,
                    Intent(this, MainActivity::class.java).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    ),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_close),
                    "中止",
                    PendingIntent.getForegroundService(
                        this,
                        REQUEST_CANCEL_ALL,
                        Intent(this, DownloadService::class.java)
                            .setAction(ACTION_CANCEL_ALL),
                        PendingIntent.FLAG_UPDATE_CURRENT or
                            PendingIntent.FLAG_IMMUTABLE
                    )
                ).build()
            )
        when {
            percent >= 0 -> builder.setProgress(100, percent, false)
            onlyWaitingForWifi -> builder.setProgress(0, 0, false)
            else -> builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "downloads"
        private const val NOTIFICATION_ID = 1002
        private const val ACTION_UPDATE =
            "com.balloonstat.aftercast.action.DOWNLOAD_UPDATE"
        private const val ACTION_STOP =
            "com.balloonstat.aftercast.action.DOWNLOAD_STOP"
        private const val ACTION_CANCEL_ALL =
            "com.balloonstat.aftercast.action.DOWNLOAD_CANCEL_ALL"
        private const val REQUEST_OPEN_APP = 2101
        private const val REQUEST_CANCEL_ALL = 2102

        // 動いているサービス（進み具合の通知を直接更新するため）。
        // パーセントが変わるたびに startForegroundService で起こし直すと、
        // UIスレッドでのインテント送信とサービスの受け取りが繰り返されるため、
        // 既に動いている場合はここから直接通知を合わせる。
        @Volatile
        private var instance: DownloadService? = null

        private fun ensureChannel(context: Context) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
                    as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "ダウンロード",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "エピソードのダウンロードの進み具合"
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }

        /**
         * ダウンロードが始まった・進んだときにサービスを起こして通知を合わせる。
         * バックグラウンドからの起動が制限される場合は、ダウンロード自体は
         * 止めずにできる範囲で試みる。
         */
        fun ensureRunning(context: Context) {
            val intent = Intent(context, DownloadService::class.java)
                .setAction(ACTION_UPDATE)
            try {
                context.startForegroundService(intent)
            } catch (e: Exception) {
                try {
                    context.startService(intent)
                } catch (e2: Exception) {
                    // 起こせなくてもダウンロードは続ける（画面が前面にある間など）
                }
            }
        }

        /**
         * 進み具合が変わったときに通知を合わせる。
         * サービスが既に動いていれば直接更新し、動いていなければ起こす。
         */
        fun updateProgress(context: Context) {
            val service = instance
            if (service != null) {
                service.updateOrStop()
            } else {
                ensureRunning(context)
            }
        }

        /** ダウンロードが全部終わったときにサービスを止める。 */
        fun requestStop(context: Context) {
            val intent = Intent(context, DownloadService::class.java)
                .setAction(ACTION_STOP)
            try {
                // バックグラウンドからでも止められるよう、
                // フォアグラウンドサービスとして起こしてから止める
                // （onStartCommand が通知を出してすぐ止める）
                context.startForegroundService(intent)
            } catch (e: Exception) {
                try {
                    context.startService(intent)
                } catch (e2: Exception) {
                    // 既に止まっている場合は何もしない
                }
            }
        }
    }
}
