package com.balloonstat.aftercast.ui

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.balloonstat.aftercast.data.Database
import com.balloonstat.aftercast.data.FeedFetcher
import com.balloonstat.aftercast.home.HomeFilter
import com.balloonstat.aftercast.home.homeFilterFromSaved
import com.balloonstat.aftercast.home.toggledHomeFilter
import com.balloonstat.aftercast.library.LibraryFolder
import com.balloonstat.aftercast.library.NextPlayback
import com.balloonstat.aftercast.library.libraryIndexOf
import com.balloonstat.aftercast.library.nextAfterEpisode
import com.balloonstat.aftercast.library.nextAfterLibraryFile
import com.balloonstat.aftercast.library.nextLibraryFile
import com.balloonstat.aftercast.library.nextOnLibraryResume
import com.balloonstat.aftercast.model.Episode
import com.balloonstat.aftercast.model.LibraryFile
import com.balloonstat.aftercast.model.ParsedFeed
import com.balloonstat.aftercast.model.PlayState
import com.balloonstat.aftercast.model.Priority
import com.balloonstat.aftercast.model.Show
import com.balloonstat.aftercast.playback.AutoPlayTarget
import com.balloonstat.aftercast.playback.PlaybackService
import com.balloonstat.aftercast.playback.autoPlayTarget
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

/** 今どちらを再生しているか（ポッドキャストのエピソードか、ライブラリのファイルか）。 */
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
 * ライブラリ（選んだフォルダ直下のMP3・m4a）は一番下の優先順位で、
 * ポッドキャストの待ちがなくなったら停止位置から再生し、上から順にループする。
 * ライブラリ再生中に新着が来ても今のファイルは最後まで再生し、
 * 一時停止中に来た場合は再開時に新着を先に再生する。
 * バックグラウンド再生・通知・メディアセッションは playback/PlaybackService が担い、
 * この状態はアプリのプロセス内で1つだけ共有する（AppState.get）。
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

    /** 再生状態が変わったときに通知・メディアセッションを合わせるための通知（PlaybackServiceが設定する）。 */
    var onPlaybackChanged: (() -> Unit)? = null

    /** 画面側と再生側の両方へ状態変化を知らせる。 */
    private fun notifyChanged() {
        onChanged?.invoke()
        onPlaybackChanged?.invoke()
    }

    /**
     * 戻る操作で画面を閉じた時刻（epochミリ秒）。
     * 直後にタスクが消えた場合は画面を閉じただけとみなし、再生を止めない
     * （playback/PlaybackPolicy.kt の shouldStopOnTaskRemoved）。
     */
    var lastNormalFinishAtMs: Long = 0L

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

    // ライブラリ（選んだフォルダ直下のMP3・m4a）
    /** 選んだフォルダ（Storage Access FrameworkのツリーURI）。未選択は null。 */
    var libraryFolderUri: String? = null
        private set
    var libraryFolderName: String? = null
        private set
    /** フォルダ直下の対象ファイル（ファイル名の自然順）。 */
    var libraryFiles: List<LibraryFile> = emptyList()
        private set
    /** フォルダが消えた・許可が失われた等で読めないとき true。 */
    var libraryFolderUnreadable: Boolean = false
        private set
    /** ライブラリの現在位置のファイル（案Bの表示対象。再生中は案A）。 */
    var libraryCurrentFile: LibraryFile? = null
        private set
    private var libraryPositionSec: Int = 0
    private var libraryDurationSec: Int = 0

    /**
     * ライブラリを一時停止中に新着が来たため、再開時に待ちの先頭を
     * 先に再生すること。再起動をまたいでも効くよう保存する。
     */
    private var libraryYieldToQueue: Boolean = false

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
        // ライブラリのフォルダ・現在位置を復元する
        libraryFolderUri = prefs.getString(KEY_LIBRARY_FOLDER_URI, null)
        libraryFolderName = prefs.getString(KEY_LIBRARY_FOLDER_NAME, null)
        val savedLibraryUri = prefs.getString(KEY_LIBRARY_CURRENT_URI, null)
        val savedLibraryName = prefs.getString(KEY_LIBRARY_CURRENT_NAME, null)
        if (savedLibraryUri != null && savedLibraryName != null) {
            libraryCurrentFile = LibraryFile(savedLibraryName, savedLibraryUri)
        }
        libraryPositionSec = prefs.getInt(KEY_LIBRARY_POSITION_SEC, 0)
        libraryDurationSec = prefs.getInt(KEY_LIBRARY_DURATION_SEC, 0)
        libraryYieldToQueue = prefs.getBoolean(KEY_LIBRARY_YIELD_TO_QUEUE, false)
        refreshLibraryFiles()

        if (currentEpisode == null) {
            currentEpisode = database.loadHomeEpisodes(null, 1).firstOrNull()
        }
        // 前回ライブラリを聞いていた場合は、ミニプレイヤーにそのファイルと
        // 停止位置を出す（再開はその位置から）。
        val lastWasLibrary = prefs.getString(KEY_LAST_SOURCE, null) == Source.LIBRARY.name
        if ((lastWasLibrary || currentEpisode == null) && libraryCurrentFile != null) {
            source = Source.LIBRARY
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

    // ---- ライブラリのフォルダ ----

    /**
     * フォルダを選んだとき（MainActivityのフォルダ選択から）。
     * アクセス許可はMainActivityが保持済みで、ここではURIを保存して一覧を読む。
     * 別のフォルダに変えた場合は、ライブラリ再生を止めて現在位置を最初に戻す。
     */
    fun setLibraryFolder(uri: Uri) {
        val uriString = uri.toString()
        if (uriString != libraryFolderUri) {
            if (source == Source.LIBRARY) {
                player.stop()
                source = if (currentEpisode != null) Source.EPISODE else Source.LIBRARY
            }
            libraryCurrentFile = null
            libraryPositionSec = 0
            libraryDurationSec = 0
            setLibraryYieldToQueue(false)
        }
        libraryFolderUri = uriString
        prefs.edit().putString(KEY_LIBRARY_FOLDER_URI, uriString).apply()
        refreshLibraryFiles()
        if (currentEpisode == null && libraryCurrentFile != null) {
            source = Source.LIBRARY
        }
        onToast?.invoke(
            if (libraryFolderUnreadable) {
                "フォルダを開けませんでした"
            } else {
                "フォルダを選びました（${libraryFiles.size}件）"
            }
        )
        notifyChanged()
    }

    /**
     * フォルダ直下のファイル一覧を読み直す（ポーリングはしない。
     * 起動時、ライブラリタブを開いたとき、フォルダ選択時、
     * ライブラリのファイルが終わったとき等に呼ぶ）。
     * ファイルの増減はここで一覧と現在位置に反映する。
     * 現在位置のファイルが消えていた場合は、再生中でなければ
     * 最初のファイル・位置0に戻す（再生中のものはそのまま再生を続ける）。
     * フォルダ自体が読めない場合は、保存済みの現在位置を消さずに
     * 「開けない」状態にする（選び直せば戻れる）。
     */
    fun refreshLibraryFiles() {
        val folderUri = libraryFolderUri
        if (folderUri == null) {
            libraryFiles = emptyList()
            libraryFolderUnreadable = false
            return
        }
        val listing = try {
            LibraryFolder.list(appContext, Uri.parse(folderUri))
        } catch (e: Exception) {
            libraryFiles = emptyList()
            libraryFolderUnreadable = true
            return
        }
        libraryFolderUnreadable = false
        libraryFiles = listing.files
        if (listing.folderName != null) {
            libraryFolderName = listing.folderName
            prefs.edit().putString(KEY_LIBRARY_FOLDER_NAME, listing.folderName).apply()
        }
        val current = libraryCurrentFile
        when {
            current == null -> {
                if (libraryFiles.isNotEmpty()) {
                    setLibraryCurrent(libraryFiles.first(), 0, 0)
                }
            }
            libraryIndexOf(libraryFiles, current.uri) >= 0 -> {
                // 名前が変わっていた場合に備えて一覧側の情報に合わせる
                libraryCurrentFile = libraryFiles.first { it.uri == current.uri }
            }
            player.isCurrentLibrary(current) -> {
                // 再生中（または一時停止中）に消えたファイルは、そのまま続ける。
                // 終わったときに次のファイル（無ければ最初）へ進む
            }
            else -> {
                // 現在位置のファイルが消えていたら、最初からにし直す
                val first = libraryFiles.firstOrNull()
                if (first != null) {
                    setLibraryCurrent(first, 0, 0)
                } else {
                    libraryCurrentFile = null
                    libraryPositionSec = 0
                    libraryDurationSec = 0
                    saveLibraryState()
                }
            }
        }
    }

    /** ライブラリの現在位置（ファイルと位置）を設定して保存する。 */
    private fun setLibraryCurrent(file: LibraryFile, positionSec: Int, durationSec: Int) {
        libraryCurrentFile = file
        libraryPositionSec = positionSec
        libraryDurationSec = durationSec
        saveLibraryState()
    }

    private fun saveLibraryState() {
        prefs.edit().apply {
            val file = libraryCurrentFile
            if (file == null) {
                remove(KEY_LIBRARY_CURRENT_URI)
                remove(KEY_LIBRARY_CURRENT_NAME)
            } else {
                putString(KEY_LIBRARY_CURRENT_URI, file.uri)
                putString(KEY_LIBRARY_CURRENT_NAME, file.name)
            }
            putInt(KEY_LIBRARY_POSITION_SEC, libraryPositionSec)
            putInt(KEY_LIBRARY_DURATION_SEC, libraryDurationSec)
        }.apply()
    }

    private fun setLibraryYieldToQueue(value: Boolean) {
        libraryYieldToQueue = value
        prefs.edit().putBoolean(KEY_LIBRARY_YIELD_TO_QUEUE, value).apply()
    }

    /**
     * フィード更新で新着が待ちに入ったときの扱い。
     * ライブラリ再生中は今のファイルを最後まで再生する（何もしない）。
     * ライブラリを一時停止中なら、再開時に新着を先に再生するよう覚える。
     */
    private fun onNewEpisodesQueued(newQueued: Int) {
        if (newQueued > 0 && source == Source.LIBRARY && !player.isPlaying) {
            setLibraryYieldToQueue(true)
        }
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

    // 購読リンク・共有からの読み込みの世代。短時間に複数受け取った場合は
    // 最後のものだけを画面へ反映する（先のものの保存自体は行われる）。
    private var linkLoadSeq: Int = 0

    /**
     * 購読リンクや共有で受け取ったRSSのURLのフィードを取得して保存し、
     * 番組詳細を開ける状態にする（第6段階）。
     * 自動では購読しない。未購読の番組は未購読のまま保存し、
     * 番組詳細の購読ボタンで購読できるようにする。
     * 購読済みの番組は通常のフィード更新と同じ扱いで、
     * 新しく見つかったエピソードは新着として待ちに入る。
     * 再生には触れないので、再生中に受け取っても再生は止まらない。
     * @param onResult 番組（失敗時は null）、既に購読中だったか、失敗理由
     */
    fun loadShowFromFeedUrl(
        rawUrl: String,
        onResult: (show: Show?, alreadySubscribed: Boolean, error: String?) -> Unit
    ) {
        val seq = ++linkLoadSeq
        executor.execute {
            val feed = try {
                FeedFetcher.fetch(rawUrl)
            } catch (e: FeedFetcher.FeedFetchException) {
                mainHandler.post {
                    if (seq == linkLoadSeq) onResult(null, false, e.message)
                }
                return@execute
            } catch (e: Exception) {
                mainHandler.post {
                    if (seq == linkLoadSeq) {
                        onResult(null, false, "フィードを取得できませんでした")
                    }
                }
                return@execute
            }
            mainHandler.post {
                if (seq != linkLoadSeq) return@post
                val alreadySubscribed =
                    shows.firstOrNull { it.id == feed.show.id }?.subscribed == true
                // 未購読のまま保存する。既存の番組では購読状態がそのまま残る
                // （Database.saveFeed）。購読した時点では待ちに入れない仕様も
                // そのまま（未購読の新規エピソードは待ちに入らない）。
                val result = database.saveFeed(
                    feed.copy(show = feed.show.copy(subscribed = false)),
                    subscribe = false
                )
                reload()
                onNewEpisodesQueued(result.newQueuedCount)
                if (currentEpisode == null) {
                    currentEpisode = database.loadHomeEpisodes(null, 1).firstOrNull()
                }
                onResult(showById(feed.show.id), alreadySubscribed, null)
            }
        }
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
                onNewEpisodesQueued(newQueued)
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
                notifyChanged()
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
                onNewEpisodesQueued(newQueued)
                onToast?.invoke(
                    error ?: if (newQueued > 0) {
                        "「${show.title}」を更新しました。新着${newQueued}件をキューに入れました"
                    } else {
                        "「${show.title}」を更新しました"
                    }
                )
                notifyChanged()
            }
        }
    }

    // ---- 再生 ----

    val isPlaying: Boolean
        get() = player.isPlaying

    val isBuffering: Boolean
        get() = player.isBuffering

    val positionSec: Int
        get() = when {
            source == Source.LIBRARY ->
                if (player.currentLibraryFile != null) player.positionSec
                else libraryPositionSec
            player.currentEpisode != null -> player.positionSec
            else -> currentEpisode?.positionSec ?: 0
        }

    val durationSec: Int
        get() = when {
            source == Source.LIBRARY ->
                if (player.currentLibraryFile != null) player.durationSec
                else libraryDurationSec
            player.currentEpisode != null -> player.durationSec
            else -> currentEpisode?.durationSec ?: 0
        }

    val progress: Float
        get() = if (durationSec <= 0) 0f else positionSec.toFloat() / durationSec

    /** ミニプレイヤーを出すかどうか。 */
    val hasCurrent: Boolean
        get() = if (source == Source.LIBRARY) {
            libraryCurrentFile != null
        } else {
            currentEpisode != null
        }

    val currentTitle: String
        get() = if (source == Source.LIBRARY) {
            libraryCurrentFile?.name ?: ""
        } else {
            currentEpisode?.title ?: ""
        }

    val currentShowName: String
        get() = if (source == Source.LIBRARY) {
            libraryFolderName ?: "ライブラリ"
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
        if (source == Source.LIBRARY) {
            // ライブラリの停止位置を保存してから切り替える
            // （終わったファイルから進む場合は、現在位置が次のファイルに
            // 移っているため保存し直さない。saveLibraryPosition側で判定する）
            saveLibraryPosition()
            setLibraryYieldToQueue(false)
        }
        if (savePrevious && previous != null && previous.id != episode.id) {
            leaveCurrentEpisode()
        }
        source = Source.EPISODE
        prefs.edit().putString(KEY_LAST_SOURCE, Source.EPISODE.name).apply()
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
     * エピソードが終わったあとに再生するものへ進む。
     * 待ちがあればその先頭、無ければライブラリの停止位置から再生する。
     * どちらも無ければ止まる（終わったエピソードはミニプレイヤーに残る）。
     */
    private fun advanceToNext() {
        // ライブラリのファイルの増減を反映してから判定する
        refreshLibraryFiles()
        val next = waitingQueue().firstOrNull()?.episode
        when (nextAfterEpisode(
            waitingCount = if (next != null) 1 else 0,
            libraryFileCount = libraryFiles.size
        )) {
            NextPlayback.EPISODE -> startEpisode(next!!, savePrevious = false)
            NextPlayback.LIBRARY -> {
                val file = libraryCurrentFile ?: libraryFiles.firstOrNull()
                if (file != null) {
                    startLibrary(
                        file,
                        if (file.uri == libraryCurrentFile?.uri) libraryPositionSec else 0,
                        leaveEpisode = false
                    )
                } else {
                    stopAndStay()
                }
            }
            NextPlayback.STOP -> stopAndStay()
        }
    }

    /** 次に再生するものが無いときに止まる（現在の表示はそのまま残す）。 */
    private fun stopAndStay() {
        if (player.isPlaying) player.pause()
        reload()
        notifyChanged()
    }

    /**
     * ライブラリのファイルの再生を始める。
     * エピソード再生中から手動で切り替える場合は、現在のエピソードの
     * 後始末（キューに入っていないものは再生前の状態に戻す等）を行う。
     */
    private fun startLibrary(file: LibraryFile, startPositionSec: Int, leaveEpisode: Boolean) {
        if (leaveEpisode) {
            leaveCurrentEpisode()
        } else if (source == Source.EPISODE) {
            // エピソードが終わって自動で進んできた場合は、終わったものが
            // 現在のエピソードでなくなるため、再生前状態の覚えを消す
            endSession()
        }
        val sameFile = libraryCurrentFile?.uri == file.uri
        source = Source.LIBRARY
        prefs.edit().putString(KEY_LAST_SOURCE, Source.LIBRARY.name).apply()
        setLibraryYieldToQueue(false)
        setLibraryCurrent(
            file,
            startPositionSec,
            if (sameFile) libraryDurationSec else 0
        )
        player.playLibrary(
            appContext, file, startPositionSec,
            if (sameFile) libraryDurationSec else 0
        )
    }

    /**
     * 一時停止中のライブラリを再開する。
     * 一時停止中に新着が来ていた場合は、待ちの先頭を先に再生し、
     * 終わったらライブラリの停止位置に戻る（advanceToNext）。
     */
    private fun resumeLibrary() {
        val file = libraryCurrentFile ?: libraryFiles.firstOrNull() ?: return
        val next = waitingQueue().firstOrNull()?.episode
        when (nextOnLibraryResume(libraryYieldToQueue, if (next != null) 1 else 0)) {
            NextPlayback.EPISODE -> startEpisode(next!!, savePrevious = false)
            else -> {
                if (player.isCurrentLibrary(file)) {
                    setLibraryYieldToQueue(false)
                    player.resume()
                } else {
                    startLibrary(file, libraryPositionSec, leaveEpisode = false)
                }
            }
        }
    }

    /**
     * ライブラリの行の再生／一時停止。
     * 再生中の行を押したら一時停止し、停止中の現在行を押したら位置から再開する。
     * 別のファイルを選んだ場合は手動再生としてそのファイルから再生する
     * （エピソード再生中なら止める）。
     */
    fun toggleLibraryFile(file: LibraryFile) {
        if (source == Source.LIBRARY && libraryCurrentFile?.uri == file.uri) {
            if (player.isPlaying) {
                player.pause()
                saveLibraryPosition()
            } else {
                resumeLibrary()
            }
            return
        }
        val start = if (libraryCurrentFile?.uri == file.uri) libraryPositionSec else 0
        startLibrary(file, start, leaveEpisode = source == Source.EPISODE)
    }

    fun togglePlayPause() {
        if (source == Source.LIBRARY) {
            val file = libraryCurrentFile ?: return
            toggleLibraryFile(file)
            return
        }
        val episode = currentEpisode ?: return
        toggleEpisode(episode)
    }

    fun seekTo(positionSec: Int) {
        if (source == Source.LIBRARY) {
            moveLibraryTo(positionSec)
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
            moveLibraryTo(this.positionSec + deltaSec)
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
        notifyChanged()
    }

    /**
     * ライブラリの現在位置をずらす（シークバー・10秒戻る／30秒進む）。
     * 読み込み済みなら再生位置を動かし、まだ読み込んでいない場合
     * （再起動直後など）は保存済みの停止位置を直接ずらす。
     */
    private fun moveLibraryTo(targetSec: Int) {
        val file = libraryCurrentFile ?: return
        val duration = durationSec
        var target = targetSec
        if (duration > 0) target = minOf(target, duration)
        target = maxOf(0, target)
        if (player.isCurrentLibrary(file)) {
            player.seekTo(target)
            saveLibraryPosition()
        } else {
            libraryPositionSec = target
            saveLibraryState()
            notifyChanged()
        }
    }

    fun cycleSpeed() {
        speedIndex = (speedIndex + 1) % speeds.size
        player.setSpeed(speeds[speedIndex])
        prefs.edit().putInt(KEY_SPEED_INDEX, speedIndex).apply()
        notifyChanged()
    }

    /** 現在の再生速度（メディアセッションの再生状態表示用）。 */
    val playbackSpeed: Float
        get() = speeds[speedIndex]

    /** 現在のアートワーク画像のURL（通知・ナビ表示用。無ければ空文字）。 */
    val currentArtworkUrl: String
        get() = if (source == Source.LIBRARY) {
            ""
        } else {
            val episode = currentEpisode
            val episodeArt = episode?.artworkUrl ?: ""
            if (episodeArt.isNotBlank()) episodeArt
            else episode?.let { showById(it.showId)?.artworkUrl } ?: ""
        }

    /**
     * Bluetooth接続時の自動再生や、メディアセッションの再生操作で再生を始める。
     * ミニプレイヤーに出ている現在のものをその位置から再生し、
     * 無ければ待ちの先頭、それも無ければライブラリの停止位置から再生する。
     * どれも無ければ何もしない。再生を始めた（または既に再生中）場合は true。
     */
    fun playForAutoPlay(): Boolean {
        if (player.isPlaying) return true
        refreshLibraryFiles()
        val next = waitingQueue().firstOrNull()?.episode
        return when (autoPlayTarget(
            hasCurrent = hasCurrent,
            waitingCount = if (next != null) 1 else 0,
            hasLibrary = libraryCurrentFile != null || libraryFiles.isNotEmpty()
        )) {
            AutoPlayTarget.CURRENT -> {
                togglePlayPause()
                true
            }
            AutoPlayTarget.QUEUE_HEAD -> {
                startEpisode(next!!, savePrevious = true)
                true
            }
            AutoPlayTarget.LIBRARY -> {
                val file = libraryCurrentFile ?: libraryFiles.firstOrNull()
                if (file == null) {
                    false
                } else {
                    startLibrary(
                        file,
                        if (file.uri == libraryCurrentFile?.uri) libraryPositionSec else 0,
                        leaveEpisode = currentEpisode != null
                    )
                    true
                }
            }
            AutoPlayTarget.NONE -> false
        }
    }

    /** 一時停止する（通知・メディアセッション・機器の切断などから）。位置を保存する。 */
    fun pausePlayback() {
        if (!player.isPlaying) return
        togglePlayPause()
    }

    /**
     * 再生を終了する（通知をスワイプで消したとき、メディアセッションの停止、
     * 最近のアプリ一覧から消したとき）。位置を保存してから止めるので、
     * 次に再生したときはその位置から再開できる。
     */
    fun stopPlayback() {
        saveCurrentPosition()
        player.stop()
        notifyChanged()
    }

    fun isCurrentEpisode(episode: Episode): Boolean =
        source == Source.EPISODE && currentEpisode?.id == episode.id

    fun isLibraryCurrent(file: LibraryFile): Boolean =
        source == Source.LIBRARY && libraryCurrentFile?.uri == file.uri

    /** ライブラリで位置だけ示す行（案B）。再生中は案Aになるため含めない。 */
    fun isLibraryPositionOnly(file: LibraryFile): Boolean =
        libraryCurrentFile?.uri == file.uri &&
            !(source == Source.LIBRARY && player.isPlaying)

    /**
     * 再生位置を保存する（定期保存・一時停止・画面を離れるとき）。
     * キューに入っていなくても、現在のエピソードである間は保存する
     * （再起動後もその位置から再開できるように）。
     * 別のものへ移った後や、再生中にキューから外して位置を忘れることにした
     * 場合は保存し直さない。
     */
    fun saveCurrentPosition() {
        if (source == Source.LIBRARY) {
            saveLibraryPosition()
            return
        }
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

    /**
     * ライブラリの停止位置（ファイルと位置）を保存する。
     * 現在位置が別のファイルへ移っている場合（終わったファイルから
     * 次へ進んだ直後など）は、終わったファイルの位置で上書きしない。
     */
    private fun saveLibraryPosition() {
        val file = libraryCurrentFile ?: return
        if (!player.isCurrentLibrary(file)) return
        libraryPositionSec = player.positionSec
        if (player.durationSec > 0) libraryDurationSec = player.durationSec
        saveLibraryState()
    }

    // ---- PlayerController.Listener ----

    override fun onPlayerStateChanged() {
        notifyChanged()
        if (player.isPlaying) {
            // バックグラウンドでも再生を続けられるよう、フォアグラウンドサービスを起こす
            PlaybackService.ensureRunning(appContext)
        }
    }

    override fun onPlayerCompleted(episode: Episode) {
        // 最後まで再生したら再生済み。位置は消えてキューからも外れる。
        // 続けて待ちの先頭を自動で再生し、待ちが無ければ
        // ライブラリの停止位置から再生する（手動再生の後も同じ）。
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

    override fun onLibraryCompleted(file: LibraryFile) {
        // ファイルの増減を反映してから、現在位置を次のファイル（ループ）の
        // 最初へ移す。待ちがあればそちらを先に再生し、終わったら
        // ライブラリのその位置から再び再生する（advanceToNext）。
        refreshLibraryFiles()
        val nextFile = nextLibraryFile(libraryFiles, file.uri)
        if (nextFile != null) {
            setLibraryCurrent(nextFile, 0, 0)
        } else {
            libraryCurrentFile = null
            libraryPositionSec = 0
            libraryDurationSec = 0
            saveLibraryState()
        }
        val nextEpisode = waitingQueue().firstOrNull()?.episode
        when (nextAfterLibraryFile(
            waitingCount = if (nextEpisode != null) 1 else 0,
            libraryFileCount = libraryFiles.size
        )) {
            NextPlayback.EPISODE -> startEpisode(nextEpisode!!, savePrevious = false)
            NextPlayback.LIBRARY -> startLibrary(nextFile!!, 0, leaveEpisode = false)
            NextPlayback.STOP -> {
                if (currentEpisode != null) source = Source.EPISODE
                reload()
                notifyChanged()
            }
        }
    }

    override fun onLibraryError(file: LibraryFile, message: String) {
        // 自動で次へ進まず止まる（エピソードと同じ方針）。位置は保持する
        saveLibraryPosition()
        onToast?.invoke(message)
    }

    companion object {
        // アプリのプロセス内で1つだけ共有する状態。
        // 画面（MainActivity）と再生サービス（PlaybackService）が同じものを見る。
        @Volatile
        private var sharedInstance: AppState? = null

        /** 共有の状態を返す（無ければ作る）。 */
        fun get(context: Context): AppState =
            sharedInstance ?: synchronized(this) {
                sharedInstance ?: AppState(context).also { sharedInstance = it }
            }

        /** 共有の状態が既にあれば返す（無ければ作らない。切断時の停止判定など用）。 */
        fun peek(): AppState? = sharedInstance

        /** 番組詳細のエピソード表示件数（最初は20件、「もっと見る」1回分は50件）。 */
        private const val SHOW_INITIAL_COUNT = 20
        private const val SHOW_PAGE_SIZE = 50

        private const val KEY_LAST_EPISODE = "last_episode_id"
        private const val KEY_SESSION_EPISODE = "session_episode_id"
        private const val KEY_SESSION_PRE_STATE = "session_pre_play_state"
        private const val KEY_SPEED_INDEX = "speed_index"
        private const val KEY_HOME_FILTER = "home_filter"
        private const val KEY_LAST_SOURCE = "last_source"
        private const val KEY_LIBRARY_FOLDER_URI = "library_folder_uri"
        private const val KEY_LIBRARY_FOLDER_NAME = "library_folder_name"
        private const val KEY_LIBRARY_CURRENT_URI = "library_current_uri"
        private const val KEY_LIBRARY_CURRENT_NAME = "library_current_name"
        private const val KEY_LIBRARY_POSITION_SEC = "library_position_sec"
        private const val KEY_LIBRARY_DURATION_SEC = "library_duration_sec"
        private const val KEY_LIBRARY_YIELD_TO_QUEUE = "library_yield_to_queue"

        private val LIBRARY_ART = Show(
            id = "library",
            feedUrl = "",
            title = "ライブラリ",
            publisher = "",
            description = "",
            artLabel = "♪",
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
    fun pickLibraryFolder()
    fun goBack()
    fun refresh()
    fun toast(message: String)
}
