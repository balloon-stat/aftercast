package com.balloonstat.aftercast.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import com.balloonstat.aftercast.R
import com.balloonstat.aftercast.data.descriptionPlainText
import com.balloonstat.aftercast.model.Episode
import com.balloonstat.aftercast.model.PlayState
import com.balloonstat.aftercast.model.Priority
import com.balloonstat.aftercast.model.Show

/**
 * 番組詳細。大きなアートワーク、番組名、配信者、説明、
 * 購読ボタン、優先順位の設定、エピソード一覧。
 */
fun showScreen(context: Context, palette: Palette, controller: Controller, show: Show): View {
    val state = controller.state
    val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(palette.bg)
    }

    // ヘッダー：戻る、番組、共有
    val header = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            palette.dp(context, 60)
        )
        setPadding(palette.dp(context, 8), 0, palette.dp(context, 8), 0)
    }
    header.addView(
        iconButton(context, palette, R.drawable.ic_arrow_back, palette.text, "戻る") {
            controller.goBack()
        }
    )
    header.addView(
        textView(context, palette, "番組", 19f, palette.text, bold = true),
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )
    header.addView(
        iconButton(context, palette, R.drawable.ic_share, palette.text, "共有") {
            val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(android.content.Intent.EXTRA_SUBJECT, show.title)
                putExtra(android.content.Intent.EXTRA_TEXT, show.feedUrl)
            }
            runCatching {
                context.startActivity(
                    android.content.Intent.createChooser(intent, "番組を共有")
                )
            }
        }
    )
    root.addView(header)

    val scroll = ScrollView(context).apply { isFillViewport = true }
    val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, palette.dp(context, 8), 0, palette.dp(context, 20))
    }

    // 番組ヘッダー
    val showHeader = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(palette.dp(context, 20), 0, palette.dp(context, 20), 0)
    }
    showHeader.addView(
        artwork(context, palette, show, 112, labelSizeSp = 15f, radiusDp = 14)
    )
    val copy = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(palette.dp(context, 16), 0, 0, 0)
    }
    copy.addView(
        textView(context, palette, show.title, 20f, palette.text, bold = true).apply {
            setLineSpacing(0f, 1.25f)
        }
    )
    if (show.publisher.isNotBlank()) {
        val publisher = textView(context, palette, show.publisher, 14f, palette.blue, medium = true)
        publisher.setPadding(0, palette.dp(context, 6), 0, 0)
        copy.addView(publisher)
    }
    if (descriptionPlainText(show.description).isNotBlank()) {
        val description = descriptionTextView(
            context, palette, show.description, 14f, palette.muted
        ).apply {
            setLineSpacing(0f, 1.35f)
            maxLines = 6
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, palette.dp(context, 8), 0, 0)
        }
        copy.addView(description)
    }
    showHeader.addView(
        copy,
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )
    content.addView(showHeader)

    // 購読ボタン
    val actions = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(
            palette.dp(context, 20), palette.dp(context, 18),
            palette.dp(context, 20), 0
        )
    }
    val currentShow = state.shows.firstOrNull { it.id == show.id } ?: show
    val subscribed = currentShow.subscribed
    val archived = currentShow.archived
    // アーカイブ済みの番組では「購読する」を出し、選ぶと購読して
    // アーカイブから外れる。あわせて「アーカイブから外す」ボタンも出す。
    val showAsSubscribed = subscribed && !archived
    val subscribeButton = textView(
        context, palette,
        if (showAsSubscribed) "購読中" else "購読する",
        15f,
        if (showAsSubscribed) palette.blue else palette.onBlue,
        bold = true
    ).apply {
        background = if (showAsSubscribed) {
            roundedBorder(palette.bg, palette.blue, 22, context, palette)
        } else {
            rounded(palette.blue, 22, context, palette)
        }
        gravity = Gravity.CENTER
        setPadding(0, palette.dp(context, 11), 0, palette.dp(context, 11))
        isClickable = true
        setOnClickListener {
            if (showAsSubscribed) {
                state.setSubscribed(show, false)
                controller.toast("購読を解除しました")
            } else {
                state.setSubscribed(show, true)
                if (archived) state.setArchived(show, false)
                controller.toast("購読しました")
            }
            controller.refresh()
        }
    }
    actions.addView(
        subscribeButton,
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )
    if (archived) {
        val unarchiveButton = textView(
            context, palette,
            "アーカイブから外す",
            15f, palette.blue, bold = true
        ).apply {
            background = roundedBorder(palette.bg, palette.blue, 22, context, palette)
            gravity = Gravity.CENTER
            setPadding(0, palette.dp(context, 11), 0, palette.dp(context, 11))
            isClickable = true
            setOnClickListener {
                state.setArchived(show, false)
                controller.toast("アーカイブから外しました")
                controller.refresh()
            }
        }
        actions.addView(
            unarchiveButton,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = palette.dp(context, 12)
            }
        )
    }
    content.addView(actions)

    // 優先順位の設定（最優先／通常／低め）
    val priorityBlock = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(
            palette.dp(context, 20), palette.dp(context, 20),
            palette.dp(context, 20), 0
        )
    }
    priorityBlock.addView(
        textView(context, palette, "優先順位", 15f, palette.text, medium = true)
    )
    val options = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        background = roundedBorder(palette.surface2, palette.border, 22, context, palette)
        setPadding(palette.dp(context, 4), palette.dp(context, 4), palette.dp(context, 4), palette.dp(context, 4))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = palette.dp(context, 10) }
    }
    val currentPriority = state.priorityOf(show)
    Priority.values().forEach { priority ->
        val selected = priority == currentPriority
        val option = textView(
            context, palette,
            priority.label,
            14f,
            if (selected) palette.onBlue else palette.muted,
            bold = selected,
            medium = !selected
        ).apply {
            gravity = Gravity.CENTER
            if (selected) background = rounded(palette.blue, 18, context, palette)
            setPadding(0, palette.dp(context, 9), 0, palette.dp(context, 9))
            isClickable = true
            setOnClickListener {
                state.setPriority(show, priority)
                controller.refresh()
            }
        }
        options.addView(
            option,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
    }
    priorityBlock.addView(options)
    val priorityNote = textView(
        context, palette,
        "優先順位の高い番組から先に再生します。",
        12f, palette.muted
    ).apply {
        setLineSpacing(0f, 1.35f)
        setPadding(0, palette.dp(context, 8), 0, 0)
    }
    priorityBlock.addView(priorityNote)
    content.addView(priorityBlock)

    // エピソード一覧
    val sectionHeading = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(
            palette.dp(context, 20), palette.dp(context, 26),
            palette.dp(context, 20), palette.dp(context, 6)
        )
    }
    sectionHeading.addView(
        textView(context, palette, "エピソード", 18f, palette.text, bold = true),
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )
    content.addView(sectionHeading)

    // エピソード一覧は最初20件まで。「もっと見る」で50件ずつ追加表示する
    // （開く・閉じるの反応を軽くするため。保存自体は全件ある）。
    val episodes = state.episodesOf(show)
    episodes.forEach { episode ->
        content.addView(showEpisodeRow(context, palette, controller, episode))
        content.addView(divider(context, palette))
    }
    val remaining = state.episodeCountOf(show) - episodes.size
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
                    state.showMoreEpisodes()
                    controller.refresh()
                }
            }
        )
        content.addView(moreHolder)
    }

    scroll.addView(content)
    root.addView(
        scroll,
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
    )
    return root
}

/**
 * 番組詳細のエピソード行。左に日付（進み具合バーは置かない）、
 * 再生済みは行全体を薄く表示する。再生ボタンは置かず、行自体を押すと
 * エピソード詳細モーダルが下に出る（再生はモーダルのボタンから。
 * キュー・ダウンロードのボタンはそのまま押せる）。
 * 現在のエピソードはエピソード名を青くして分かるようにする。
 */
private fun showEpisodeRow(
    context: Context,
    palette: Palette,
    controller: Controller,
    episode: Episode
): View {
    val state = controller.state
    val played = episode.playState == PlayState.PLAYED
    val isCurrent = state.isCurrentEpisode(episode)

    val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(
            palette.dp(context, 20), palette.dp(context, 14),
            palette.dp(context, 12), palette.dp(context, 14)
        )
        alpha = if (played && !isCurrent) 0.55f else 1f
        isClickable = true
        isFocusable = true
        contentDescription = "${episode.title}の詳細"
        setOnClickListener {
            // 行タップは詳細モーダル。番組詳細のスクロール位置は
            // 同じ画面の再描画として保たれる（MainActivity.refresh）。
            state.detailEpisodeId = episode.id
            controller.refresh()
        }
    }

    // 日付
    val dateBlock = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(
            palette.dp(context, 44),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }
    dateBlock.addView(
        textView(context, palette, episode.dayLabel, 18f, palette.text, bold = true)
    )
    val month = textView(context, palette, episode.monthLabel, 12f, palette.muted)
    month.setPadding(0, palette.dp(context, 2), 0, 0)
    dateBlock.addView(month)
    row.addView(dateBlock)

    // 本文
    val copy = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(palette.dp(context, 14), 0, palette.dp(context, 8), 0)
    }
    copy.addView(
        textView(
            context, palette,
            if (episode.durationMin > 0) {
                "${episode.dateLabel} ・ ${episode.durationMin}分"
            } else {
                episode.dateLabel
            },
            12f, palette.muted
        )
    )
    val title = textView(
        context, palette, episode.title, 16f,
        if (isCurrent) palette.blue else palette.text,
        medium = true
    ).apply {
        setLineSpacing(0f, 1.25f)
        setPadding(0, palette.dp(context, 5), 0, 0)
    }
    copy.addView(title)
    val plainDescription = descriptionPlainText(episode.description)
    if (plainDescription.isNotBlank()) {
        val description = textView(context, palette, plainDescription, 13f, palette.muted).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.3f)
            setPadding(0, palette.dp(context, 5), 0, 0)
        }
        copy.addView(description)
    }
    row.addView(
        copy,
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )

    // 操作：キュー、ダウンロード状態（再生は詳細モーダルのボタンから）
    val actions = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
    }

    // キューへの出し入れ（古いエピソードも待ちに入れられるようにする）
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

    actions.addView(downloadButton(context, palette, controller, episode))
    row.addView(actions)
    return row
}
