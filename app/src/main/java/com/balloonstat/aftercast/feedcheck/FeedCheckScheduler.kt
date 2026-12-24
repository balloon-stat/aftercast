package com.balloonstat.aftercast.feedcheck

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.util.Calendar

/**
 * 決められた時間に1日1回フィードを確認する予約（AlarmManager）。
 * 数分程度のずれを許容し、正確な時刻の許可は使わない。
 * 設定はSharedPreferences（"aftercast"）に保存する。
 */
object FeedCheckScheduler {
    const val KEY_ENABLED = "feed_check_enabled"
    const val KEY_HOUR = "feed_check_hour"
    const val KEY_MINUTE = "feed_check_minute"
    const val DEFAULT_HOUR = 7
    const val DEFAULT_MINUTE = 0

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, false)

    fun hour(context: Context): Int =
        prefs(context).getInt(KEY_HOUR, DEFAULT_HOUR).coerceIn(0, 23)

    fun minute(context: Context): Int =
        prefs(context).getInt(KEY_MINUTE, DEFAULT_MINUTE).coerceIn(0, 59)

    /** 設定に合わせて予約する。オフなら予約を取り消す。 */
    fun reschedule(context: Context) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = pendingIntent(context)
        if (!isEnabled(context)) {
            alarm.cancel(pending)
            return
        }
        val triggerAt = nextTriggerAt(hour(context), minute(context))
        // 10分程度の幅で起こしてもらう（正確な時刻の許可は不要）
        alarm.setWindow(AlarmManager.RTC_WAKEUP, triggerAt, 10 * 60 * 1000L, pending)
    }

    /** 次の確認時刻（今日のその時刻を過ぎていたら明日）。 */
    fun nextTriggerAt(hour: Int, minute: Int, nowMs: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= nowMs) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences("aftercast", Context.MODE_PRIVATE)

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, FeedCheckReceiver::class.java)
            .setAction(FeedCheckReceiver.ACTION_FEED_CHECK)
        return PendingIntent.getBroadcast(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
