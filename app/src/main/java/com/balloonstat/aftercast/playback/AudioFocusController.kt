package com.balloonstat.aftercast.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager

/**
 * オーディオフォーカスの取得と、電話・他のアプリの音への応答。
 * 判定は PlaybackPolicy.kt の AudioFocusPolicy が行い、ここはAndroid側の
 * 取得・解放と、結果を再生側のコールバックへ渡すことだけを行う。
 *
 * - 電話など一時的な割り込み：一時停止し、終わったら自動で再開する
 * - 短い割り込み（通知音等）：音量を下げるだけ（ダッキング）
 * - ユーザーが自分で一時停止した場合は、フォーカスが戻っても再開しない
 */
class AudioFocusController(
    context: Context,
    private val isPlaying: () -> Boolean,
    private val onPauseForFocus: () -> Unit,
    private val onResumeAfterFocus: () -> Unit,
    private val onDuck: () -> Unit,
    private val onUnduck: () -> Unit,
) {
    private val audioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val policy = AudioFocusPolicy()

    /** フォーカスを保持している（または遅延許可を待っている）かどうか。 */
    private var focusHeld: Boolean = false

    /** 今まさにフォーカスを持っているかどうか（一時的な喪失の間は false）。 */
    private var focusGranted: Boolean = false

    private val listener = AudioManager.OnAudioFocusChangeListener { change ->
        val mapped = when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> FocusChange.LOSS
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> FocusChange.LOSS_TRANSIENT
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ->
                FocusChange.LOSS_TRANSIENT_CAN_DUCK
            AudioManager.AUDIOFOCUS_GAIN -> FocusChange.GAIN
            else -> return@OnAudioFocusChangeListener
        }
        // 再開のコールバックの中でフォーカスを取り直さないよう、先に状態を合わせる
        when (mapped) {
            FocusChange.GAIN -> {
                focusHeld = true
                focusGranted = true
            }
            FocusChange.LOSS -> {
                // 完全に失ったら保持をやめる（次に再生するとき取り直す）
                focusHeld = false
                focusGranted = false
            }
            FocusChange.LOSS_TRANSIENT -> focusGranted = false
            FocusChange.LOSS_TRANSIENT_CAN_DUCK -> Unit
        }
        when (policy.onFocusChange(mapped, isPlaying())) {
            FocusAction.PAUSE -> onPauseForFocus()
            FocusAction.RESUME -> onResumeAfterFocus()
            FocusAction.DUCK -> onDuck()
            FocusAction.UNDUCK -> onUnduck()
            FocusAction.UNDUCK_AND_RESUME -> {
                onUnduck()
                onResumeAfterFocus()
            }
            FocusAction.NONE -> Unit
        }
        if (mapped == FocusChange.LOSS) onUnduck()
    }

    private val focusRequest: AudioFocusRequest =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setOnAudioFocusChangeListener(listener)
            // 短い割り込みでは止めずに音量を下げる（CAN_DUCKを受け取る）
            .setWillPauseWhenDucked(false)
            // 電話中など今は取得できない場合も、終わったら許可をもらう
            .setAcceptsDelayedFocusGain(true)
            .build()

    /** フォーカスが戻ったら再開する予定かどうか（一時停止中でも保持を続ける判断用）。 */
    val resumeOnGain: Boolean
        get() = policy.resumeOnGain

    /**
     * 再生を始める前にフォーカスを取得する。
     * 取得できない（電話中など）場合は遅延許可を待ち、その間は止めておくよう
     * false を返す。許可が下りたら onResumeAfterFocus が呼ばれる。
     */
    fun requestFocus(): Boolean {
        if (focusGranted) return true
        return when (audioManager.requestAudioFocus(focusRequest)) {
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                focusHeld = true
                focusGranted = true
                true
            }
            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                focusHeld = true
                focusGranted = false
                policy.onDelayedGain()
                false
            }
            else -> false
        }
    }

    /** フォーカスを解放する（ユーザーが一時停止・停止したとき）。 */
    fun abandonFocus() {
        if (focusHeld) {
            audioManager.abandonAudioFocusRequest(focusRequest)
            focusHeld = false
            focusGranted = false
        }
        policy.onUserPaused()
        onUnduck()
    }

    /** ユーザーが自分で一時停止したとき。再開の覚えを消して解放する。 */
    fun onUserPaused() {
        abandonFocus()
    }
}
