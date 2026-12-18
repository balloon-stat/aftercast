package com.balloonstat.aftercast.playback

/**
 * バックグラウンド再生・Bluetooth・車載操作の判定（Androidに依存しない純粋なロジック）。
 * 自動再生で何を再生するか、オーディオフォーカスの変化にどう応じるか、
 * メディアボタンの割り当て、機器の接続・切断の扱い、通知の出し方を決める。
 */

/** Bluetooth接続時の自動再生で再生するもの。 */
enum class AutoPlayTarget {
    /** ミニプレイヤーに出ている現在のもの（エピソードまたはライブラリのファイル）をその位置から。 */
    CURRENT,

    /** 待ちの先頭のエピソード。 */
    QUEUE_HEAD,

    /** ライブラリの停止位置。 */
    LIBRARY,

    /** 再生するものが無い。 */
    NONE,
}

/**
 * 自動再生の対象。現在のものがあればそれを最優先し、
 * 無ければ待ちの先頭、それも無ければライブラリの停止位置。
 */
fun autoPlayTarget(
    hasCurrent: Boolean,
    waitingCount: Int,
    hasLibrary: Boolean
): AutoPlayTarget = when {
    hasCurrent -> AutoPlayTarget.CURRENT
    waitingCount > 0 -> AutoPlayTarget.QUEUE_HEAD
    hasLibrary -> AutoPlayTarget.LIBRARY
    else -> AutoPlayTarget.NONE
}

/** オーディオフォーカスの変化（AudioManagerの定数を写したもの）。 */
enum class FocusChange {
    /** 完全に失った（他のアプリが再生を始めた等）。 */
    LOSS,

    /** 一時的に失った（電話等）。戻ったら再開してよい。 */
    LOSS_TRANSIENT,

    /** 短い割り込み（通知音等）。音量を下げるだけでよい。 */
    LOSS_TRANSIENT_CAN_DUCK,

    /** フォーカスが戻った。 */
    GAIN,
}

/** オーディオフォーカスの変化に対して再生側が行うこと。 */
enum class FocusAction {
    NONE,

    /** 一時停止する（戻ったときの再開はポリシーが覚えている）。 */
    PAUSE,

    /** 一時停止していた再生を再開する。 */
    RESUME,

    /** 音量を下げる。 */
    DUCK,

    /** 音量を戻す。 */
    UNDUCK,

    /** 音量を戻して再生を再開する。 */
    UNDUCK_AND_RESUME,
}

/**
 * オーディオフォーカスの状態機械。
 * 一時的な喪失で止めた場合だけ、フォーカスが戻ったときに再開する。
 * ユーザーが自分で一時停止した場合は、戻っても勝手に再開しない。
 */
class AudioFocusPolicy {

    /** フォーカスが戻ったら再開すること（一次的な喪失で止めたときだけ true）。 */
    var resumeOnGain: Boolean = false
        private set

    /** 音量を下げている最中かどうか。 */
    var ducked: Boolean = false
        private set

    fun onFocusChange(change: FocusChange, isPlaying: Boolean): FocusAction =
        when (change) {
            FocusChange.LOSS -> {
                // 完全な喪失では再開しない
                resumeOnGain = false
                ducked = false
                if (isPlaying) FocusAction.PAUSE else FocusAction.NONE
            }
            FocusChange.LOSS_TRANSIENT -> {
                if (isPlaying) {
                    resumeOnGain = true
                    FocusAction.PAUSE
                } else {
                    // ユーザーが止めていた場合は、戻っても再開しない
                    FocusAction.NONE
                }
            }
            FocusChange.LOSS_TRANSIENT_CAN_DUCK -> {
                if (isPlaying && !ducked) {
                    ducked = true
                    FocusAction.DUCK
                } else {
                    FocusAction.NONE
                }
            }
            FocusChange.GAIN -> {
                val action = when {
                    ducked && resumeOnGain -> FocusAction.UNDUCK_AND_RESUME
                    ducked -> FocusAction.UNDUCK
                    resumeOnGain -> FocusAction.RESUME
                    else -> FocusAction.NONE
                }
                ducked = false
                resumeOnGain = false
                action
            }
        }

    /** ユーザーが自分で一時停止・停止したとき。再開の覚えを消す。 */
    fun onUserPaused() {
        resumeOnGain = false
        ducked = false
    }

    /**
     * フォーカスの取得が遅延許可になったとき（電話中など）。
     * 許可が下りたら（GAINが来たら）再生を始める。
     */
    fun onDelayedGain() {
        resumeOnGain = true
    }
}

/** メディアボタン（車のナビ・ハンドル、Bluetooth機器等）からの操作。 */
enum class MediaCommand {
    PLAY,
    PAUSE,
    STOP,
    TOGGLE,

    /** 「次へ」「早送り」は30秒進む。 */
    SKIP_FORWARD,

    /** 「前へ」「巻き戻し」は10秒戻る。 */
    SKIP_BACK,
}

/** スキップ操作で進む／戻る秒数（スキップでなければ0）。 */
fun skipSecondsFor(command: MediaCommand): Int = when (command) {
    MediaCommand.SKIP_FORWARD -> 30
    MediaCommand.SKIP_BACK -> -10
    else -> 0
}

/**
 * キーコード（KeyEventの定数値）から操作への割り当て。
 * 「次へ／早送り」は30秒進む、「前へ／巻き戻し」は10秒戻る。
 * 押し続けるとキーイベントが繰り返し届くので、そのたびにスキップする。
 */
fun mediaCommandForKeyCode(keyCode: Int): MediaCommand? = when (keyCode) {
    126 -> MediaCommand.PLAY // KEYCODE_MEDIA_PLAY
    127 -> MediaCommand.PAUSE // KEYCODE_MEDIA_PAUSE
    128 -> MediaCommand.STOP // KEYCODE_MEDIA_STOP
    85 -> MediaCommand.TOGGLE // KEYCODE_MEDIA_PLAY_PAUSE
    79 -> MediaCommand.TOGGLE // KEYCODE_HEADSETHOOK
    87 -> MediaCommand.SKIP_FORWARD // KEYCODE_MEDIA_NEXT
    90 -> MediaCommand.SKIP_FORWARD // KEYCODE_MEDIA_FAST_FORWARD
    88 -> MediaCommand.SKIP_BACK // KEYCODE_MEDIA_PREVIOUS
    89 -> MediaCommand.SKIP_BACK // KEYCODE_MEDIA_REWIND
    else -> null
}

/** 音声出力機器の種類（AudioDeviceInfoの型を写したもの）。 */
enum class AudioDeviceKind {
    BLUETOOTH,
    WIRED,
    OTHER,
}

/** 機器が接続されたときに自動再生するか（Bluetooth音声機器すべてが対象）。 */
fun shouldAutoPlayOnDeviceAdded(kind: AudioDeviceKind): Boolean =
    kind == AudioDeviceKind.BLUETOOTH

/** 機器が切断されたときに一時停止するか（Bluetoothと有線イヤホン）。 */
fun shouldPauseOnDeviceRemoved(kind: AudioDeviceKind): Boolean =
    kind == AudioDeviceKind.BLUETOOTH || kind == AudioDeviceKind.WIRED

/**
 * 機器が切断されたときに一時停止するか（残っている出力機器も見る形）。
 *
 * 車のナビでは、音声用（A2DP）と通話用（SCO）など複数のBluetooth機器が
 * 同時に現れ、接続の途中で片方だけ消えることがある。そのたびに止めると、
 * 接続直後に自動再生が始まってもすぐ一時停止してしまう。Bluetoothや
 * 有線の出力がまだ残っている間は止めず、無くなったときだけ止める。
 */
fun shouldPauseOnDeviceRemoved(
    kind: AudioDeviceKind,
    remainingKinds: Collection<AudioDeviceKind>
): Boolean =
    shouldPauseOnDeviceRemoved(kind) &&
        remainingKinds.none { shouldPauseOnDeviceRemoved(it) }

/** 通知の出し方。 */
enum class NotificationMode {
    /** フォアグラウンドサービスとして出し、スワイプで消せない。 */
    FOREGROUND,

    /** 一時停止中に出し、スワイプで消せる（消したら再生を終了する）。 */
    DISMISSIBLE,

    /** 出さない（再生するものが無い）。 */
    HIDDEN,
}

fun notificationMode(hasCurrent: Boolean, isPlaying: Boolean): NotificationMode = when {
    !hasCurrent -> NotificationMode.HIDDEN
    isPlaying -> NotificationMode.FOREGROUND
    else -> NotificationMode.DISMISSIBLE
}

/**
 * 最近のアプリ一覧からスワイプで消されたときに再生を止めるかどうか。
 * 戻る操作で画面を閉じた直後にタスクが消えた場合は、画面を閉じただけなので止めない
 * （バックグラウンド再生を続ける）。それ以外のタスク削除では止める。
 */
fun shouldStopOnTaskRemoved(nowMs: Long, lastNormalFinishAtMs: Long): Boolean =
    nowMs - lastNormalFinishAtMs > 2_000
