package com.balloonstat.aftercast.model

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** 番組ごとの優先順位。ライブラリのファイルは常に一番下（この列挙には含めない）。 */
enum class Priority(val label: String) {
    HIGHEST("最優先"),
    NORMAL("通常"),
    LOW("低め"),
}

/** エピソードの再生状態（design/README.md「エピソードの状態」案3）。 */
enum class PlayState {
    UNPLAYED,
    IN_PROGRESS,
    PLAYED,
}

/**
 * 購読番組。id はフィードURLそのもの。
 * artStart / artEnd はアートワーク画像が無いときの仮グラデーション色（ARGB）。
 * artworkUrl があればそちらの画像を表示する。
 */
data class Show(
    val id: String,
    val feedUrl: String,
    val title: String,
    val publisher: String,
    val description: String,
    val artworkUrl: String = "",
    val artLabel: String = title,
    val artStart: Int = 0xFF1557B0.toInt(),
    val artEnd: Int = 0xFF7BAAF7.toInt(),
    val priority: Priority = Priority.NORMAL,
    val subscribed: Boolean = true,
    val archived: Boolean = false,
)

/** エピソード。durationSec / positionSec は秒、publishedAt は epoch ミリ秒。 */
data class Episode(
    val id: String,
    val showId: String,
    val guid: String,
    val title: String,
    val description: String,
    val audioUrl: String,
    val artworkUrl: String = "",
    val publishedAt: Long = 0L,
    val durationSec: Int = 0,
    val positionSec: Int = 0,
    val playState: PlayState = PlayState.UNPLAYED,
    val inQueue: Boolean = false,
    val downloaded: Boolean = false,
    /**
     * 新着（フィード更新で新しく見つかり、まだ既読でない）。
     * 再生開始、「再生済みにする」、キューから外す、「すべて既読にする」で
     * 既読になる。見た目の印は付けず、表示はデフォルトのまま。
     */
    val isNew: Boolean = false,
    /** キューに入れた順の連番（大きいほど後から入れた）。0は未割り当て。 */
    val queueSeq: Long = 0L,
    /** ダウンロードしたファイルの大きさ（バイト）。未ダウンロードは0。 */
    val downloadSize: Long = 0L,
    /** お気に入り。再生済みになってもダウンロードしたファイルを消さない。 */
    val favorite: Boolean = false,
) {
    val remainingMin: Int
        get() = if (durationSec <= 0) 0 else maxOf(1, (durationSec - positionSec + 59) / 60)
    val durationMin: Int
        get() = if (durationSec <= 0) 0 else maxOf(1, (durationSec + 59) / 60)
    /** ホームの日付表示（今日／昨日／M月d日）。 */
    val dateLabel: String get() = dateLabelOf(publishedAt)
    val dayLabel: String get() = dayLabelOf(publishedAt)
    val monthLabel: String get() = monthLabelOf(publishedAt)
}

private fun calendarOf(millis: Long): Calendar =
    Calendar.getInstance().apply { timeInMillis = millis }

fun dateLabelOf(millis: Long): String {
    if (millis <= 0L) return ""
    val cal = calendarOf(millis)
    val today = Calendar.getInstance()
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    fun sameDay(a: Calendar, b: Calendar): Boolean =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    return when {
        sameDay(cal, today) -> "今日"
        sameDay(cal, yesterday) -> "昨日"
        cal.get(Calendar.YEAR) == today.get(Calendar.YEAR) ->
            SimpleDateFormat("M月d日", Locale.JAPAN).format(cal.time)
        else -> SimpleDateFormat("yyyy年M月d日", Locale.JAPAN).format(cal.time)
    }
}

fun dayLabelOf(millis: Long): String =
    if (millis <= 0L) "" else calendarOf(millis).get(Calendar.DAY_OF_MONTH).toString()

fun monthLabelOf(millis: Long): String =
    if (millis <= 0L) "" else "${calendarOf(millis).get(Calendar.MONTH) + 1}月"

/**
 * ライブラリの音声ファイル（選んだフォルダ直下のMP3・m4a）。
 * uri は Storage Access Framework のドキュメントURI（文字列で保持する）。
 */
data class LibraryFile(
    val name: String,
    val uri: String,
)

/** フィード取得結果（購読前の候補表示と保存に使う）。 */
data class ParsedFeed(
    val show: Show,
    val episodes: List<Episode>,
)
