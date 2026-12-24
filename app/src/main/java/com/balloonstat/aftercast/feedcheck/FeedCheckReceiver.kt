package com.balloonstat.aftercast.feedcheck

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.balloonstat.aftercast.ui.AppState

/**
 * 決められた時間のフィード確認と、再起動後の予約し直し。
 * AlarmManagerが起こすのはプロセスで、再生サービスは起こさない。
 * 新着はキューに入り、自動ダウンロードがオンならダウンロードされる
 * （既存のフィード更新と同じ扱い）。通知は出さない。
 */
class FeedCheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED -> FeedCheckScheduler.reschedule(context)
            ACTION_FEED_CHECK -> {
                // 次の日の分を先に予約する
                FeedCheckScheduler.reschedule(context)
                if (!FeedCheckScheduler.isEnabled(context)) return
                val pending = goAsync()
                AppState.get(context).refreshAllFeeds(notify = false) {
                    pending.finish()
                }
            }
        }
    }

    companion object {
        const val ACTION_FEED_CHECK = "com.balloonstat.aftercast.FEED_CHECK"
    }
}
