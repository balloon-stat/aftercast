package com.balloonstat.aftercast.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.balloonstat.aftercast.data.Database
import com.balloonstat.aftercast.data.FeedFetcher
import com.balloonstat.aftercast.data.SampleData
import com.balloonstat.aftercast.home.HomeFilter
import com.balloonstat.aftercast.home.homeFilterFromSaved
import com.balloonstat.aftercast.home.toggledHomeFilter
import com.balloonstat.aftercast.model.Episode
import com.balloonstat.aftercast.model.ParsedFeed
import com.balloonstat.aftercast.model.PlayState
import com.balloonstat.aftercast.model.Priority
import com.balloonstat.aftercast.model.Show
import com.balloonstat.aftercast.player.PlayerController
import com.balloonstat.aftercast.queue.FeedSaveMode
import com.balloonstat.aftercast.queue.LeaveAction
import com.balloonstat.aftercast.queue.QueueItem
import com.balloonstat.aftercast.queue.SaveAction
import com.balloonstat.aftercast.queue.leaveAction
import com.balloonstat.aftercast.queue.playStateForPosition
import com.balloonstat.aftercast.queue.prePlayStateOf
import com.balloonstat.aftercast.queue.saveAction
import com.balloonstat.aftercast.queue.waitingQueue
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
 * 待ちの順序は優先度つきキュー（queue/QueuePolicy.kt）で決め、
 * 最後まで再生したら待ちの先頭へ自動で進む。
 * 手動で選んだ再生は優先度より優先し、終わったら待ちの先頭に戻る。
 * 再生を始めてもキューには入れない。停止位置は再生待機中
 * （キューに入っている間）と、現在のエピソードである間だけ保持し、
 * キューに入っていないものから離れたら再生前の状態に戻す。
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

    /**
     * 番組詳細で表示するエピソード件数。最初は20件で、
     * 一覧末尾の「もっと見る」で50件ずつ増える（20→70→120…）。
     * 番組詳細を開き直すと20件に戻る（MainActivity.openShow）。
     */
    var showVisibleCount: Int = SHOW_INITIAL_COUNT
        private set

    var addSheetOpen: Boolean = false
    var queueSheetOpen: Boolean = false

    /** エピソード詳細モーダルで表示中のエピソードid（nullは閉じている）。 */
    var detailEpisodeId: String? = null

    // 購読番組とエピソード（実データ）
    var shows: List<Show> = emptyList()
        private set
    var homeEpisodes: List<Episode> = emptyList()
        private set

    /**
     * ホームの絞り込み（nullは全件表示）。
     * メニューでオン／オフを切り替え、タブ移動・再起動後も保持する。
     */
    var homeFilter: HomeFilter? = null
        private set

    // エピソードのキュー／ダウンロード状態（DBと同期する）
    val queuedIds: MutableSet<String> = mutableSetOf()
    val downloadedIds: MutableSet<String> = mutableSetOf()

    // 再生状態
    var source: Source = Source.EPISODE
    var currentEpisode: Episode? = null
        private set

    /**
     * 現在のエピソードの「再生前の状態」（未再生か再生済みか）。
     * キューに入っていないものから別のものへ移るとき、この状態に戻す。
     * 再起動をまたいでも戻せるよう、対象のエピソードidと一緒に保存する。
     * まだ再生していない（ミニプレイヤーの初期表示だけの）場合は null。
     */
    private var sessionEpisodeId: String? = null
    private var sessionPrePlayState: PlayState? = null

    /**
     * 再生中にキューから外して位置を忘れることにした場合に true。
     * その間は位置を保存し直さない（キューへ入れ直すか、別の再生を始めると戻る）。
     */
    private var positionForgotten: Boolean = false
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
        // 旧「再生済みを除く」の保存状態は「新着」として引き継ぎ、保存名も新しいものに直す
        homeFilter = homeFilterFromSaved(prefs.getString(KEY_HOME_FILTER, null))
        if (homeFilter != null &&
            prefs.getString(KEY_HOME_FILTER, null) != homeFilter?.name
        ) {
            prefs.edit().putString(KEY_HOME_FILTER, homeFilter?.name).apply()
        }
        player.setSpeed(speeds[speedIndex])
        reload()
        // 前回聞いていたエピソードをミニプレイヤーに出す。
        // キューに入っていなくても、保存済みの位置から再開できる。
        val lastId = prefs.getString(KEY_LAST_EPISODE, null)
        if (lastId != null) {
            currentEpisode = database.loadEpisode(lastId)
        }
        val restored = currentEpisode
        if (restored != null && restored.id == lastId) {
            // 再生前の状態も復元する（無ければ現在の状態から決める。
            // 旧版からの移行でも、離れたときに再生前の状態へ戻せるように）
            val savedPre = if (prefs.getString(KEY_SESSION_EPISODE, null) == restored.id) {
                prefs.getString(KEY_SESSION_PRE_STATE, null)
                    ?.let { name -> runCatching { PlayState.valueOf(name) }.getOrNull() }
            } else null
            beginSession(restored.id, savedPre ?: prePlayStateOf(restored.playState))
        }
        if (currentEpisode == null) {
            currentEpisode = database.loadHomeEpisodes(null, 1).firstOrNull()
        }
    }

    /** 現在のエピソードの再生前状態を覚える（再起動後も使えるよう保存する）。 */
    private fun beginSession(episodeId: String, prePlayState: PlayState) {
        sessionEpisodeId = episodeId
        sessionPrePlayState = prePlayState
        prefs.edit()
            .putString(KEY_SESSION_EPISODE, episodeId)
            .putString(KEY_SESSION_PRE_STATE, prePlayState.name)
            .apply()
    }

    /** 再生前状態の覚えを消す（別のものへ移って現在のエピソードでなくなったとき）。 */
    private fun endSession() {
        sessionEpisodeId = null
        sessionPrePlayState = null
        positionForgotten = false
        prefs.edit()
            .remove(KEY_SESSION_EPISODE)
            .remove(KEY_SESSION_PRE_STATE)
            .apply()
    }

    /** そのエピソードが、再生前状態を覚えている現在のエピソードかどうか。 */
    private fun isSessionEpisode(episodeId: String): Boolean =
        sessionEpisodeId == episodeId && sessionPrePlayState != null

    fun reload() {
        shows = database.loadShows()
        homeEpisodes = database.loadHomeEpisodes(homeFilter)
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

    /** 番組詳細を開き直したときに、表示件数を最初の20件に戻す。 */
    fun resetShowVisibleCount() {
        showVisibleCount = SHOW_INITIAL_COUNT
    }

    /** 番組詳細の「もっと見る」で表示件数を50件増やす。 */
    fun showMoreEpisodes() {
        showVisibleCount += SHOW_PAGE_SIZE
    }

    /** 番組詳細のエピソード（新しい順、表示件数まで）。保存自体は全件ある。 */
    fun episodesOf(show: Show): List<Episode> {
        val episodes = database.loadEpisodesOf(show.id, showVisibleCount)
        episodes.forEach { episode ->
            if (episode.inQueue) queuedIds.add(episode.id)
            if (episode.downloaded) downloadedIds.add(episode.id)
        }
        return episodes
    }

    /** 番組詳細のエピソード総数（「もっと見る」の残り件数表示用）。 */
    fun episodeCountOf(show: Show): Int = database.countEpisodesOf(show.id)

    /** モーダル表示中のエピソード（DBから読み直した最新の状態）。 */
    fun detailEpisode(): Episode? =
        detailEpisodeId?.let { database.loadEpisode(it) }

    fun priorityOf(show: Show): Priority =
        shows.firstOrNull { it.id == show.id }?.priority ?: show.priority

    /**
     * 番組の優先順位を設定する。
     * 「最優先」は1つの番組だけに付けられ、別の番組を最優先にすると
     * 前の番組は「通常」に戻る（Database.setPriority）。
     */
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
     * 停止位置は再生待機中（キューに入っている間）保持するので、
     * キューから外した（スキップした）ときは位置も忘れる（新着でもなくなる）。
     * 再生済みをキューに入れた場合は未再生（位置0）に戻して待ちに入れる。
     * 現在のエピソードを再生中に入れた場合は、その後離れても位置を保持する。
     * 現在のエピソードを外した場合は位置を忘れ、その後離れたら未再生に戻る。
     */
    fun toggleQueue(episode: Episode) {
        val now = !queuedIds.contains(episode.id)
        if (now) {
            queuedIds.add(episode.id)
            database.enqueue(episode.id)
            if (isSessionEpisode(episode.id)) {
                // 位置を忘れる扱いをやめ、今の再生位置を保存して待機に戻れるようにする。
                // 最後まで聞き終わったもの（再生済み）は、入れた時点で未再生に戻っているので
                // 位置は保存しない（保存すると再生済みに逆戻りしてしまう）。
                positionForgotten = false
                val fresh = database.loadEpisode(episode.id)
                if (source == Source.EPISODE && player.isCurrent(episode) &&
                    fresh != null && fresh.playState != PlayState.PLAYED
                ) {
                    database.savePlayback(
                        episode.id,
                        player.positionSec,
                        playStateForPosition(player.positionSec),
                        player.durationSec
                    )
                }
            }
        } else {
            queuedIds.remove(episode.id)
            database.setInQueue(episode.id, false)
            database.clearPosition(episode.id)
            if (isSessionEpisode(episode.id)) {
                // 外した時点で位置を忘れる。その後離れたときは未再生に戻す
                beginSession(episode.id, PlayState.UNPLAYED)
                positionForgotten = true
            }
        }
        reload()
    }

    /** 待ち一覧（優先順位の高い順、同じ中ではキューに入れた順）。再生中のものも含む。 */
    fun waitingQueue(): List<QueueItem> =
        waitingQueue(database.loadQueueCandidates(), shows)

    /**
     * 再生済みにする（その他の操作メニューから）。
     * 再生中のものを再生済みにした場合は、最後まで聞いたときと同じく
     * 待ちの先頭へ進む（待ちが無ければ止まる）。
     */
    fun markPlayed(episode: Episode) {
        val isCurrent = player.isCurrent(episode) && source == Source.EPISODE
        database.markPlayed(
            episode.id,
            if (isCurrent) player.durationSec else episode.durationSec
        )
        if (source == Source.EPISODE && currentEpisode?.id == episode.id) {
            // 現在のものは、離れたときに再生済みのままにする
            beginSession(episode.id, PlayState.PLAYED)
        }
        reload()
        if (isCurrent && player.isPlaying) {
            advanceToNext()
        }
    }

    /**
     * 未再生に戻す（その他の操作メニューから）。位置を消す。
     * キューへの出し入れは変えない。再生中のものは最初から再生し直す。
     */
    fun markUnplayed(episode: Episode) {
        database.markUnplayed(episode.id)
        if (source == Source.EPISODE && currentEpisode?.id == episode.id) {
            // 現在のものは、離れたときに未再生に戻す（再生済みの再再生でも）
            beginSession(episode.id, PlayState.UNPLAYED)
        }
        if (player.isCurrent(episode) && source == Source.EPISODE) {
            player.seekTo(0)
        }
        reload()
    }

    /**
     * ホームの絞り込みを切り替える（メニューから）。
     * 別の項目を選ぶとそちらだけがオンになり、オンの項目をもう一度選ぶと解除する。
     * 状態は保存し、タブ移動・再起動後も保持する。
     */
    fun toggleHomeFilter(selected: HomeFilter) {
        homeFilter = toggledHomeFilter(homeFilter, selected)
        saveHomeFilter()
        reload()
    }

    /** ホームの絞り込みを解除する（絞り込み中のタイトル左の戻るボタンから）。 */
    fun clearHomeFilter() {
        if (homeFilter == null) return
        homeFilter = null
        saveHomeFilter()
        reload()
    }

    private fun saveHomeFilter() {
        prefs.edit().apply {
            if (homeFilter == null) remove(KEY_HOME_FILTER)
            else putString(KEY_HOME_FILTER, homeFilter?.name)
        }.apply()
    }

    /**
     * 「すべて再生済みにする」の対象件数。
     * 購読中番組のエピソードで、再生済みでなく、キューに入っておらず、
     * 現在のエピソードでもないもの（絞り込みや表示上限には関係なく全件）。
     */
    fun markAllPlayedTargetCount(): Int =
        database.countMarkAllPlayedTargets(currentEpisodeIdForMarkAll())

    /**
     * キューに入っているものを除くすべてを再生済みにする。
     * キューに入っているものと現在の（再生中の）エピソードは対象外で変わらない。
     * 対象は位置と新着フラグが消える。SQLでまとめて更新し、対象件数を返す。
     */
    fun markAllPlayedExceptQueued(): Int {
        val done = database.markAllPlayedExceptQueued(currentEpisodeIdForMarkAll())
        if (done > 0) reload()
        return done
    }

    /** 「すべて再生済みにする」で除く現在のエピソードid（ライブラリ再生中は無し）。 */
    private fun currentEpisodeIdForMarkAll(): String? =
        if (source == Source.EPISODE) currentEpisode?.id else null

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

    /**
     * 候補を購読して保存する。
     * 初回購読では待ちに入れず、再購読では既存状態を変えない。
     */
    fun subscribe(feed: ParsedFeed): FeedSaveMode {
        val result = database.saveFeed(feed, subscribe = true)
        reload()
        if (currentEpisode == null) currentEpisode = database.loadHomeEpisodes(null, 1).firstOrNull()
        return result.mode
    }

    /** 購読中の全フィードを再取得する（起動時と手動更新）。 */
    fun refreshAllFeeds(notify: Boolean) {
        val targets = subscribedShows
        if (targets.isEmpty() || refreshing) return
        refreshing = true
        executor.execute {
            var updated = 0
            var failed = 0
            var newQueued = 0
            for (show in targets) {
                try {
                    val feed = FeedFetcher.fetch(show.feedUrl)
                    // 購読中の更新で見つかった新着は自動で待ちに入る
                    newQueued += database.saveFeed(feed, subscribe = false).newQueuedCount
                    updated++
                } catch (e: Exception) {
                    failed++
                }
            }
            mainHandler.post {
                refreshing = false
                reload()
                if (currentEpisode == null) currentEpisode = database.loadHomeEpisodes(null, 1).firstOrNull()
                if (notify) {
                    val base = when {
                        failed == 0 -> "フィードを更新しました（${updated}件）"
                        updated == 0 -> "フィードを更新できませんでした（接続を確認してください）"
                        else -> "フィードを更新しました（${updated}件、失敗${failed}件）"
                    }
                    onToast?.invoke(
                        if (newQueued > 0) "$base。新着${newQueued}件をキューに入れました"
                        else base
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
            var newQueued = 0
            val error = try {
                val feed = FeedFetcher.fetch(show.feedUrl)
                newQueued = database.saveFeed(feed, subscribe = false).newQueuedCount
                null
            } catch (e: FeedFetcher.FeedFetchException) {
                e.message
            } catch (e: Exception) {
                "フィードを更新できませんでした"
            }
            mainHandler.post {
                refreshing = false
                reload()
                onToast?.invoke(
                    error ?: if (newQueued > 0) {
                        "「${show.title}」を更新しました。新着${newQueued}件をキューに入れました"
                    } else {
                        "「${show.title}」を更新しました"
                    }
                )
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

    /**
     * エピソード行の再生／一時停止。
     * 別のエピソードを選んだ場合は手動再生として優先度より優先し、
     * 終わったら待ちの先頭に戻る（onPlayerCompleted）。
     */
    fun toggleEpisode(episode: Episode) {
        if (source == Source.EPISODE && player.isCurrent(episode)) {
            val fresh = database.loadEpisode(episode.id) ?: episode
            when {
                player.isPlaying -> {
                    player.pause()
                    saveCurrentPosition()
                }
                // 最後まで聞いたもの（再生済み）は最初から再生し直す
                fresh.playState == PlayState.PLAYED -> startEpisode(fresh, savePrevious = false)
                else -> player.resume()
            }
            return
        }
        startEpisode(episode, savePrevious = true)
    }

    /**
     * 現在のエピソードから別のものへ移るときの後始末。
     * キューに入っているものは停止位置を保存して待機に戻し、
     * 入っていないものは位置を忘れて再生前の状態
     * （未再生だったものは未再生、再生済みだったものは再生済み）に戻す。
     * まだ再生していない初期表示のものでは何もしない。
     */
    private fun leaveCurrentEpisode() {
        val episode = currentEpisode ?: return
        val prePlayState = sessionPrePlayState ?: return
        if (sessionEpisodeId != episode.id) return
        when (leaveAction(queuedIds.contains(episode.id), prePlayState)) {
            LeaveAction.KEEP_POSITION -> saveCurrentPosition()
            LeaveAction.REVERT_TO_UNPLAYED ->
                database.savePlayback(episode.id, 0, PlayState.UNPLAYED, 0)
            LeaveAction.REVERT_TO_PLAYED ->
                database.savePlayback(episode.id, 0, PlayState.PLAYED, 0)
        }
        endSession()
        reload()
    }

    /**
     * エピソードの再生を始める（手動選択と、待ちの先頭への自動進行で共通）。
     * 再生を始めてもキューには入れない（新着でなくなるだけ）。
     * 再生済みだったものは最初から再生し、途中で離れたら再生済みに戻る。
     * 現在のエピソードである間は位置を保存するので、再起動後もその位置から再開できる。
     */
    private fun startEpisode(episode: Episode, savePrevious: Boolean) {
        val previous = currentEpisode
        if (savePrevious && previous != null && previous.id != episode.id) {
            leaveCurrentEpisode()
        }
        source = Source.EPISODE
        libraryPlaying = false
        // 一覧の古い情報ではなく、保存済みの停止位置から再開する
        val fresh = database.loadEpisode(episode.id) ?: episode
        // 再生前の状態を覚える。同じエピソードの再開（再起動後など）では
        // 覚えている再生前状態をそのまま引き継ぐ
        val prePlayState = if (previous?.id == fresh.id && isSessionEpisode(fresh.id)) {
            sessionPrePlayState ?: prePlayStateOf(fresh.playState)
        } else {
            prePlayStateOf(fresh.playState)
        }
        beginSession(fresh.id, prePlayState)
        positionForgotten = false
        if (fresh.playState == PlayState.PLAYED) {
            database.markUnplayed(fresh.id)
        }
        database.clearNew(fresh.id)
        currentEpisode = database.loadEpisode(fresh.id) ?: fresh
        prefs.edit().putString(KEY_LAST_EPISODE, fresh.id).apply()
        val start = if (fresh.playState == PlayState.PLAYED) 0 else fresh.positionSec
        player.play(currentEpisode ?: fresh, start)
        reload()
    }

    /**
     * 待ちの先頭を再生する。待ちが無ければ止まる
     * （ライブラリ再生は第4段階。終わったエピソードはミニプレイヤーに残る）。
     */
    private fun advanceToNext() {
        val next = waitingQueue().firstOrNull()?.episode
        if (next == null) {
            if (player.isPlaying) player.pause()
            reload()
            onChanged?.invoke()
            return
        }
        startEpisode(next, savePrevious = false)
    }

    fun toggleLibraryFile(index: Int) {
        if (source == Source.LIBRARY && libraryIndex == index) {
            libraryPlaying = !libraryPlaying
        } else {
            // エピソード再生中なら止める（ライブラリは仮再生）。
            // 別のものへ移る扱いなので、キューに入っていないエピソードは
            // 位置を忘れて再生前の状態に戻り、入っているものは位置を保持する
            if (player.isPlaying) player.pause()
            leaveCurrentEpisode()
            source = Source.LIBRARY
            libraryIndex = index
            libraryPositionSec = 0
            libraryPlaying = true
        }
        // ライブラリ再生はPlayerControllerを通らないため、ここで通知する
        // （エピソードを止めた場合の通知と重なっても、画面更新は1回にまとまる）
        onChanged?.invoke()
    }

    fun togglePlayPause() {
        if (source == Source.LIBRARY) {
            libraryPlaying = !libraryPlaying
            onChanged?.invoke()
            return
        }
        val episode = currentEpisode ?: return
        toggleEpisode(episode)
    }

    fun seekTo(positionSec: Int) {
        if (source == Source.LIBRARY) {
            libraryPositionSec = positionSec.coerceIn(0, durationSec)
            return
        }
        val episode = currentEpisode ?: return
        if (!player.isCurrent(episode)) {
            moveUnloadedCurrentTo(positionSec)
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
            // 保存済みの停止位置を直接ずらす（次に再生したときその位置から始まる）
            moveUnloadedCurrentTo(positionSec + deltaSec)
            return
        }
        player.skipBy(deltaSec)
        saveCurrentPosition()
    }

    /**
     * まだ読み込んでいない現在のエピソードの位置をずらす。
     * キューには入れず、ずらした位置を再開用に保持する。
     * 別のものへ移ったときは、再生前の状態に戻る（leaveCurrentEpisode）。
     */
    private fun moveUnloadedCurrentTo(targetSec: Int) {
        val episode = currentEpisode ?: return
        val duration = durationSec
        var target = targetSec
        if (duration > 0) target = minOf(target, duration)
        target = maxOf(0, target)
        if (!isSessionEpisode(episode.id)) {
            val fresh = database.loadEpisode(episode.id) ?: episode
            beginSession(episode.id, prePlayStateOf(fresh.playState))
        }
        positionForgotten = false
        database.savePlayback(episode.id, target, playStateForPosition(target), duration)
        // 再起動後もこのエピソードがミニプレイヤーに出て、ずらした位置から再開できるように
        prefs.edit().putString(KEY_LAST_EPISODE, episode.id).apply()
        reload()
        onChanged?.invoke()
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
     * キューに入っていなくても、現在のエピソードである間は保存する
     * （再起動後もその位置から再開できるように）。
     * 別のものへ移った後や、再生中にキューから外して位置を忘れることにした
     * 場合は保存し直さない。
     */
    fun saveCurrentPosition() {
        val episode = player.currentEpisode ?: return
        val position = player.positionSec
        val duration = player.durationSec
        when (saveAction(
            sourceIsEpisode = source == Source.EPISODE,
            isSessionEpisode = isSessionEpisode(episode.id),
            positionForgotten = positionForgotten,
            nearEnd = duration > 0 && position >= duration - 2
        )) {
            SaveAction.NONE -> return
            SaveAction.MARK_PLAYED -> {
                database.markPlayed(episode.id, duration)
                beginSession(episode.id, PlayState.PLAYED)
            }
            SaveAction.SAVE_POSITION -> database.savePlayback(
                episode.id, position, playStateForPosition(position), duration
            )
        }
        // 一覧の「残り○分」などに反映するため読み直す
        reload()
    }

    // ---- PlayerController.Listener ----

    override fun onPlayerStateChanged() {
        onChanged?.invoke()
    }

    override fun onPlayerCompleted(episode: Episode) {
        // 最後まで再生したら再生済み。位置は消えてキューからも外れる。
        // 続けて待ちの先頭を自動で再生する（手動再生の後も同じ）。
        // 待ちが無ければ止まる（ライブラリ再生は第4段階）。
        database.markPlayed(episode.id, player.durationSec)
        if (isSessionEpisode(episode.id)) {
            // 待ちが無くて止まった場合も、離れたら再生済みのままにする
            beginSession(episode.id, PlayState.PLAYED)
        }
        reload()
        advanceToNext()
    }

    override fun onPlayerError(episode: Episode, message: String) {
        saveCurrentPosition()
        onToast?.invoke(message)
    }

    companion object {
        /** 番組詳細のエピソード表示件数（最初は20件、「もっと見る」1回分は50件）。 */
        private const val SHOW_INITIAL_COUNT = 20
        private const val SHOW_PAGE_SIZE = 50

        private const val KEY_LAST_EPISODE = "last_episode_id"
        private const val KEY_SESSION_EPISODE = "session_episode_id"
        private const val KEY_SESSION_PRE_STATE = "session_pre_play_state"
        private const val KEY_SPEED_INDEX = "speed_index"
        private const val KEY_HOME_FILTER = "home_filter"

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
