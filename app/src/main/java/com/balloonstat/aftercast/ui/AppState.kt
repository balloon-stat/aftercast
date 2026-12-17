package com.balloonstat.aftercast.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.balloonstat.aftercast.data.Database
import com.balloonstat.aftercast.data.FeedFetcher
import com.balloonstat.aftercast.data.SampleData
import com.balloonstat.aftercast.model.Episode
import com.balloonstat.aftercast.model.ParsedFeed
import com.balloonstat.aftercast.model.PlayState
import com.balloonstat.aftercast.model.Priority
import com.balloonstat.aftercast.model.Show
import com.balloonstat.aftercast.player.PlayerController
import java.util.concurrent.Executors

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
 * 画面全体で共有する状態。
 * 購読番組とエピソードはSQLiteから読み、再生はPlayerControllerが行う。
 * ライブラリは第4段階のため仮データの見た目切り替えのまま。
 */
class AppState(context: Context) : PlayerController.Listener {

    private val appContext: Context = context.applicationContext
    val database: Database = Database(appContext)
    val player: PlayerController = PlayerController()

    private val prefs = appContext.getSharedPreferences("aftercast", Context.MODE_PRIVATE)
    private val executor = Executors.newFixedThreadPool(2)
    private val mainHandler = Handler(Looper.getMainLooper())

    /** 状態が変わったときに画面を描き直すための通知（MainActivityが設定する）。 */
    var onChanged: (() -> Unit)? = null
    var onToast: ((String) -> Unit)? = null

    var tab: Tab = Tab.HOME
    var screen: Screen = Screen.TAB
    var currentShow: Show? = null
    var addSheetOpen: Boolean = false

    // 購読番組とエピソード（実データ）
    var shows: List<Show> = emptyList()
        private set
    var homeEpisodes: List<Episode> = emptyList()
        private set

    // エピソードのキュー／ダウンロードの見た目上の状態（本実装は第3段階以降）
    val queuedIds: MutableSet<String> = mutableSetOf()
    val downloadedIds: MutableSet<String> = mutableSetOf()

    // 再生状態
    var source: Source = Source.EPISODE
    var currentEpisode: Episode? = null
        private set
    var speedIndex: Int = 0
        private set
    val speeds: List<Float> = listOf(1.0f, 1.25f, 1.5f, 2.0f)

    /** ライブラリで「現在位置」になっているファイルの番号（案Bの表示対象）。 */
    var libraryIndex: Int = 0
    private var libraryPlaying: Boolean = false
    private var libraryPositionSec: Int = 0

    var refreshing: Boolean = false
        private set

    init {
        player.listener = this
        speedIndex = prefs.getInt(KEY_SPEED_INDEX, 0).coerceIn(0, speeds.size - 1)
        player.setSpeed(speeds[speedIndex])
        reload()
        // 前回聞いていたエピソードをミニプレイヤーに出す
        val lastId = prefs.getString(KEY_LAST_EPISODE, null)
        if (lastId != null) {
            currentEpisode = database.loadEpisode(lastId)
        }
        if (currentEpisode == null) {
            currentEpisode = homeEpisodes.firstOrNull()
        }
    }

    fun reload() {
        shows = database.loadShows()
        homeEpisodes = database.loadHomeEpisodes()
        queuedIds.clear()
        queuedIds.addAll(database.loadQueuedIds())
        downloadedIds.clear()
        downloadedIds.addAll(database.loadDownloadedIds())
        // 表示中の番組と再生中エピソードも新しい内容に合わせる
        currentShow = currentShow?.let { old -> shows.firstOrNull { it.id == old.id } ?: old }
        currentEpisode = currentEpisode?.let { old ->
            database.loadEpisode(old.id) ?: old
        }
    }

    val subscribedShows: List<Show> get() = shows.filter { it.subscribed }

    fun showById(id: String): Show? = shows.firstOrNull { it.id == id }

    fun episodesOf(show: Show): List<Episode> {
        val episodes = database.loadEpisodesOf(show.id)
        episodes.forEach { episode ->
            if (episode.inQueue) queuedIds.add(episode.id)
            if (episode.downloaded) downloadedIds.add(episode.id)
        }
        return episodes
    }

    fun priorityOf(show: Show): Priority =
        shows.firstOrNull { it.id == show.id }?.priority ?: show.priority

    fun setPriority(show: Show, priority: Priority) {
        database.setPriority(show.id, priority)
        reload()
    }

    fun setSubscribed(show: Show, subscribed: Boolean) {
        database.setSubscribed(show.id, subscribed)
        reload()
    }

    /**
     * キューへの出し入れ。
     * 停止位置はキューに存在する限り保持するので、
     * キューから外した（スキップした）ときは位置も忘れる。
     */
    fun toggleQueue(episode: Episode) {
        val now = !queuedIds.contains(episode.id)
        if (now) queuedIds.add(episode.id) else queuedIds.remove(episode.id)
        database.setInQueue(episode.id, now)
        if (!now) database.clearPosition(episode.id)
        reload()
    }

    fun toggleDownloaded(episode: Episode) {
        val now = !downloadedIds.contains(episode.id)
        if (now) downloadedIds.add(episode.id) else downloadedIds.remove(episode.id)
        database.setDownloaded(episode.id, now)
    }

    // ---- フィードの取得・更新（ポーリングはしない） ----

    /** 購読追加シート用：URLのフィードを取得して候補として返す。 */
    fun fetchCandidate(url: String, onResult: (ParsedFeed?, String?) -> Unit) {
        executor.execute {
            try {
                val feed = FeedFetcher.fetch(url)
                mainHandler.post { onResult(feed, null) }
            } catch (e: FeedFetcher.FeedFetchException) {
                mainHandler.post { onResult(null, e.message) }
            } catch (e: Exception) {
                mainHandler.post { onResult(null, "フィードを取得できませんでした") }
            }
        }
    }

    /** 候補を購読して保存する。 */
    fun subscribe(feed: ParsedFeed) {
        database.saveFeed(feed, subscribe = true)
        reload()
        if (currentEpisode == null) currentEpisode = homeEpisodes.firstOrNull()
    }

    /** 購読中の全フィードを再取得する（起動時と手動更新）。 */
    fun refreshAllFeeds(notify: Boolean) {
        val targets = subscribedShows
        if (targets.isEmpty() || refreshing) return
        refreshing = true
        executor.execute {
            var updated = 0
            var failed = 0
            for (show in targets) {
                try {
                    val feed = FeedFetcher.fetch(show.feedUrl)
                    database.saveFeed(feed, subscribe = false)
                    updated++
                } catch (e: Exception) {
                    failed++
                }
            }
            mainHandler.post {
                refreshing = false
                reload()
                if (currentEpisode == null) currentEpisode = homeEpisodes.firstOrNull()
                if (notify) {
                    onToast?.invoke(
                        when {
                            failed == 0 -> "フィードを更新しました（${updated}件）"
                            updated == 0 -> "フィードを更新できませんでした（接続を確認してください）"
                            else -> "フィードを更新しました（${updated}件、失敗${failed}件）"
                        }
                    )
                }
                onChanged?.invoke()
            }
        }
    }

    /** 1つの番組だけ再取得する（番組詳細のメニューから）。 */
    fun refreshFeed(show: Show) {
        if (refreshing) return
        refreshing = true
        executor.execute {
            val error = try {
                val feed = FeedFetcher.fetch(show.feedUrl)
                database.saveFeed(feed, subscribe = false)
                null
            } catch (e: FeedFetcher.FeedFetchException) {
                e.message
            } catch (e: Exception) {
                "フィードを更新できませんでした"
            }
            mainHandler.post {
                refreshing = false
                reload()
                onToast?.invoke(error ?: "「${show.title}」を更新しました")
                onChanged?.invoke()
            }
        }
    }

    // ---- 再生 ----

    val isPlaying: Boolean
        get() = if (source == Source.LIBRARY) libraryPlaying else player.isPlaying

    val isBuffering: Boolean
        get() = source == Source.EPISODE && player.isBuffering

    val positionSec: Int
        get() = when {
            source == Source.LIBRARY -> libraryPositionSec
            player.currentEpisode != null -> player.positionSec
            else -> currentEpisode?.positionSec ?: 0
        }

    val durationSec: Int
        get() = when {
            source == Source.LIBRARY -> SampleData.localFiles[libraryIndex].durationSec
            player.currentEpisode != null -> player.durationSec
            else -> currentEpisode?.durationSec ?: 0
        }

    val progress: Float
        get() = if (durationSec <= 0) 0f else positionSec.toFloat() / durationSec

    /** ミニプレイヤーを出すかどうか。 */
    val hasCurrent: Boolean
        get() = source == Source.LIBRARY || currentEpisode != null

    val currentTitle: String
        get() = if (source == Source.LIBRARY) {
            SampleData.localFiles[libraryIndex].name
        } else {
            currentEpisode?.title ?: ""
        }

    val currentShowName: String
        get() = if (source == Source.LIBRARY) {
            "端末内のMP3"
        } else {
            currentEpisode?.let { showById(it.showId)?.title } ?: ""
        }

    val currentArtShow: Show
        get() = if (source == Source.LIBRARY) {
            LIBRARY_ART
        } else {
            currentEpisode?.let { showById(it.showId) } ?: LIBRARY_ART
        }

    fun toggleEpisode(episode: Episode) {
        if (source == Source.EPISODE && player.isCurrent(episode)) {
            if (player.isPlaying) {
                player.pause()
                saveCurrentPosition()
            } else {
                player.resume()
            }
            return
        }
        saveCurrentPosition()
        source = Source.EPISODE
        libraryPlaying = false
        // 一覧の古い情報ではなく、保存済みの停止位置から再開する
        val fresh = database.loadEpisode(episode.id) ?: episode
        // 再生を始めたエピソードは自動でキューに入る（位置はキューにある限り保持）
        if (!queuedIds.contains(fresh.id)) {
            queuedIds.add(fresh.id)
            database.setInQueue(fresh.id, true)
        }
        currentEpisode = fresh
        prefs.edit().putString(KEY_LAST_EPISODE, fresh.id).apply()
        val start = if (fresh.playState == PlayState.PLAYED) 0 else fresh.positionSec
        player.play(fresh, start)
        reload()
    }

    fun toggleLibraryFile(index: Int) {
        if (source == Source.LIBRARY && libraryIndex == index) {
            libraryPlaying = !libraryPlaying
        } else {
            // エピソード再生中なら止めて位置を保存する（ライブラリは仮再生）
            if (player.isPlaying) player.pause()
            saveCurrentPosition()
            source = Source.LIBRARY
            libraryIndex = index
            libraryPositionSec = 0
            libraryPlaying = true
        }
    }

    fun togglePlayPause() {
        if (source == Source.LIBRARY) {
            libraryPlaying = !libraryPlaying
            onChanged?.invoke()
            return
        }
        val episode = currentEpisode ?: return
        if (player.isCurrent(episode)) {
            if (player.isPlaying) {
                player.pause()
                saveCurrentPosition()
            } else {
                player.resume()
            }
        } else {
            toggleEpisode(episode)
        }
    }

    fun seekTo(positionSec: Int) {
        if (source == Source.LIBRARY) {
            libraryPositionSec = positionSec.coerceIn(0, durationSec)
            return
        }
        player.seekTo(positionSec)
        saveCurrentPosition()
    }

    fun skipBy(deltaSec: Int) {
        if (source == Source.LIBRARY) {
            seekTo(libraryPositionSec + deltaSec)
            onChanged?.invoke()
            return
        }
        val episode = currentEpisode ?: return
        if (!player.isCurrent(episode)) {
            // 再起動直後など、まだ読み込んでいないエピソードは
            // 保存済みの停止位置を直接ずらす（次に再生したときその位置から始まる）。
            // 位置はキューにある限り保持するので、キューにも入れる。
            val duration = durationSec
            var target = positionSec + deltaSec
            if (duration > 0) target = minOf(target, duration)
            target = maxOf(0, target)
            if (!queuedIds.contains(episode.id)) {
                queuedIds.add(episode.id)
                database.setInQueue(episode.id, true)
            }
            val playState = if (target > 0) PlayState.IN_PROGRESS else PlayState.UNPLAYED
            database.savePlayback(episode.id, target, playState, duration)
            reload()
            onChanged?.invoke()
            return
        }
        player.skipBy(deltaSec)
        saveCurrentPosition()
    }

    fun cycleSpeed() {
        speedIndex = (speedIndex + 1) % speeds.size
        player.setSpeed(speeds[speedIndex])
        prefs.edit().putInt(KEY_SPEED_INDEX, speedIndex).apply()
    }

    fun isCurrentEpisode(episode: Episode): Boolean =
        source == Source.EPISODE && currentEpisode?.id == episode.id

    fun isLibraryCurrent(index: Int): Boolean =
        source == Source.LIBRARY && libraryIndex == index

    /** ライブラリで位置だけ示す行（案B）。再生中は案Aになるため含めない。 */
    fun isLibraryPositionOnly(index: Int): Boolean =
        libraryIndex == index && !(source == Source.LIBRARY && libraryPlaying)

    /**
     * 再生位置を保存する（定期保存・一時停止・画面を離れるとき）。
     * 位置はエピソードごとに保存し、キューに存在する限り保持する。
     * キューから外されたエピソードの位置は保存しない（忘れたままにする）。
     */
    fun saveCurrentPosition() {
        val episode = player.currentEpisode ?: return
        val position = player.positionSec
        val duration = player.durationSec
        if (duration > 0 && position >= duration - 2) {
            database.markPlayed(episode.id, duration)
            reload()
            return
        }
        if (!queuedIds.contains(episode.id)) return
        val state = if (position > 0) PlayState.IN_PROGRESS else PlayState.UNPLAYED
        database.savePlayback(episode.id, position, state, duration)
        // 一覧の「残り○分」などに反映するため読み直す
        reload()
    }

    // ---- PlayerController.Listener ----

    override fun onPlayerStateChanged() {
        onChanged?.invoke()
    }

    override fun onPlayerCompleted(episode: Episode) {
        // 最後まで再生したら再生済み。位置は消えてキューからも外れる
        database.markPlayed(episode.id, player.durationSec)
        reload()
    }

    override fun onPlayerError(episode: Episode, message: String) {
        saveCurrentPosition()
        onToast?.invoke(message)
    }

    companion object {
        private const val KEY_LAST_EPISODE = "last_episode_id"
        private const val KEY_SPEED_INDEX = "speed_index"

        private val LIBRARY_ART = Show(
            id = "library",
            feedUrl = "",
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
