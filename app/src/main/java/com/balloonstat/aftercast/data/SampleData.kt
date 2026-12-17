package com.balloonstat.aftercast.data

import com.balloonstat.aftercast.model.Candidate
import com.balloonstat.aftercast.model.Episode
import com.balloonstat.aftercast.model.LocalFile
import com.balloonstat.aftercast.model.PlayState
import com.balloonstat.aftercast.model.Priority
import com.balloonstat.aftercast.model.Show

/**
 * 第1段階の仮データ。design/prototype.html のサンプルをそのまま使う。
 * 第2段階でRSS取得と保存に置き換える。
 */
object SampleData {

    val shows: List<Show> = listOf(
        Show(
            id = "news",
            title = "今日のニュース読み上げ",
            publisher = "Muse",
            description = "その日の主なニュースと背景を、約10分で読み上げます。",
            artLabel = "今日の\nニュース\n読み上げ",
            artStart = 0xFF1557B0.toInt(),
            artEnd = 0xFF7BAAF7.toInt(),
            priority = Priority.HIGHEST,
        ),
        Show(
            id = "feed",
            title = "フィード記事ポッドキャスト",
            publisher = "Muse",
            description = "フィードから選んだ記事を、毎日1本読み上げます。",
            artLabel = "フィード\n記事",
            artStart = 0xFF7B1FA2.toInt(),
            artEnd = 0xFFCE93D8.toInt(),
        ),
        Show(
            id = "science",
            title = "科学技術ラジオ",
            publisher = "科学編集部",
            description = "科学技術の話題を、背景から整理して紹介します。",
            artLabel = "科学技術\nラジオ",
            artStart = 0xFF00695C.toInt(),
            artEnd = 0xFF80CBC4.toInt(),
        ),
        Show(
            id = "history",
            title = "歴史の小部屋",
            publisher = "小部屋編集室",
            description = "歴史の小さな出来事を、短く掘り下げます。",
            artLabel = "歴史の\n小部屋",
            artStart = 0xFF8D4E00.toInt(),
            artEnd = 0xFFF9AB78.toInt(),
        ),
        Show(
            id = "talk",
            title = "ふたりの対話",
            publisher = "対話社",
            description = "ふたりの掛け合いで、身近な話題を話します。",
            artLabel = "ふたりの\n対話",
            artStart = 0xFFAD1457.toInt(),
            artEnd = 0xFFF48FB1.toInt(),
        ),
    )

    /** ホームのエピソード一覧（新しい順）。途中・未再生・再生済みを一通り含める。 */
    val homeEpisodes: List<Episode> = listOf(
        Episode(
            id = "news-1217",
            showId = "news",
            title = "12月17日のニュース",
            description = "セキュリティ文書、日経平均の回復など、その日の主なニュースと背景を読み上げます。",
            dateLabel = "今日",
            dayLabel = "17",
            monthLabel = "12月",
            durationSec = 600,
            positionSec = 228,
            playState = PlayState.IN_PROGRESS,
            inQueue = true,
            downloaded = true,
        ),
        Episode(
            id = "feed-blackhole",
            showId = "feed",
            title = "ブラックホールのジェットでプラズマ同士の追突を観測",
            description = "観測された現象と、その背景にある研究のポイントを短く紹介します。",
            dateLabel = "今日",
            dayLabel = "17",
            monthLabel = "12月",
            durationSec = 240,
        ),
        Episode(
            id = "science-quantum",
            showId = "science",
            title = "量子コンピュータはどこまで来たのか",
            description = "実用化に向けた進展と、まだ残されている技術的な課題を整理します。",
            dateLabel = "昨日",
            dayLabel = "16",
            monthLabel = "12月",
            durationSec = 1920,
            positionSec = 1190,
            playState = PlayState.IN_PROGRESS,
        ),
        Episode(
            id = "history-12",
            showId = "history",
            title = "第12回　港町の古い地図",
            description = "港町の古い地図から、当時の暮らしを読み解きます。",
            dateLabel = "12月15日",
            dayLabel = "15",
            monthLabel = "12月",
            durationSec = 900,
            positionSec = 900,
            playState = PlayState.PLAYED,
        ),
    )

    /** 番組詳細のエピソード一覧。ニュース以外は番組名から仮に作る。 */
    fun episodesOf(show: Show): List<Episode> {
        if (show.id == "news") {
            return listOf(
                homeEpisodes[0],
                Episode(
                    id = "news-1216",
                    showId = "news",
                    title = "12月16日のニュース",
                    description = "その日の主なニュースと背景の読み上げです。",
                    dateLabel = "昨日",
                    dayLabel = "16",
                    monthLabel = "12月",
                    durationSec = 600,
                ),
                Episode(
                    id = "news-1215",
                    showId = "news",
                    title = "12月15日のニュース",
                    description = "その日の主なニュースと背景の読み上げです。",
                    dateLabel = "12月15日",
                    dayLabel = "15",
                    monthLabel = "12月",
                    durationSec = 600,
                    positionSec = 600,
                    playState = PlayState.PLAYED,
                ),
            )
        }
        val own = homeEpisodes.filter { it.showId == show.id }
        val extra = listOf(
            Episode(
                id = "${show.id}-prev1",
                showId = show.id,
                title = "前回のエピソード",
                description = show.description,
                dateLabel = "12月14日",
                dayLabel = "14",
                monthLabel = "12月",
                durationSec = 720,
            ),
            Episode(
                id = "${show.id}-prev2",
                showId = show.id,
                title = "その前のエピソード",
                description = show.description,
                dateLabel = "12月7日",
                dayLabel = "7",
                monthLabel = "12月",
                durationSec = 660,
                positionSec = 660,
                playState = PlayState.PLAYED,
            ),
        )
        return own + extra
    }

    val localFiles: List<LocalFile> = listOf(
        LocalFile("2026-12-17-news.mp3", 600),
        LocalFile("feed-article-black-hole.mp3", 240),
        LocalFile("science-radio-quantum.mp3", 1920),
        LocalFile("history-room-12.mp3", 900),
        LocalFile("talk-episode-08.mp3", 1080),
    )

    /** 購読追加の仮カタログ（design/prototype.js の candidateCatalog と同じ）。 */
    val candidateCatalog: List<Candidate> = listOf(
        Candidate(
            id = "space",
            title = "宇宙の話",
            publisher = "星空編集部",
            description = "天文と宇宙開発を短く紹介する番組です。",
            artLabel = "宇宙",
            artStart = 0xFF283593.toInt(),
            artEnd = 0xFF9FA8DA.toInt(),
            keywords = "宇宙 天文 星 ロケット",
        ),
        Candidate(
            id = "movie",
            title = "映画ノート",
            publisher = "銀幕社",
            description = "新作と名作を、見どころから振り返ります。",
            artLabel = "映画",
            artStart = 0xFFAD1457.toInt(),
            artEnd = 0xFFF48FB1.toInt(),
            keywords = "映画 シネマ 作品",
        ),
        Candidate(
            id = "tools",
            title = "仕事の道具箱",
            publisher = "道具研究所",
            description = "アプリや文房具など、仕事の道具を試します。",
            artLabel = "道具",
            artStart = 0xFF00695C.toInt(),
            artEnd = 0xFF80CBC4.toInt(),
            keywords = "仕事 アプリ 道具 ガジェット",
        ),
        Candidate(
            id = "food",
            title = "ごはんの記録",
            publisher = "台所通信",
            description = "毎日の食事と食材の話を届けます。",
            artLabel = "ごはん",
            artStart = 0xFF8D4E00.toInt(),
            artEnd = 0xFFF9AB78.toInt(),
            keywords = "料理 食事 食材 ごはん",
        ),
    )
}
