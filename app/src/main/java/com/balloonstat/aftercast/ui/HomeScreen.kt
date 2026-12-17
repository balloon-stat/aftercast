package com.balloonstat.aftercast.ui

import android.app.AlertDialog
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import com.balloonstat.aftercast.R
import com.balloonstat.aftercast.home.HomeFilter
import com.balloonstat.aftercast.model.Episode
import com.balloonstat.aftercast.model.PlayState

/**
 * ホーム。ヘッダーの下からすぐエピソード一覧が始まる
 * （「購読中」の行や大きなアートワークは置かない）。
 * 購読中番組のエピソードを新しい順に表示する
 * （「キュー」絞り込みのときだけキューの順番）。
 * 右上のメニューには、フィードの更新、絞り込み（どれか1つだけオン）、
 * すべて再生済みにする、を置く。
 * 絞り込み中はタイトル自体がその名前（新着／ダウンロード／キュー）になり、
 * タイトルの左の戻るボタンで解除してホームに戻れる。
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
            } else null
        ) { anchor ->
            showCheckablePopupMenu(anchor, palette, homeMenuItems(context, controller))
        }
    )

    val scroll = ScrollView(context).apply {
        isFillViewport = true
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
    scroll.addView(list)
    root.addView(
        scroll,
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        )
    )
    return root
}

/**
 * ホーム右上メニューの項目。
 * フィードの更新／絞り込み3項目（どれか1つだけオン、もう一度押すと解除）／
 * すべて再生済みにする、の順で、区切り線で分ける。
 */
private fun homeMenuItems(
    context: Context,
    controller: Controller
): List<MenuItem> {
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
    items.add(MenuItem(null))
    HomeFilter.values().forEach { filter ->
        items.add(
            MenuItem(
                label = filter.menuLabel,
                checked = state.homeFilter == filter,
                checkable = true
            ) {
                state.toggleHomeFilter(filter)
                controller.refresh()
            }
        )
    }
    items.add(MenuItem(null))
    items.add(MenuItem("すべて再生済みにする") {
        confirmMarkAllPlayed(context, controller)
    })
    return items
}

/**
 * 「すべて再生済みにする」の確認。
 * 件数を示して確認してから実行する。対象が無いときはその旨を知らせる。
 */
private fun confirmMarkAllPlayed(context: Context, controller: Controller) {
    val state = controller.state
    val count = state.markAllPlayedTargetCount()
    if (count == 0) {
        controller.toast("再生済みにできるエピソードがありません")
        return
    }
    AlertDialog.Builder(context)
        .setTitle("すべて再生済みにしますか")
        .setMessage(
            "購読中番組のエピソードのうち、キューに入っているものを除く" +
                "${count}件を再生済みにします。途中まで聞いた位置は消えます。" +
                "キューに入っているものと再生中のエピソードは対象外です。"
        )
        .setPositiveButton("再生済みにする") { _, _ ->
            val done = state.markAllPlayedExceptQueued()
            controller.toast("${done}件を再生済みにしました")
            controller.refresh()
        }
        .setNegativeButton("キャンセル", null)
        .show()
}

/** 絞り込み結果が0件のときの案内。 */
private fun emptyFilteredHome(
    context: Context,
    palette: Palette,
    filter: HomeFilter
): View = emptyMessage(
    context, palette,
    "「${filter.title}」に当てはまるエピソードはありません",
    "タイトルの左の戻るボタン、または右上のメニューで「${filter.menuLabel}」を" +
        "もう一度選ぶと、絞り込みを解除できます。"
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
 * 状態はバッジなし：途中は再生ボタンの「残り○分」表示だけ（進み具合バーは置かない）、
 * 再生済みは行全体を薄く、新着・未再生はデフォルト表示。
 * カード本体（テキストやアートワーク）を押しても何もしない。
 * 操作はカード内のボタン（再生、キュー、ダウンロード、その他）だけ。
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
        // カード本体を押しても何もしない（番組詳細は開かない）
    }

    // 番組アートワーク＋番組名＋日付
    val header = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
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
        setLineSpacing(0f, 1.25f)
        setPadding(0, palette.dp(context, 12), 0, 0)
    }
    row.addView(title)
    if (episode.description.isNotBlank()) {
        val description = textView(context, palette, episode.description, 14f, palette.muted).apply {
            setLineSpacing(0f, 1.35f)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, palette.dp(context, 6), 0, 0)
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
            if (inQueue) R.drawable.ic_check_circle else R.drawable.ic_queue_add,
            if (inQueue) palette.blue else palette.muted,
            if (inQueue) "キューに追加済み" else "キューに追加"
        ) {
            state.toggleQueue(episode)
            controller.refresh()
        }
    )
    val downloaded = state.downloadedIds.contains(episode.id)
    // 右側のボタン同士の隙間をほんの少し広くする（左余白4dp）
    actions.addView(
        smallIconButton(
            context, palette,
            if (downloaded) R.drawable.ic_check_circle else R.drawable.ic_download,
            if (downloaded) palette.blue else palette.muted,
            if (downloaded) "ダウンロード済み" else "ダウンロード",
            leftMarginDp = 4
        ) {
            state.toggleDownloaded(episode)
            controller.refresh()
        }
    )
    actions.addView(
        smallIconButton(
            context, palette,
            R.drawable.ic_more,
            palette.muted,
            "その他の操作",
            leftMarginDp = 4
        ) { anchor ->
            showPopupMenu(anchor, palette, episodeMenuItems(controller, episode))
        }
    )
    row.addView(actions)
    return row
}

/**
 * 時間（または残り時間）つきの再生ボタン。
 * 再生済みはチェックマークだけの表示にして無効にする（押しても再生しない）。
 * 再び聞きたい場合は番組詳細の行から詳細モーダルを開くか、「その他」で未再生に戻す。
 */
fun playPill(
    context: Context,
    palette: Palette,
    controller: Controller,
    episode: Episode
): View {
    val state = controller.state
    val isCurrent = state.isCurrentEpisode(episode)
    val playingThis = isCurrent && state.isPlaying
    // 再生済みは無効表示。ただし再生中・読み込み中（再生開始で未再生に戻るため
    // 通常は競合しない）は再生ボタンのままにする。
    val played = episode.playState == PlayState.PLAYED &&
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
        isClickable = !played
        isFocusable = !played
        isEnabled = !played
        contentDescription = if (played) {
            "${episode.title}は再生済み"
        } else {
            "${episode.title}を${if (playingThis) "一時停止" else "再生"}"
        }
        if (!played) {
            setOnClickListener {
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
    if (!played) {
        val label = when {
            isCurrent && state.isBuffering -> "読み込み中"
            isCurrent && state.durationSec > 0 -> {
                val remaining = maxOf(1, (state.durationSec - state.positionSec + 59) / 60)
                "残り${remaining}分"
            }
            episode.playState == PlayState.IN_PROGRESS && episode.remainingMin > 0 ->
                "残り${episode.remainingMin}分"
            episode.durationMin > 0 -> "${episode.durationMin}分"
            else -> "再生"
        }
        val labelView = textView(context, palette, label, 14f, palette.blue, medium = true)
        labelView.setPadding(palette.dp(context, 7), 0, 0, 0)
        pill.addView(labelView)
    }
    return pill
}

/**
 * エピソードの状態操作メニュー（カードの「その他」）。
 * キューへの出し入れと、再生済み／未再生の切り替えだけを行う。
 */
fun episodeMenuItems(
    controller: Controller,
    episode: Episode
): List<Pair<String, () -> Unit>> {
    val state = controller.state
    val items = mutableListOf<Pair<String, () -> Unit>>()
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
    return items
}
