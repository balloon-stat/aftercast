package com.balloonstat.aftercast.data

import com.balloonstat.aftercast.model.LocalFile

/**
 * ライブラリの仮データ（第4段階でフォルダのMP3に置き換える）。
 * 番組とエピソードは第2段階で実データになったため、ここには残していない。
 */
object SampleData {

    val localFiles: List<LocalFile> = listOf(
        LocalFile("2026-12-17-news.mp3", 600),
        LocalFile("feed-article-black-hole.mp3", 240),
        LocalFile("science-radio-quantum.mp3", 1920),
        LocalFile("history-room-12.mp3", 900),
        LocalFile("talk-episode-08.mp3", 1080),
    )
}
