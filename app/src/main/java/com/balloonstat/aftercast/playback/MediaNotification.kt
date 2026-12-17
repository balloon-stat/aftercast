package com.balloonstat.aftercast.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.session.MediaSession
import com.balloonstat.aftercast.R

/**
 * 再生中の通知の組み立て。
 * エピソード名（ライブラリ再生中はファイル名）と番組名（フォルダ名）、
 * アートワークを表示し、10秒戻る／再生・一時停止／30秒進むを操作できる。
 * 再生中はフォアグラウンドサービスの通知として消せず、
 * 一時停止中はスワイプで消せる（消したら再生を終了する）。
 */
object MediaNotification {

    const val CHANNEL_ID = "playback"
    const val NOTIFICATION_ID = 1001

    fun ensureChannel(context: Context) {
        val manager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "再生",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "再生中のエピソードと操作ボタン"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun build(
        context: Context,
        title: String,
        text: String,
        artwork: Bitmap?,
        isPlaying: Boolean,
        sessionToken: MediaSession.Token,
        contentIntent: PendingIntent,
        deleteIntent: PendingIntent,
        skipBackIntent: PendingIntent,
        playPauseIntent: PendingIntent,
        skipForwardIntent: PendingIntent,
    ): Notification {
        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setDeleteIntent(deleteIntent)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            // 再生中は消せず、一時停止中はスワイプで消せる
            .setOngoing(isPlaying)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(context, R.drawable.ic_replay_10),
                    "10秒戻る", skipBackIntent
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(
                        context,
                        if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                    ),
                    if (isPlaying) "一時停止" else "再生",
                    playPauseIntent
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(context, R.drawable.ic_forward_30),
                    "30秒進む", skipForwardIntent
                ).build()
            )
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
        if (artwork != null) builder.setLargeIcon(artwork)
        return builder.build()
    }

    /** 再生するものが無いときの仮の通知（フォアグラウンド開始の要件を満たすためだけ）。 */
    fun buildPlaceholder(context: Context): Notification =
        Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("aftercast")
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .build()
}
