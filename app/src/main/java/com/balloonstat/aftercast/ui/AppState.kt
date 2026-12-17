package com.balloonstat.aftercast.ui

import com.balloonstat.aftercast.data.SampleData
import com.balloonstat.aftercast.model.Candidate
import com.balloonstat.aftercast.model.Episode
import com.balloonstat.aftercast.model.Priority
import com.balloonstat.aftercast.model.Show

enum class Tab(val label: String) {
    HOME("ホーム"),
    SUBSCRIBE("購読"),
    LIBRARY("ライブラリ"),
}

enum class Screen {
    TAB,
    SHOW,
    PLAYER,
}

/** 今どちらを再生しているか（ポッドキャストのエピソードか、ライブラリのMP3か）。 */
enum class Source {
    EPISODE,
    LIBRARY,
}

/**
 * 画面全体で共有する状態。第1段階では実際の音声は出さず、
 * 再生／一時停止などの見た目の切り替えだけを行う。
 * 第2段階以降で、実際の再生・保存に置き換える。
 */
class AppState {

    var tab: Tab = Tab.HOME
    var screen: Screen = Screen.TAB
    var currentShow: Show? = null
    var addSheetOpen: Boolean = false

    // 購読中の番組（候補から追加すると増える）
    val shows: MutableList<Show> = SampleData.shows.toMutableList()
    val subscribedIds: MutableSet<String> = SampleData.shows.map { it.id }.toMutableSet()
    val priorities: MutableMap<String, Priority> =
        SampleData.shows.associate { it.id to it.priority }.toMutableMap()

    // エピソードのキュー／ダウンロードの見た目上の状態
    val queuedIds: MutableSet<String> =
        SampleData.homeEpisodes.filter { it.inQueue }.map { it.id }.toMutableSet()
    val downloadedIds: MutableSet<String> =
        SampleData.homeEpisodes.filter { it.downloaded }.map { it.id }.toMutableSet()

    // 再生状態（見た目のみ）
    var source: Source = Source.EPISODE
    var isPlaying: Boolean = false
    var currentEpisode: Episode = SampleData.homeEpisodes[0]
    var positionSec: Int = SampleData.homeEpisodes[0].positionSec
    var durationSec: Int = SampleData.homeEpisodes[0].durationSec
    var speedIndex: Int = 0

    /** ライブラリで「現在位置」になっているファイルの番号（案Bの表示対象）。 */
    var libraryIndex: Int = 0

    val speeds: List<Float> = listOf(1.0f, 1.25f, 1.5f, 2.0f)

    fun showById(id: String): Show = shows.firstOrNull { it.id == id } ?: SampleData.shows[0]

    fun priorityOf(show: Show): Priority = priorities[show.id] ?: show.priority

    /** ミニプレイヤーと再生画面に出すタイトル・番組名。 */
    val currentTitle: String
        get() = if (source == Source.LIBRARY) {
            SampleData.localFiles[libraryIndex].name
        } else {
            currentEpisode.title
        }

    val currentShowName: String
        get() = if (source == Source.LIBRARY) {
            "端末内のMP3"
        } else {
            showById(currentEpisode.showId).title
        }

    val currentArtShow: Show
        get() = if (source == Source.LIBRARY) {
            // ライブラリ再生中は仮の色のアートワークを使う
            LIBRARY_ART
        } else {
            showById(currentEpisode.showId)
        }

    val progress: Float
        get() = if (durationSec <= 0) 0f else positionSec.toFloat() / durationSec

    fun toggleEpisode(episode: Episode) {
        if (source == Source.EPISODE && currentEpisode.id == episode.id) {
            isPlaying = !isPlaying
        } else {
            source = Source.EPISODE
            currentEpisode = episode
            positionSec = episode.positionSec
            durationSec = episode.durationSec
            isPlaying = true
        }
    }

    fun toggleLibraryFile(index: Int) {
        if (source == Source.LIBRARY && libraryIndex == index) {
            isPlaying = !isPlaying
        } else {
            source = Source.LIBRARY
            libraryIndex = index
            positionSec = 0
            durationSec = SampleData.localFiles[index].durationSec
            isPlaying = true
        }
    }

    fun togglePlayPause() {
        isPlaying = !isPlaying
    }

    fun isCurrentEpisode(episode: Episode): Boolean =
        source == Source.EPISODE && currentEpisode.id == episode.id

    fun isLibraryCurrent(index: Int): Boolean =
        source == Source.LIBRARY && libraryIndex == index

    /** ライブラリで位置だけ示す行（案B）。再生中は案Aになるため含めない。 */
    fun isLibraryPositionOnly(index: Int): Boolean =
        libraryIndex == index && !(source == Source.LIBRARY && isPlaying)

    fun addCandidate(candidate: Candidate) {
        if (shows.any { it.id == candidate.id }) {
            subscribedIds.add(candidate.id)
            return
        }
        shows.add(
            Show(
                id = candidate.id,
                title = candidate.title,
                publisher = candidate.publisher,
                description = candidate.description,
                artLabel = candidate.artLabel,
                artStart = candidate.artStart,
                artEnd = candidate.artEnd,
            )
        )
        subscribedIds.add(candidate.id)
        priorities[candidate.id] = Priority.NORMAL
    }

    companion object {
        private val LIBRARY_ART = Show(
            id = "library",
            title = "端末内のMP3",
            publisher = "",
            description = "",
            artLabel = "MP3",
            artStart = 0xFF37474F.toInt(),
            artEnd = 0xFF90A4AE.toInt(),
        )
    }
}

/** 画面側から MainActivity へ伝える操作。 */
interface Controller {
    val state: AppState
    fun showTab(tab: Tab)
    fun openShow(show: Show)
    fun openPlayer()
    fun goBack()
    fun refresh()
    fun toast(message: String)
}
