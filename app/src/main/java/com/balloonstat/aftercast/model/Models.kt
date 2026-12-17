package com.balloonstat.aftercast.model

/** 番組ごとの優先順位。ライブラリのMP3は常に一番下（この列挙には含めない）。 */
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
 * 購読番組。
 * artStart / artEnd は仮アートワークのグラデーション色（ARGB）。
 * 第2段階でRSSのアートワーク画像に置き換える。
 */
data class Show(
    val id: String,
    val title: String,
    val publisher: String,
    val description: String,
    val artLabel: String,
    val artStart: Int,
    val artEnd: Int,
    val priority: Priority = Priority.NORMAL,
)

/** エピソード。durationSec / positionSec は秒。 */
data class Episode(
    val id: String,
    val showId: String,
    val title: String,
    val description: String,
    val dateLabel: String,
    val dayLabel: String,
    val monthLabel: String,
    val durationSec: Int,
    val positionSec: Int = 0,
    val playState: PlayState = PlayState.UNPLAYED,
    val inQueue: Boolean = false,
    val downloaded: Boolean = false,
) {
    val remainingMin: Int get() = maxOf(1, (durationSec - positionSec + 59) / 60)
    val durationMin: Int get() = maxOf(1, (durationSec + 59) / 60)
    val progress: Float
        get() = if (durationSec <= 0) 0f else positionSec.toFloat() / durationSec
}

/** ライブラリのMP3ファイル（第4段階でフォルダから読む。第1段階は仮データ）。 */
data class LocalFile(
    val name: String,
    val durationSec: Int,
)

/** 購読追加の候補（第1段階は仮カタログと、入力URLから作る候補）。 */
data class Candidate(
    val id: String,
    val title: String,
    val publisher: String,
    val description: String,
    val artLabel: String,
    val artStart: Int,
    val artEnd: Int,
    val keywords: String = "",
)
