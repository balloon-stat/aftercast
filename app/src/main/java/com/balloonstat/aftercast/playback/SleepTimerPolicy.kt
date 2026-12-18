package com.balloonstat.aftercast.playback

/**
 * スリープタイマーの判定（Androidに依存しない純粋なロジック）。
 * 実際の計時は ui/AppState が行い、ここは選択肢・フェードアウトの
 * 音量・残り時間表示・終了時の扱いだけを決める。
 * タイマーは再起動後は保持せず、解除された状態で始まる。
 */

/**
 * スリープタイマーの選択肢。minutes が null のものは時間では止まらない。
 * OFF は解除された状態で、メニューには出さない（選択中の項目を
 * もう一度選ぶと解除される）。
 */
enum class SleepTimerOption(val label: String, val minutes: Int?) {
    OFF("オフ", null),
    MIN_15("15分", 15),
    MIN_30("30分", 30),
    MIN_45("45分", 45),
    MIN_60("60分", 60),

    /** 現在のエピソード（またはライブラリのファイル）が終わった時点で止まる。 */
    END_OF_EPISODE("エピソード終了時", null),
}

/** メニューに出す選択肢（オフは出さない）。 */
val sleepTimerMenuOptions: List<SleepTimerOption> = listOf(
    SleepTimerOption.MIN_15,
    SleepTimerOption.MIN_30,
    SleepTimerOption.MIN_45,
    SleepTimerOption.MIN_60,
    SleepTimerOption.END_OF_EPISODE,
)

/**
 * メニューで項目を選んだときの次の状態。
 * 選択中の項目をもう一度選ぶと解除（オフ）になる。
 */
fun sleepTimerToggled(
    current: SleepTimerOption,
    selected: SleepTimerOption
): SleepTimerOption =
    if (current == selected) SleepTimerOption.OFF else selected

/** フェードアウトを始める残り時間（ミリ秒）。 */
const val SLEEP_TIMER_FADE_MS: Long = 5_000L

/** フェードアウト中の音量を更新する間隔（ミリ秒）。 */
const val SLEEP_TIMER_FADE_STEP_MS: Long = 250L

/**
 * 残り時間（ミリ秒）に対する音量の倍率。
 * フェードアウト開始前は1.0、残りが0に近づくにつれて0へ下げる。
 */
fun sleepTimerFadeVolume(remainingMs: Long): Float = when {
    remainingMs >= SLEEP_TIMER_FADE_MS -> 1.0f
    remainingMs <= 0L -> 0.0f
    else -> remainingMs.toFloat() / SLEEP_TIMER_FADE_MS.toFloat()
}

/**
 * 次にタイマーの確認を行うまでの待ち時間（ミリ秒）。
 * フェードアウト開始まではその時点まで待ち、フェードアウト中は
 * 細かく確認して音量を少しずつ下げる。残りが無ければ0。
 */
fun sleepTimerNextDelayMs(remainingMs: Long): Long = when {
    remainingMs <= 0L -> 0L
    remainingMs > SLEEP_TIMER_FADE_MS -> remainingMs - SLEEP_TIMER_FADE_MS
    else -> minOf(SLEEP_TIMER_FADE_STEP_MS, remainingMs)
}

/** 現在のエピソード／ファイルが終わった時点で次へ進まず止まるかどうか。 */
fun sleepTimerStopsAtCompletion(option: SleepTimerOption): Boolean =
    option == SleepTimerOption.END_OF_EPISODE

/**
 * タイマーボタンの近くに出す残り時間の表示。
 * 時間指定は「分:秒」（秒は切り上げ。15分ちょうどは「15:00」）、
 * エピソード終了時は「終了時」、オフは空文字。
 */
fun sleepTimerRemainingLabel(option: SleepTimerOption, remainingMs: Long): String =
    when (option) {
        SleepTimerOption.OFF -> ""
        SleepTimerOption.END_OF_EPISODE -> "終了時"
        else -> {
            val totalSec = ((maxOf(0L, remainingMs) + 999L) / 1000L).toInt()
            "%d:%02d".format(totalSec / 60, totalSec % 60)
        }
    }
