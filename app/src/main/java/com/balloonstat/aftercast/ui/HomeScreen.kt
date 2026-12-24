package com.balloonstat.aftercast.ui

import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import com.balloonstat.aftercast.R
import com.balloonstat.aftercast.download.downloadedSummaryLabel
import com.balloonstat.aftercast.data.descriptionPlainText
import com.balloonstat.aftercast.download.DownloadMenuItem
import com.balloonstat.aftercast.download.downloadMenuItem
import com.balloonstat.aftercast.home.HomeFilter
import com.balloonstat.aftercast.home.pullOffset
import com.balloonstat.aftercast.home.pullShouldRefresh
import com.balloonstat.aftercast.model.Episode
import com.balloonstat.aftercast.model.PlayState
import kotlin.math.abs

/**
 * ホーム。ヘッダーの下からすぐエピソード一覧が始まる
 * （「購読中」の行や大きなアートワークは置かない）。
 * 購読中番組のエピソードを新しい順に表示する
 * （「キュー」絞り込みのときだけキューの順番）。
 * タイトル（通常時「ホーム」、絞り込み中「新着」「ダウンロード」「キュー」）を
 * タップすると、その下に小さいメニューが開き、表示を切り替えられる
 * （タイトルの右の下向きの山形が目印）。絞り込み中はタイトルの左の
 * 戻るボタンでも解除してホームに戻れる。
 * 右上のメニューには、フィードの更新、再生済みを除くのオン／オフ、
 * すべて既読にする、自動ダウンロードのオン／オフ、アプリの更新、を置く。
 * 一覧の先頭から下に引っ張ってもフィードを更新できる
 * （PullRefreshScrollView。ホームだけ）。
 */
fun homeScreen(context: Context, palette: Palette, controller: Controller): View {
    val state = controller.state
    val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(palette.bg)
    }
    val filter = state.homeFilter
    root.addView(
        tabHeader(
            context, palette,
            filter?.title ?: "ホーム",
            onBack = if (filter != null) {
                {
                    state.clearHomeFilter()
                    controller.refresh()
                }
            } else null,
            onTitleClick = { anchor ->
                showCheckablePopupMenu(
                    anchor, palette,
                    homeFilterMenuItems(controller),
                    popupGravity = Gravity.START
                )
            }
        ) { anchor ->
            showCheckablePopupMenu(anchor, palette, homeMenuItems(context, controller))
        }
    )

    // 「ダウンロード」絞り込みのときだけ、タイトルとカード一覧の間に
    // ダウンロード済みの件数と合計容量を出す（0件のときも「0件 ・ 0MB」）
    if (filter == HomeFilter.DOWNLOADED) {
        val (count, totalBytes) = state.downloadedSummary()
        val summary = textView(
            context, palette,
            downloadedSummaryLabel(count, totalBytes),
            13f, palette.muted, medium = true
        ).apply {
            setPadding(
                palette.dp(context, 20), palette.dp(context, 8),
                palette.dp(context, 20), palette.dp(context, 4)
            )
        }
        root.addView(summary)
    }

    val list = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, palette.dp(context, 4), 0, palette.dp(context, 16))
    }
    if (state.homeEpisodes.isEmpty()) {
        list.addView(
            when {
                state.subscribedShows.isEmpty() ->
                    emptyHome(context, palette, controller)
                state.homeFilter != null ->
                    emptyFilteredHome(context, palette, state.homeFilter!!)
                state.excludePlayed -> emptyMessage(
                    context, palette,
                    "再生済みを除くと表示できるエピソードはありません",
                    "右上のメニューで「再生済みを除く」をオフにすると、" +
                        "再生済みのエピソードも表示されます。"
                )
                else -> emptyMessage(
                    context, palette,
                    "エピソードがありません",
                    "メニューの「フィードの更新」で取得してください。"
                )
            }
        )
    }
    state.homeEpisodes.forEach { episode ->
        list.addView(homeEpisodeRow(context, palette, controller, episode))
        list.addView(divider(context, palette))
    }
    val remaining = state.homeTotalCount - state.homeEpisodes.size
    if (remaining > 0) {
        val moreHolder = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, palette.dp(context, 16), 0, palette.dp(context, 4))
        }
        moreHolder.addView(
            textView(
                context, palette,
                "もっと見る（残り${remaining}件）",
                15f, palette.blue, bold = true
            ).apply {
                background = roundedBorder(palette.bg, palette.blue, 22, context, palette)
                gravity = Gravity.CENTER
                setPadding(
                    palette.dp(context, 28), palette.dp(context, 11),
                    palette.dp(context, 28), palette.dp(context, 11)
                )
                isClickable = true
                isFocusable = true
                contentDescription = "エピソードをもっと見る（残り${remaining}件）"
                setOnClickListener {
                    // 同じ画面の再描画なのでスクロール位置は保たれる
                    state.showMoreHomeEpisodes()
                    controller.refresh()
                }
            }
        )
        list.addView(moreHolder)
    }

    // 一覧の先頭から下に引っ張るとフィードを更新する（ホームだけ）。
    // 更新の開始可否はここで判定し、始めたときだけ true を返す
    // （購読が無い・更新中は二重に更新しない）。
    val indicator = pullIndicator(context, palette)
    val scroll = PullRefreshScrollView(context, palette, indicator) {
        when {
            state.subscribedShows.isEmpty() -> {
                controller.toast("購読中の番組がありません")
                false
            }
            state.refreshing -> false
            else -> {
                state.refreshAllFeeds(notify = true)
                true
            }
        }
    }.apply {
        isFillViewport = true
        // 引っ張る動きと競合しないよう、端の光る表示は出さない
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(list)
        // メニューや起動時など、引っ張る以外の更新中も上部に表示する。
        // 更新が終わると画面が作り直されて消える。
        if (state.refreshing) showRefreshing()
    }
    val scrollArea = FrameLayout(context).apply {
        addView(
            scroll,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        addView(
            indicator.view,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply { topMargin = palette.dp(context, 8) }
        )
    }
    root.addView(
        scrollArea,
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        )
    )
    return root
}

/**
 * 引っ張っている間・更新中に一覧の上部へ出す目印。
 * 回転する表示と短い文言（「引っ張って更新」「離すと更新」「更新中…」）の
 * 丸い表示で、普段は隠れている。
 */
private class PullIndicator(
    val view: LinearLayout,
    val label: android.widget.TextView
)

private fun pullIndicator(context: Context, palette: Palette): PullIndicator {
    val label = textView(context, palette, "引っ張って更新", 13f, palette.muted, medium = true)
    val view = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = roundedBorder(palette.bg, palette.border, 20, context, palette)
        setPadding(
            palette.dp(context, 14), palette.dp(context, 7),
            palette.dp(context, 16), palette.dp(context, 7)
        )
        elevation = palette.dp(context, 4).toFloat()
        visibility = View.INVISIBLE
        alpha = 0f
    }
    val spinner = ProgressBar(context).apply {
        isIndeterminate = true
        indeterminateTintList =
            android.content.res.ColorStateList.valueOf(palette.blue)
        layoutParams = LinearLayout.LayoutParams(
            palette.dp(context, 18), palette.dp(context, 18)
        ).apply { rightMargin = palette.dp(context, 8) }
    }
    view.addView(spinner)
    view.addView(label)
    return PullIndicator(view, label)
}

/**
 * 先頭から下に引っ張ると更新するScrollView（ホームだけ。外部ライブラリなし）。
 * 先頭（scrollY = 0）で下方向へ一定以上引いたときだけタッチを引き取り、
 * 一覧を抵抗つきでずらして上部に目印を出す。しきい値以上で離すと
 * onPullRefresh を呼び、更新が始まったら目印を「更新中…」のまま残す
 * （更新が終わると画面が作り直されて消える）。始まらなかった場合や
 * しきい値未満で離した場合は、一覧を元に戻す。
 * 先頭以外からの下スワイプは通常のスクロールのまま。
 * 判定（ずれとしきい値）は home/PullRefreshPolicy.kt。
 */
private class PullRefreshScrollView(
    context: Context,
    private val palette: Palette,
    private val indicator: PullIndicator,
    private val onPullRefresh: () -> Boolean
) : ScrollView(context) {

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val thresholdPx = palette.dp(context, 64).toFloat()
    private val maxOffsetPx = palette.dp(context, 120).toFloat()
    private val holdOffsetPx = palette.dp(context, 52).toFloat()

    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var downX = 0f
    private var downY = 0f
    private var pulling = false
    private var refreshingHold = false

    /** 引っ張る以外の更新（メニュー・起動時）の表示。 */
    fun showRefreshing() {
        refreshingHold = true
        indicator.label.text = "更新中…"
        indicator.view.visibility = View.VISIBLE
        indicator.view.alpha = 1f
    }

    /**
     * 判定は dispatchTouchEvent で行う。onInterceptTouchEvent は、子が
     * タッチを受け取った場合にしか呼ばれないため、カードの文字や余白など
     * 押せない場所から触り始めると判定を通らなかった（0.9-step9eで修正）。
     * dispatchTouchEvent なら触り始める場所によらず判定できる。
     * 引っ張りと判定するまでは通常どおり子へ渡すので、ボタンのタップや
     * 通常のスクロールは従来どおり。判定したら子へキャンセルを送って
     * 押下状態を解き、以降は引っ張りとして扱う。
     */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (pulling) {
            handlePullTouch(event)
            return true
        }
        if (refreshingHold) return super.dispatchTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                downX = event.x
                downY = event.y
                pulling = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (scrollY == 0 && activePointerId != MotionEvent.INVALID_POINTER_ID) {
                    val index = event.findPointerIndex(activePointerId)
                    if (index >= 0) {
                        val dy = event.getY(index) - downY
                        val dx = event.getX(index) - downX
                        if (dy > touchSlop && dy > abs(dx)) {
                            // 先頭から下への引っ張りとして引き取る。
                            // 子（ボタン等）の押下をキャンセルしてから扱う
                            pulling = true
                            parent?.requestDisallowInterceptTouchEvent(true)
                            val cancel = MotionEvent.obtain(event)
                            cancel.action = MotionEvent.ACTION_CANCEL
                            super.dispatchTouchEvent(cancel)
                            cancel.recycle()
                            handlePullTouch(event)
                            return true
                        }
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activePointerId = MotionEvent.INVALID_POINTER_ID
                pulling = false
            }
        }
        return super.dispatchTouchEvent(event)
    }

    /** 引っ張り中のタッチ処理（移動でずらし、離したら判定する）。 */
    private fun handlePullTouch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(activePointerId)
                if (index >= 0) {
                    val dy = event.getY(index) - downY
                    applyOffset(pullOffset(dy, touchSlop, maxOffsetPx))
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // 引っ張っている指が離れたら、残りの指へ引き継ぐ
                val upIndex = event.actionIndex
                if (event.getPointerId(upIndex) == activePointerId) {
                    val newIndex = if (upIndex == 0) 1 else 0
                    if (newIndex < event.pointerCount) {
                        activePointerId = event.getPointerId(newIndex)
                        downX = event.getX(newIndex)
                        downY = event.getY(newIndex) -
                            (currentOffset() / com.balloonstat.aftercast.home.PULL_RESISTANCE +
                                touchSlop)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val shouldRefresh = event.actionMasked == MotionEvent.ACTION_UP &&
                    pullShouldRefresh(currentOffset(), thresholdPx)
                pulling = false
                activePointerId = MotionEvent.INVALID_POINTER_ID
                if (shouldRefresh && onPullRefresh()) {
                    refreshingHold = true
                    indicator.label.text = "更新中…"
                    animateOffset(holdOffsetPx)
                } else {
                    animateOffset(0f)
                }
            }
        }
    }

    private fun currentOffset(): Float = getChildAt(0)?.translationY ?: 0f

    /** 一覧をずらし、目印の文言と濃さを引っ張り具合に合わせる。 */
    private fun applyOffset(offset: Float) {
        getChildAt(0)?.translationY = offset
        val view = indicator.view
        if (offset <= 0f) {
            view.visibility = View.INVISIBLE
            view.alpha = 0f
            return
        }
        view.visibility = View.VISIBLE
        view.alpha = (offset / thresholdPx).coerceIn(0f, 1f)
        indicator.label.text =
            if (pullShouldRefresh(offset, thresholdPx)) "離すと更新" else "引っ張って更新"
    }

    private fun animateOffset(target: Float) {
        val child = getChildAt(0) ?: return
        child.animate().cancel()
        child.animate()
            .translationY(target)
            .setDuration(200)
            .start()
        if (target == 0f) {
            indicator.view.animate().cancel()
            indicator.view.animate()
                .alpha(0f)
                .setDuration(200)
                .withEndAction { indicator.view.visibility = View.INVISIBLE }
                .start()
        } else {
            indicator.view.visibility = View.VISIBLE
            indicator.view.alpha = 1f
        }
    }

    override fun onDetachedFromWindow() {
        getChildAt(0)?.animate()?.cancel()
        indicator.view.animate().cancel()
        super.onDetachedFromWindow()
    }
}

/**
 * ホームのタイトルをタップしたときの絞り込みメニュー。
 * 「ホーム（全件）／新着／ダウンロード／キュー」から1つ選ぶ形で、
 * 選択中には青い「✓」が付く。
 */
private fun homeFilterMenuItems(controller: Controller): List<MenuItem> {
    val state = controller.state
    val items = mutableListOf<MenuItem>()
    items.add(
        MenuItem(
            label = "ホーム（全件）",
            checked = state.homeFilter == null,
            checkable = true
        ) {
            state.setHomeFilter(null)
            controller.refresh()
        }
    )
    HomeFilter.values().forEach { filter ->
        items.add(
            MenuItem(
                label = filter.title,
                checked = state.homeFilter == filter,
                checkable = true
            ) {
                state.setHomeFilter(filter)
                controller.refresh()
            }
        )
    }
    return items
}

/**
 * ホーム右上メニューの項目。
 * フィードの更新／再生済みを除くのオン／オフ／すべて既読にする／
 * 聞かない分を再生済みにする／
 * 自動ダウンロードのオン／オフ／アプリの更新、の順で、区切り線で分ける。
 * 絞り込みはタイトルをタップして選ぶ形に移した（homeFilterMenuItems）。
 */
private fun homeMenuItems(context: Context, controller: Controller): List<MenuItem> {
    val state = controller.state
    val items = mutableListOf<MenuItem>()
    items.add(MenuItem("フィードの更新") {
        if (state.subscribedShows.isEmpty()) {
            controller.toast("購読中の番組がありません")
        } else if (state.refreshing) {
            controller.toast("フィードを更新中です")
        } else {
            controller.toast("フィードを更新しています")
            state.refreshAllFeeds(notify = true)
        }
    })
    items.add(
        MenuItem(
            label = "再生済みを除く",
            checked = state.excludePlayed,
            checkable = true
        ) {
            state.setExcludePlayed(!state.excludePlayed)
            controller.refresh()
        }
    )
    items.add(MenuItem(null))
    items.add(MenuItem("すべて既読にする") {
        // 確認ダイアログは出さず、そのまま実行して件数を知らせる
        // （再生状態やキューは変わらないため）
        val done = state.markAllRead()
        controller.toast(
            if (done > 0) "${done}件を既読にしました"
            else "既読にできる新着がありません"
        )
        if (done > 0) controller.refresh()
    })
    items.add(MenuItem("聞かない分を再生済みにする") {
        val count = state.unplayedNotQueuedCount()
        if (count == 0) {
            controller.toast("再生済みにできるエピソードがありません")
        } else {
            AlertDialog.Builder(context)
                .setTitle("聞かない分を再生済みにしますか")
                .setMessage(
                    "キューに入っていない未再生のエピソード${count}件を" +
                        "再生済みにします。ダウンロード済みのファイルは削除されます。"
                )
                .setPositiveButton("再生済みにする") { _, _ ->
                    val done = state.markUnplayedNotQueuedAsPlayed()
                    controller.toast("${done}件を再生済みにしました")
                    controller.refresh()
                }
                .setNegativeButton("キャンセル", null)
                .show()
        }
    })
    items.add(
        MenuItem(
            label = "自動ダウンロード",
            checked = state.autoDownloadEnabled,
            checkable = true
        ) {
            state.setAutoDownloadEnabled(!state.autoDownloadEnabled)
            controller.refresh()
        }
    )
    items.add(
        MenuItem(
            label = "自動フィード確認",
            checked = state.feedCheckEnabled,
            checkable = true
        ) {
            state.setFeedCheckEnabled(!state.feedCheckEnabled)
            controller.refresh()
        }
    )
    items.add(MenuItem("確認する時間　${state.feedCheckTimeLabel()}") {
        TimePickerDialog(
            context,
            { _, hour, minute ->
                state.setFeedCheckTime(hour, minute)
                controller.refresh()
            },
            state.feedCheckHour,
            state.feedCheckMinute,
            true
        ).show()
    })
    items.add(MenuItem(null))
    items.add(MenuItem("アプリの更新") {
        controller.startAppUpdate()
    })
    return items
}

/** 絞り込み結果が0件のときの案内。 */
private fun emptyFilteredHome(
    context: Context,
    palette: Palette,
    filter: HomeFilter
): View = emptyMessage(
    context, palette,
    if (filter == HomeFilter.NEW_EPISODES) {
        "新着のエピソードはありません"
    } else {
        "「${filter.title}」に当てはまるエピソードはありません"
    },
    if (filter == HomeFilter.NEW_EPISODES) {
        "フィードを更新して新しいエピソードが見つかると、ここに表示されます。" +
            "再生を始める、「すべて既読にする」などで既読になると、" +
            "ここからは消えます。"
    } else {
        "タイトルの左の戻るボタン、またはタイトルをタップして「ホーム（全件）」を" +
            "選ぶと、絞り込みを解除できます。"
    }
)

/** 一覧が空のときの案内（見出し＋説明）。 */
private fun emptyMessage(
    context: Context,
    palette: Palette,
    title: String,
    note: String
): View {
    val box = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(
            palette.dp(context, 32), palette.dp(context, 64),
            palette.dp(context, 32), palette.dp(context, 32)
        )
    }
    box.addView(
        textView(context, palette, title, 16f, palette.text, medium = true)
            .apply { gravity = Gravity.CENTER }
    )
    box.addView(
        textView(context, palette, note, 14f, palette.muted).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.4f)
            setPadding(0, palette.dp(context, 12), 0, 0)
        }
    )
    return box
}

/** 購読がまだ無いときの案内。 */
private fun emptyHome(context: Context, palette: Palette, controller: Controller): View {
    val box = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(
            palette.dp(context, 32), palette.dp(context, 64),
            palette.dp(context, 32), palette.dp(context, 32)
        )
    }
    box.addView(
        textView(context, palette, "まだ購読している番組がありません", 16f, palette.text, medium = true)
            .apply { gravity = Gravity.CENTER }
    )
    val note = textView(
        context, palette,
        "購読タブの追加アイコンから、RSSのURLを入れて番組を購読してください。",
        14f, palette.muted
    ).apply {
        gravity = Gravity.CENTER
        setLineSpacing(0f, 1.4f)
        setPadding(0, palette.dp(context, 12), 0, 0)
    }
    box.addView(note)
    val button = textView(context, palette, "購読タブへ", 15f, palette.onBlue, bold = true).apply {
        background = rounded(palette.blue, 22, context, palette)
        setPadding(
            palette.dp(context, 24), palette.dp(context, 11),
            palette.dp(context, 24), palette.dp(context, 11)
        )
        isClickable = true
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = palette.dp(context, 20) }
        setOnClickListener { controller.showTab(Tab.SUBSCRIBE) }
    }
    box.addView(button)
    return box
}

fun divider(context: Context, palette: Palette): View = View(context).apply {
    setBackgroundColor(palette.border)
    layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        maxOf(1, palette.dp(context, 1) / 2)
    ).apply {
        leftMargin = palette.dp(context, 20)
        rightMargin = palette.dp(context, 20)
    }
}

/**
 * ホームのエピソード行。
 * 状態はバッジなし：途中は再生ボタンの「残り ○ min」表示だけ（進み具合バーは置かない）、
 * 再生済みは行全体を薄く、新着・未再生はデフォルト表示。
 * 番組の画像・番組名・日付の表示位置を押すと番組詳細へ移動し、
 * エピソード名・説明文を押すとエピソード詳細モーダルを表示する。
 * カード内のボタン（再生、キュー、ダウンロード、その他）は従来どおり効く。
 */
private fun homeEpisodeRow(
    context: Context,
    palette: Palette,
    controller: Controller,
    episode: Episode
): View {
    val state = controller.state
    val show = state.showById(episode.showId) ?: return View(context)
    val played = episode.playState == PlayState.PLAYED
    val isCurrent = state.isCurrentEpisode(episode)

    val row = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(
            palette.dp(context, 20), palette.dp(context, 16),
            palette.dp(context, 20), palette.dp(context, 12)
        )
        alpha = if (played && !isCurrent) 0.55f else 1f
    }

    // 番組アートワーク＋番組名＋日付
    val header = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        // 番組の画像・番組名・日付の表示位置で番組詳細へ移動する
        isClickable = true
        isFocusable = true
        setOnClickListener { controller.openShow(show) }
    }
    val shortLabel = show.artLabel.substringBefore("\n")
    header.addView(
        artwork(context, palette, show, 44, label = shortLabel, labelSizeSp = 10f, radiusDp = 7)
    )
    val headerCopy = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(palette.dp(context, 12), 0, 0, 0)
    }
    headerCopy.addView(
        textView(context, palette, show.title, 15f, palette.text, medium = true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
    )
    val date = textView(context, palette, episode.dateLabel, 12f, palette.muted)
    date.setPadding(0, palette.dp(context, 3), 0, 0)
    headerCopy.addView(date)
    header.addView(headerCopy)
    row.addView(header)

    // エピソード名と説明
    val title = textView(context, palette, episode.title, 17f, palette.text, medium = true).apply {
        // 1行に収まらない場合は中間を省略する（「前半…後半」）
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        setLineSpacing(0f, 1.25f)
        setPadding(0, palette.dp(context, 12), 0, 0)
        // エピソード名でエピソード詳細モーダルを表示する
        isClickable = true
        isFocusable = true
        setOnClickListener {
            state.detailEpisodeId = episode.id
            controller.refresh()
        }
    }
    row.addView(title)
    // カードの短い表示は素のテキスト（HTMLタグやリンクは出さない）
    val plainDescription = descriptionPlainText(episode.description)
    if (plainDescription.isNotBlank()) {
        val description = textView(context, palette, plainDescription, 14f, palette.muted).apply {
            setLineSpacing(0f, 1.35f)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, palette.dp(context, 6), 0, 0)
            // 説明文でエピソード詳細モーダルを表示する
            isClickable = true
            isFocusable = true
            setOnClickListener {
                state.detailEpisodeId = episode.id
                controller.refresh()
            }
        }
        row.addView(description)
    }

    // 操作行：時間つき再生ボタン、キュー、ダウンロード、その他
    val actions = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, palette.dp(context, 10), 0, 0)
    }
    actions.addView(playPill(context, palette, controller, episode))

    val spacer = View(context)
    actions.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))

    val inQueue = state.queuedIds.contains(episode.id)
    actions.addView(
        smallIconButton(
            context, palette,
            if (inQueue) R.drawable.ic_queue_checked else R.drawable.ic_queue_add,
            if (inQueue) palette.blue else palette.muted,
            if (inQueue) "キューに追加済み" else "キューに追加"
        ) {
            state.toggleQueue(episode)
            controller.refresh()
        }
    )
    // 右側のボタン同士の隙間をほんの少し広くする（左余白4dp）
    actions.addView(
        downloadButton(context, palette, controller, episode, leftMarginDp = 4)
    )
    actions.addView(
        smallIconButton(
            context, palette,
            R.drawable.ic_more,
            palette.muted,
            "その他の操作",
            leftMarginDp = 4
        ) { anchor ->
            showPopupMenu(anchor, palette, episodeMenuItems(context, controller, episode))
        }
    )
    row.addView(actions)
    return row
}

/**
 * 時間（または残り時間）つきの再生ボタン（ホームのカードと
 * エピソード詳細モーダルで共通）。
 * カードでは、再生済みは再生マークがチェックマークに変わり、横に再生時間を
 * 表示する。押すと未再生に戻す（再生は始めない）。
 * モーダル（detail = true）では形だけカードに合わせ、再生済みのときは
 * 表記を「最初から再生」にして押すと最初から再生できる。
 * 再生中はモーダルでは「一時停止」と表示する。
 */
fun playPill(
    context: Context,
    palette: Palette,
    controller: Controller,
    episode: Episode,
    detail: Boolean = false
): View {
    val state = controller.state
    val isCurrent = state.isCurrentEpisode(episode)
    val playingThis = isCurrent && state.isPlaying
    // カードの再生済みはチェック表示で、押すと未再生に戻す。ただし再生中・読み込み中（再生開始で
    // 未再生に戻るため通常は競合しない）は再生ボタンのままにする。
    // モーダルでは再生済みでも押せる（最初から再生）。
    val played = !detail && episode.playState == PlayState.PLAYED &&
        !playingThis && !(isCurrent && state.isBuffering)
    val playedInDetail = detail && episode.playState == PlayState.PLAYED &&
        !playingThis && !(isCurrent && state.isBuffering)

    val pill = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = roundedBorder(
            if (played) palette.surface2 else palette.bg,
            palette.pillBorder, 22, context, palette
        )
        setPadding(
            palette.dp(context, 15), palette.dp(context, 11),
            palette.dp(context, 17), palette.dp(context, 11)
        )
        isClickable = true
        isFocusable = true
        contentDescription = when {
            played -> "${episode.title}を未再生に戻す"
            playedInDetail -> "${episode.title}を最初から再生"
            else -> "${episode.title}を${if (playingThis) "一時停止" else "再生"}"
        }
        setOnClickListener {
            if (played) {
                // 未再生に戻すだけ（再生は始めない）
                state.markUnplayed(episode)
                controller.refresh()
            } else {
                // 画面更新は再生側の状態変化通知で行われる
                state.toggleEpisode(episode)
            }
        }
    }
    val icon = android.widget.ImageView(context).apply {
        setImageResource(
            when {
                played -> R.drawable.ic_check_circle
                playingThis -> R.drawable.ic_pause
                else -> R.drawable.ic_play
            }
        )
        imageTintList = android.content.res.ColorStateList.valueOf(
            if (played) palette.faint else palette.blue
        )
        layoutParams = LinearLayout.LayoutParams(
            palette.dp(context, 22), palette.dp(context, 22)
        )
    }
    pill.addView(icon)
    val label = when {
        // カードの再生済みは「✓ 48 min」のように、再生時間を表示する
        played && episode.durationMin > 0 -> minutesLabel(episode.durationMin)
        played -> "再生済み"
        // モーダルの再生済みは「最初から再生」
        playedInDetail -> "最初から再生"
        isCurrent && state.isBuffering -> "読み込み中"
        // モーダルの再生中は「一時停止」（カードは残り時間のまま）
        detail && playingThis -> "一時停止"
        isCurrent && state.durationSec > 0 -> {
            val remaining = maxOf(1, (state.durationSec - state.positionSec + 59) / 60)
            remainingLabel(remaining)
        }
        episode.playState == PlayState.IN_PROGRESS && episode.remainingMin > 0 ->
            remainingLabel(episode.remainingMin)
        episode.durationMin > 0 -> minutesLabel(episode.durationMin)
        else -> "再生"
    }
    val labelView = textView(
        context, palette, label, 14f,
        if (played) palette.faint else palette.blue,
        medium = true
    )
    labelView.maxLines = 1
    labelView.setPadding(palette.dp(context, 7), 0, 0, 0)
    pill.addView(labelView)
    return pill
}

/**
 * エピソードの状態操作メニュー（カードの「その他」）。
 * 項目の順番は「エピソードの詳細」「再生済みにする／未再生に戻す」
 * 「キューから外す／キューに入れる」「ダウンロードを削除／ダウンロードする」。
 * 途中のエピソードでは、2番目の位置に「再生済みにする」と
 * 「未再生に戻す」の両方をこの順で並べる。
 * ダウンロード項目の出し分けは downloadMenuItem 参照
 * （ダウンロード中・待ち・再生済みのときは出さない）。
 */
fun episodeMenuItems(
    context: Context,
    controller: Controller,
    episode: Episode
): List<Pair<String, () -> Unit>> {
    val state = controller.state
    val items = mutableListOf<Pair<String, () -> Unit>>()
    items.add("エピソードの詳細" to {
        state.detailEpisodeId = episode.id
        controller.refresh()
    })
    if (episode.playState == PlayState.PLAYED) {
        items.add("未再生に戻す" to {
            state.markUnplayed(episode)
            controller.refresh()
        })
    } else {
        items.add("再生済みにする" to {
            state.markPlayed(episode)
            controller.refresh()
        })
        if (episode.playState == PlayState.IN_PROGRESS) {
            items.add("未再生に戻す" to {
                state.markUnplayed(episode)
                controller.refresh()
            })
        }
    }
    if (state.queuedIds.contains(episode.id)) {
        items.add("キューから外す" to {
            state.toggleQueue(episode)
            controller.refresh()
        })
    } else {
        items.add("キューに入れる" to {
            state.toggleQueue(episode)
            controller.refresh()
        })
    }
    when (downloadMenuItem(
        state.downloadState(episode),
        played = episode.playState == PlayState.PLAYED
    )) {
        DownloadMenuItem.DELETE -> items.add("ダウンロードを削除" to {
            confirmDeleteDownload(context, controller, episode)
        })
        DownloadMenuItem.START -> items.add("ダウンロードする" to {
            // ダウンロードボタンで始めた場合と同じ手動ダウンロード
            // （Wi-Fiに限らない）
            state.startDownload(episode)
            controller.refresh()
        })
        DownloadMenuItem.NONE -> Unit
    }
    items.add(
        (if (state.favoriteIds.contains(episode.id)) {
            "お気に入りから外す"
        } else {
            "お気に入り"
        }) to {
            state.toggleFavorite(episode)
            controller.refresh()
        }
    )
    return items
}
