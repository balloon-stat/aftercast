package com.balloonstat.aftercast

import android.app.Activity
import android.os.Bundle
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
 * aftercast 第1段階：画面の骨組み。
 *
 * ホーム／購読／ライブラリの3タブ、番組詳細、再生画面、ミニプレイヤーを
 * 仮データで表示し、画面遷移と見た目を確認できるようにする。
 * 実際の再生・RSS取得・保存は第2段階以降。
 *
 * 再生画面ではミニプレイヤーと下部タブを隠す。
 */
class MainActivity : Activity(), Controller {

    override val state: AppState = AppState()

    private lateinit var palette: Palette
    private lateinit var root: FrameLayout
    private lateinit var contentHolder: FrameLayout
    private lateinit var miniHolder: FrameLayout
    private lateinit var navHolder: FrameLayout
    private lateinit var sheetHolder: FrameLayout

    // 番組詳細・再生画面から戻る先のタブ
    private var returnTab: Tab = Tab.HOME

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        refresh()
    }

    override fun refresh() {
        val content: View = when (state.screen) {
            Screen.TAB -> when (state.tab) {
                Tab.HOME -> homeScreen(this, palette, this)
                Tab.SUBSCRIBE -> subscribeScreen(this, palette, this)
                Tab.LIBRARY -> libraryScreen(this, palette, this)
            }
            Screen.SHOW -> showScreen(
                this, palette, this,
                state.currentShow ?: state.shows[0]
            )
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

        // 再生画面ではミニプレイヤーと下部タブを隠す
        val showChrome = state.screen != Screen.PLAYER
        miniHolder.visibility = if (showChrome) View.VISIBLE else View.GONE
        navHolder.visibility = if (showChrome) View.VISIBLE else View.GONE
        if (showChrome) {
            miniHolder.removeAllViews()
            miniHolder.addView(miniPlayer(this, palette, this))
            navHolder.removeAllViews()
            navHolder.addView(bottomNav(this, palette, this))
        }

        sheetHolder.removeAllViews()
        if (state.addSheetOpen) {
            sheetHolder.visibility = View.VISIBLE
            sheetHolder.addView(addShowSheet(this, palette, this))
        } else {
            sheetHolder.visibility = View.GONE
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
}
