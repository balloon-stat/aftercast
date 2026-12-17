package com.balloonstat.aftercast

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.LinearLayout
import android.widget.Toast
import com.balloonstat.aftercast.link.feedUrlFromLink
import com.balloonstat.aftercast.link.firstFeedUrlInText
import com.balloonstat.aftercast.model.Show
import com.balloonstat.aftercast.ui.AppState
import com.balloonstat.aftercast.ui.Controller
import com.balloonstat.aftercast.ui.Palette
import com.balloonstat.aftercast.ui.Screen
import com.balloonstat.aftercast.ui.Tab
import com.balloonstat.aftercast.ui.addShowSheet
import com.balloonstat.aftercast.ui.bottomNav
import com.balloonstat.aftercast.ui.episodeSheet
import com.balloonstat.aftercast.ui.homeScreen
import com.balloonstat.aftercast.ui.libraryScreen
import com.balloonstat.aftercast.ui.miniPlayer
import com.balloonstat.aftercast.ui.playerScreen
import com.balloonstat.aftercast.ui.queueSheet
import com.balloonstat.aftercast.ui.showScreen
import com.balloonstat.aftercast.ui.subscribeScreen

/**
 * aftercast 第6段階：Museからの購読登録。
 *
 * RSSのURLで購読して保存し、ホームと番組詳細に実データのエピソード一覧を表示、
 * ストリーミング再生と再生位置の保存・再開を行う。
 * 待ちは番組の優先順位（最優先／通常／低め）の高い順、同じ中ではキューに入れた順に再生し、
 * 最後まで聞いたら待ちの先頭へ自動で進む。待ち一覧は再生画面の「キュー」で見る。
 * ライブラリは選んだフォルダ直下のMP3・m4aを一番下の優先順位で再生し、
 * 待ちがなくなったら停止位置から上から順にループ再生する。
 * 画面を閉じても再生は続き、通知とメディアセッション（Bluetooth・車載操作）は
 * playback/PlaybackService が担う。通知を押すと再生画面が開く。
 * 購読リンク（aftercast://subscribe?url=...）、feed:// リンク、テキスト共有を
 * 受け取ると、フィードを取得してその番組の詳細を開く（自動では購読しない。
 * link/SubscribeLink.kt）。
 *
 * 再生画面ではミニプレイヤーと下部タブを隠す。
 */
class MainActivity : Activity(), Controller {

    override lateinit var state: AppState
        private set

    private lateinit var palette: Palette
    private lateinit var root: FrameLayout
    private lateinit var contentHolder: FrameLayout
    private lateinit var miniHolder: FrameLayout
    private lateinit var navHolder: FrameLayout
    private lateinit var sheetHolder: FrameLayout

    // 番組詳細・再生画面から戻る先のタブ
    private var returnTab: Tab = Tab.HOME

    // 現在表示している画面の識別子。同じ画面の再描画ではスクロール位置を保ち、
    // 画面遷移（タブ切替、番組詳細を開く等）では先頭から表示する。
    private var contentKey: String? = null

    // キューシートが開いたまま再描画されるときにスクロール位置を保つための目印
    private var queueSheetShown: Boolean = false

    // 詳細モーダルが同じエピソードで開いたまま再描画されるときに
    // 説明文のスクロール位置を保つための目印（表示中のエピソードid）
    private var detailSheetShownId: String? = null

    // 再描画後のScrollViewへ戻す予定のスクロール位置（レイアウト完了で適用する）。
    // 読み込み中→再生開始のように、レイアウトが済む前に次の再描画が来ると、
    // 新しいScrollViewのscrollYはまだ0のため、実位置だけを読むと元の位置を
    // 失ってしまう。復元が済むまではこの予定値を優先して引き継ぐ。
    private var pendingContentScrollY: Int? = null
    private var pendingQueueScrollY: Int? = null
    private var pendingDetailScrollY: Int? = null

    private val handler = Handler(Looper.getMainLooper())

    // 画面更新の集約。更新要求（再生側の状態変化通知、ボタン側の明示更新など）は
    // すべてrefresh()に集まるので、ここで次フレームへ遅延させて1回にまとめる。
    // 同じ処理の流れの中で複数回要求されても、画面の作り直しは1回だけになる。
    // 遅延といっても現在の処理が終わった直後（次の描画の前）に実行されるため、
    // 表示の遅れは生じず、状態変更がすべて済んだ最新の内容で描き直せる。
    private var refreshPending: Boolean = false
    private val refreshRunnable = Runnable {
        refreshPending = false
        if (!isFinishing && !isDestroyed) render()
    }

    // 再生位置の定期保存（5秒ごと。ポーリングではなく保存だけ）
    private val saveTicker = object : Runnable {
        override fun run() {
            if (state.isPlaying) state.saveCurrentPosition()
            handler.postDelayed(this, 5_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 画面回転などで作り直されても再生と状態を保つ。
        // 状態は再生サービスと共有する（AppState.get）。
        state = AppState.get(this)
        palette = Palette(this)

        root = FrameLayout(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.bg)
        }
        contentHolder = FrameLayout(this)
        miniHolder = FrameLayout(this)
        navHolder = FrameLayout(this)
        column.addView(
            contentHolder,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )
        column.addView(miniHolder)
        column.addView(navHolder)
        root.addView(
            column,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // 番組追加シートは全体の上に重ねる
        sheetHolder = FrameLayout(this)
        root.addView(
            sheetHolder,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        setContentView(root)

        state.onChanged = { if (!isFinishing) refresh() }
        state.onToast = { message -> toast(message) }
        refreshNow()
        // 通知を押して開いた場合は再生画面を出す
        handleOpenPlayerIntent(intent)
        // 購読リンク・共有で開いた場合は番組詳細を出す。
        // 画面回転などで作り直されたとき（savedInstanceState があるとき）は
        // 同じリンクをもう一度処理しない。
        if (savedInstanceState == null) handleSubscribeIntent(intent)

        // 起動時に購読フィードを一度だけ更新する（ポーリングはしない）
        if (!startupRefreshDone) {
            startupRefreshDone = true
            state.refreshAllFeeds(notify = false)
        }
        handler.post(saveTicker)
    }

    override fun onPause() {
        super.onPause()
        state.saveCurrentPosition()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // 通知を押して開いた場合は再生画面を出す
        handleOpenPlayerIntent(intent)
        // 起動中（再生中を含む）に購読リンク・共有を受け取った場合も
        // 再生を止めずに番組詳細を出す
        handleSubscribeIntent(intent)
    }

    /** 通知タップで開いたときに再生画面へ移る。 */
    private fun handleOpenPlayerIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_PLAYER, false) == true &&
            state.hasCurrent
        ) {
            openPlayer()
        }
    }

    /**
     * 購読リンク（aftercast://subscribe?url=...）、feed:// リンク、
     * テキスト共有を受け取ったら、フィードを取得して番組詳細を開く。
     * 確認画面は出さず、自動では購読しない（購読は番組詳細のボタンから）。
     * 取得できない場合は理由を知らせて通常の画面のままにする。
     */
    private fun handleSubscribeIntent(intent: Intent?) {
        if (intent == null) return
        val feedUrl = when (intent.action) {
            Intent.ACTION_VIEW -> {
                val link = intent.dataString ?: return
                feedUrlFromLink(link) ?: run {
                    toast("購読リンクを読み取れませんでした")
                    return
                }
            }
            Intent.ACTION_SEND -> {
                if (intent.type?.startsWith("text/") != true) return
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                    ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)
                text?.let { firstFeedUrlInText(it) } ?: run {
                    toast("共有された文章にURLが見つかりませんでした")
                    return
                }
            }
            else -> return
        }
        toast("フィードを取得しています")
        state.loadShowFromFeedUrl(feedUrl) { show, alreadySubscribed, error ->
            if (isFinishing || isDestroyed) return@loadShowFromFeedUrl
            when {
                show != null -> {
                    // 開いていたシートは閉じて番組詳細を出す
                    state.addSheetOpen = false
                    state.queueSheetOpen = false
                    openShow(show)
                    if (alreadySubscribed) toast("既に購読しています")
                }
                else -> {
                    toast(error ?: "フィードを取得できませんでした")
                    refresh()
                }
            }
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(saveTicker)
        handler.removeCallbacks(refreshRunnable)
        refreshPending = false
        if (isFinishing) {
            // 画面を閉じても再生は続ける（通知・メディアセッションはサービス側）。
            // 位置を保存し、画面側の通知だけ外す。
            state.saveCurrentPosition()
            state.lastNormalFinishAtMs = System.currentTimeMillis()
            state.onChanged = null
            state.onToast = null
        }
        super.onDestroy()
    }

    /**
     * 画面更新の要求。短時間に複数回来ても、実際の作り直しは1回にまとめる。
     * すでに予約済みなら追加の要求は捨てる（予約済みの実行が最新の状態で描くため、
     * 表示が古いまま残ることはない）。
     */
    override fun refresh() {
        if (refreshPending) return
        refreshPending = true
        handler.post(refreshRunnable)
    }

    /** 予約済みの更新を取り消して、今すぐ描き直す（画面遷移と起動時）。 */
    private fun refreshNow() {
        handler.removeCallbacks(refreshRunnable)
        refreshPending = false
        render()
    }

    /** 画面の作り直し本体。更新要求はrefresh()で集約されてからここに来る。 */
    private fun render() {
        // 番組詳細で表示する番組を先に決める（無ければホームに戻す）
        val show = if (state.screen == Screen.SHOW) {
            (state.currentShow ?: state.shows.firstOrNull()).also {
                if (it == null) state.screen = Screen.TAB
            }
        } else {
            null
        }
        val key = when (state.screen) {
            Screen.TAB -> "tab:${state.tab}"
            Screen.SHOW -> "show:${show?.id}"
            Screen.PLAYER -> "player"
        }
        // 同じ画面の再描画（ボタン操作、再生状態の変化、フィード更新後の更新等）では、
        // 更新前のスクロール位置を覚えておいて同じ位置に戻す。
        // 直前の再描画の復元がまだ済んでいない場合は、その予定値を引き継ぐ
        // （新しいScrollViewのscrollYはレイアウト前で0のため）。
        val savedScrollY = if (key == contentKey) {
            pendingContentScrollY ?: findScrollView(contentHolder)?.scrollY ?: 0
        } else {
            pendingContentScrollY = null
            0
        }
        val content: View = when (state.screen) {
            Screen.TAB -> when (state.tab) {
                Tab.HOME -> homeScreen(this, palette, this)
                Tab.SUBSCRIBE -> subscribeScreen(this, palette, this)
                Tab.LIBRARY -> libraryScreen(this, palette, this)
            }
            Screen.SHOW -> showScreen(this, palette, this, show!!)
            Screen.PLAYER -> playerScreen(this, palette, this)
        }
        contentHolder.removeAllViews()
        contentHolder.addView(
            content,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        contentKey = key
        val contentScroll = findScrollView(content)
        if (savedScrollY > 0 && contentScroll != null) {
            pendingContentScrollY = savedScrollY
            restoreScroll(contentScroll, savedScrollY) {
                if (pendingContentScrollY == savedScrollY) pendingContentScrollY = null
            }
        } else {
            pendingContentScrollY = null
        }

        // 再生画面ではミニプレイヤーと下部タブを隠す。
        // 聞くものが何も無いときはミニプレイヤー自体を出さない。
        val showChrome = state.screen != Screen.PLAYER
        miniHolder.visibility =
            if (showChrome && state.hasCurrent) View.VISIBLE else View.GONE
        navHolder.visibility = if (showChrome) View.VISIBLE else View.GONE
        if (showChrome) {
            miniHolder.removeAllViews()
            if (state.hasCurrent) {
                miniHolder.addView(miniPlayer(this, palette, this))
            }
            navHolder.removeAllViews()
            navHolder.addView(bottomNav(this, palette, this))
        }

        // 追加シートは開いている間、入力内容を保つため描き直さない。
        // キューシートと詳細モーダルは入力が無いので、状態に合わせて描き直す。
        // 詳細モーダルは番組詳細の上に重ねるだけなので、開閉の前後で
        // 番組詳細は同じ画面の再描画となり、スクロール位置が保たれる。
        val sheetShown = sheetHolder.visibility == View.VISIBLE && sheetHolder.childCount > 0
        when {
            state.queueSheetOpen -> {
                // 開いたままの再描画（キューから外す、再生状態の変化等）では
                // スクロール位置を保つ。復元待ちの予定値があればそれを引き継ぐ。
                val savedSheetScrollY = if (queueSheetShown) {
                    pendingQueueScrollY ?: findScrollView(sheetHolder)?.scrollY ?: 0
                } else {
                    pendingQueueScrollY = null
                    0
                }
                sheetHolder.visibility = View.VISIBLE
                sheetHolder.removeAllViews()
                val sheet = queueSheet(this, palette, this)
                sheetHolder.addView(sheet)
                val sheetScroll = findScrollView(sheet)
                if (savedSheetScrollY > 0 && sheetScroll != null) {
                    pendingQueueScrollY = savedSheetScrollY
                    restoreScroll(sheetScroll, savedSheetScrollY) {
                        if (pendingQueueScrollY == savedSheetScrollY) {
                            pendingQueueScrollY = null
                        }
                    }
                } else {
                    pendingQueueScrollY = null
                }
            }
            state.detailEpisodeId != null -> {
                // 同じエピソードのままの再描画（モーダル内のボタン操作、
                // 再生状態の変化等）では説明文のスクロール位置を保つ。
                // 開いた直後は先頭から。復元待ちの予定値があれば引き継ぐ。
                val savedSheetScrollY = if (detailSheetShownId == state.detailEpisodeId) {
                    pendingDetailScrollY ?: findScrollView(sheetHolder)?.scrollY ?: 0
                } else {
                    pendingDetailScrollY = null
                    0
                }
                sheetHolder.visibility = View.VISIBLE
                sheetHolder.removeAllViews()
                val sheet = episodeSheet(this, palette, this)
                sheetHolder.addView(sheet)
                val sheetScroll = findScrollView(sheet)
                if (savedSheetScrollY > 0 && sheetScroll != null) {
                    pendingDetailScrollY = savedSheetScrollY
                    restoreScroll(sheetScroll, savedSheetScrollY) {
                        if (pendingDetailScrollY == savedSheetScrollY) {
                            pendingDetailScrollY = null
                        }
                    }
                } else {
                    pendingDetailScrollY = null
                }
            }
            state.addSheetOpen && !sheetShown -> {
                sheetHolder.visibility = View.VISIBLE
                sheetHolder.removeAllViews()
                sheetHolder.addView(addShowSheet(this, palette, this))
            }
            !state.addSheetOpen -> {
                sheetHolder.visibility = View.GONE
                sheetHolder.removeAllViews()
            }
        }
        queueSheetShown = state.queueSheetOpen
        detailSheetShownId = state.detailEpisodeId
        requestNotificationPermissionIfPlaying()
        // 閉じたシートの復元予定は残さない（次に開いたときは先頭から）
        if (!state.queueSheetOpen) pendingQueueScrollY = null
        if (state.detailEpisodeId == null) pendingDetailScrollY = null
    }

    /** 画面の中の最初のScrollViewを探す（一覧のある画面は1つだけ持つ）。 */
    private fun findScrollView(view: View): ScrollView? {
        if (view is ScrollView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findScrollView(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    /**
     * 再描画後のScrollViewを元の位置に戻す。
     * レイアウト前はscrollToが範囲外として0に丸められるため、
     * 最初のレイアウトが終わった時点で戻す（描画前に効くのでちらつかない）。
     * 内容が短くなっていればScrollView側で末尾に収まる。
     */
    private fun restoreScroll(scroll: ScrollView, y: Int, onRestored: () -> Unit) {
        scroll.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(
                v: View, left: Int, top: Int, right: Int, bottom: Int,
                oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int
            ) {
                scroll.removeOnLayoutChangeListener(this)
                scroll.scrollTo(0, y)
                onRestored()
            }
        })
    }

    /**
     * 通知の許可を、再生を始めたときに一度だけ求める（Android 13以降）。
     * 許可されなくても再生自体はできる（通知が出ないだけ）。
     */
    private fun requestNotificationPermissionIfPlaying() {
        if (!state.isPlaying) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) return
        val prefs = getSharedPreferences("aftercast", Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_NOTIFICATION_PERMISSION_ASKED, false)) return
        prefs.edit().putBoolean(KEY_NOTIFICATION_PERMISSION_ASKED, true).apply()
        requestPermissions(
            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
            REQUEST_NOTIFICATION_PERMISSION
        )
    }

    override fun showTab(tab: Tab) {
        if (tab == Tab.LIBRARY) {
            // フォルダ内のファイルの増減を反映する（ポーリングはしない）
            state.refreshLibraryFiles()
        }
        state.tab = tab
        state.screen = Screen.TAB
        state.addSheetOpen = false
        state.queueSheetOpen = false
        state.detailEpisodeId = null
        refreshNow()
    }

    override fun openShow(show: Show) {
        returnTab = state.tab
        state.currentShow = show
        state.screen = Screen.SHOW
        state.detailEpisodeId = null
        // 番組詳細を開き直したら、エピソード表示は最初の20件に戻す
        state.resetShowVisibleCount()
        refreshNow()
    }

    override fun openPlayer() {
        if (state.screen == Screen.TAB) returnTab = state.tab
        state.screen = Screen.PLAYER
        state.detailEpisodeId = null
        refreshNow()
    }

    /**
     * ライブラリのフォルダ選択（Android標準のフォルダ選択）。
     * 選んだフォルダへの読み取り許可を保持し、再起動後も読めるようにする。
     */
    override fun pickLibraryFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_LIBRARY_FOLDER)
        } catch (e: Exception) {
            toast("フォルダ選択を開けませんでした")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_LIBRARY_FOLDER) return
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        try {
            contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (e: SecurityException) {
            // 許可を保持できなくても、今回の選択分は読める場合があるため続ける
        }
        state.setLibraryFolder(uri)
        refresh()
    }

    override fun goBack() {
        when {
            state.detailEpisodeId != null -> {
                // モーダルを閉じるだけ。番組詳細のスクロール位置は保たれる
                state.detailEpisodeId = null
                refreshNow()
            }
            state.queueSheetOpen -> {
                state.queueSheetOpen = false
                refreshNow()
            }
            state.addSheetOpen -> {
                state.addSheetOpen = false
                refreshNow()
            }
            state.screen == Screen.PLAYER || state.screen == Screen.SHOW -> {
                if (returnTab == Tab.LIBRARY) state.refreshLibraryFiles()
                state.tab = returnTab
                state.screen = Screen.TAB
                refreshNow()
            }
            else -> {
                if (state.hasCurrent) {
                    // 再生中・一時停止中は画面を閉じるだけにして再生を続ける。
                    // 最近のアプリ一覧からスワイプで消したときはサービス側で止める。
                    moveTaskToBack(true)
                } else {
                    finish()
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        goBack()
    }

    override fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        /** 通知タップで再生画面を開くための目印（PlaybackServiceが付ける）。 */
        const val EXTRA_OPEN_PLAYER = "open_player"

        private const val REQUEST_LIBRARY_FOLDER = 4001
        private const val REQUEST_NOTIFICATION_PERMISSION = 4002
        private const val KEY_NOTIFICATION_PERMISSION_ASKED =
            "notification_permission_asked"
        private var startupRefreshDone: Boolean = false
    }
}
