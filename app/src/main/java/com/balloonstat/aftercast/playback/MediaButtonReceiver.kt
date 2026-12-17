package com.balloonstat.aftercast.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import com.balloonstat.aftercast.ui.AppState

/**
 * メディアボタン（車のナビ・ハンドル、Bluetooth機器等）を受ける入口。
 * メディアセッションが生きている間はそちらへ直接届くので、ここは主に
 * サービスが止まっているとき（通知を消した後など）に再生を始めるために使う。
 */
class MediaButtonReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MEDIA_BUTTON) return
        @Suppress("DEPRECATION")
        val keyEvent = intent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
            ?: return
        if (keyEvent.action != KeyEvent.ACTION_DOWN) return
        // サービスへ渡してメディアセッションに処理させる。
        // バックグラウンドからの起動が制限されて失敗した場合は、ここで直接処理する。
        if (!PlaybackService.requestMediaButton(context, intent)) {
            handleDirectly(context, keyEvent.keyCode)
        }
    }

    private fun handleDirectly(context: Context, keyCode: Int) {
        val command = mediaCommandForKeyCode(keyCode) ?: return
        val state = AppState.get(context)
        when (command) {
            MediaCommand.PLAY -> state.playForAutoPlay()
            MediaCommand.PAUSE -> state.pausePlayback()
            MediaCommand.STOP -> state.stopPlayback()
            MediaCommand.TOGGLE ->
                if (state.isPlaying) state.pausePlayback() else state.playForAutoPlay()
            MediaCommand.SKIP_FORWARD, MediaCommand.SKIP_BACK ->
                state.skipBy(skipSecondsFor(command))
        }
        if (state.isPlaying) PlaybackService.ensureRunning(context)
    }
}
