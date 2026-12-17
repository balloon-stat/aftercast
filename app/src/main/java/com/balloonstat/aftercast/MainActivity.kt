package com.balloonstat.aftercast

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import com.balloonstat.aftercast.model.Show
import com.balloonstat.aftercast.ui.AppState
import com.balloonstat.aftercast.ui.Controller
import com.balloonstat.aftercast.ui.Palette
import com.balloonstat.aftercast.ui.Screen
import com.balloonstat.aftercast.ui.Tab
import com.balloonstat.aftercast.ui.addShowSheet
import com.balloonstat.aftercast.ui.bottomNav
import com.balloonstat.aftercast.ui.homeScreen
import com.balloonstat.aftercast.ui.libraryScreen
import com.balloonstat.aftercast.ui.miniPlayer
import com.balloonstat.aftercast.ui.playerScreen
import com.balloonstat.aftercast.ui.showScreen
import com.balloonstat.aftercast.ui.subscribeScreen

/**
 * aftercast 第2段階：購読と再生。
 *
 * RSSのURLで購読して保存し、ホームと番組詳細に実データのエピソード一覧を表示、
 * ストリーミング再生と再生位置の保存・再開を行う。
 * バックグラウンド再生・通知・Bluetooth操作は第5段階。
 * 画面を離れても、アプリのプロセスが生きている間は再生が続く。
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

    private val handler = Handler(Looper.getMainLooper())

    // 再生位置の定期保存（5秒ごと。ポーリングではなく保存だけ）
    private val saveTicker = object : Runnable {
        override fun run() {
            if (state.isPlaying) state.saveCurrentPosition()
            handler.postDelayed(this, 5_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 画面回転などで作り直されても再生と状態を保つ
        state = sharedState ?: AppState(this).also { sharedState = it }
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
        refresh()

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

    override fun onDestroy() {
        handler.removeCallbacks(saveTicker)
        if (isFinishing) {
            // アプリを閉じるときは位置を保存して止める
            state.saveCurrentPosition()
            state.player.stop()
            sharedState = null
            startupRefreshDone = false
        }
        super.onDestroy()
    }

    override fun refresh() {
        val content: View = when (state.screen) {
            Screen.TAB -> when (state.tab) {
                Tab.HOME -> homeScreen(this, palette, this)
                Tab.SUBSCRIBE -> subscribeScreen(this, palette, this)
                Tab.LIBRARY -> libraryScreen(this, palette, this)
            }
            Screen.SHOW -> {
                val show = state.currentShow ?: state.shows.firstOrNull()
                if (show == null) {
                    state.screen = Screen.TAB
                    homeScreen(this, palette, this)
                } else {
                    showScreen(this, palette, this, show)
                }
            }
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

        // 追加シートは開いている間、入力内容を保つため描き直さない
        val sheetOpen = state.addSheetOpen
        val sheetShown = sheetHolder.visibility == View.VISIBLE && sheetHolder.childCount > 0
        if (sheetOpen && !sheetShown) {
            sheetHolder.visibility = View.VISIBLE
            sheetHolder.removeAllViews()
            sheetHolder.addView(addShowSheet(this, palette, this))
        } else if (!sheetOpen) {
            sheetHolder.visibility = View.GONE
            sheetHolder.removeAllViews()
        }
    }

    override fun showTab(tab: Tab) {
        state.tab = tab
        state.screen = Screen.TAB
        state.addSheetOpen = false
        refresh()
    }

    override fun openShow(show: Show) {
        returnTab = state.tab
        state.currentShow = show
        state.screen = Screen.SHOW
        refresh()
    }

    override fun openPlayer() {
        if (state.screen == Screen.TAB) returnTab = state.tab
        state.screen = Screen.PLAYER
        refresh()
    }

    override fun goBack() {
        when {
            state.addSheetOpen -> {
                state.addSheetOpen = false
                refresh()
            }
            state.screen == Screen.PLAYER || state.screen == Screen.SHOW -> {
                state.tab = returnTab
                state.screen = Screen.TAB
                refresh()
            }
            else -> finish()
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
        private var sharedState: AppState? = null
        private var startupRefreshDone: Boolean = false
    }
}
