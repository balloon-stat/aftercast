package com.balloonstat.aftercast.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.balloonstat.aftercast.R
import com.balloonstat.aftercast.model.PlayState
import com.balloonstat.aftercast.queue.QueueItem

/**
 * キュー（待ち一覧）シート。再生画面の「キュー」から下に出る。
 * 待ちを再生される順序どおりに並べ、番組名・優先順位も示す。
 * 行を押すとそのエピソードを手動で再生する（優先度より優先）。
 * 右の×でキューから外せる（停止位置も忘れる）。
 */
fun queueSheet(context: Context, palette: Palette, controller: Controller): View {
    val state = controller.state
    val overlay = FrameLayout(context).apply {
        setBackgroundColor(palette.scrim)
        isClickable = true
        setOnClickListener {
            state.queueSheetOpen = false
            controller.refresh()
        }
    }

    val sheet = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(palette.bg, 20, context, palette)
        setPadding(
            palette.dp(context, 20), palette.dp(context, 10),
            palette.dp(context, 20), palette.dp(context, 16)
        )
        isClickable = true
    }

    // つまみ
    val handle = View(context).apply {
        background = rounded(palette.border, 3, context, palette)
        layoutParams = LinearLayout.LayoutParams(
            palette.dp(context, 40), palette.dp(context, 4)
        ).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = palette.dp(context, 14)
        }
    }
    sheet.addView(handle)

    val queue = state.waitingQueue()

    val heading = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    heading.addView(
        textView(context, palette, "キュー", 19f, palette.text, bold = true),
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )
    heading.addView(
        textView(context, palette, "待ち${queue.size}件", 13f, palette.muted)
    )
    heading.addView(
        iconButton(context, palette, R.drawable.ic_close, palette.text, "閉じる") {
            state.queueSheetOpen = false
            controller.refresh()
        }
    )
    sheet.addView(heading)

    val note = textView(
        context, palette,
        "優先順位の高い順、同じ優先順位の中ではキューに入れた順に再生します。",
        12f, palette.muted
    ).apply { setPadding(0, palette.dp(context, 4), 0, palette.dp(context, 8)) }
    sheet.addView(note)

    if (queue.isEmpty()) {
        val empty = textView(
            context, palette,
            "待ちのエピソードはありません。\nエピソードのキュー追加ボタンで待ちに入れられます。",
            14f, palette.muted
        ).apply {
            setLineSpacing(0f, 1.4f)
            setPadding(0, palette.dp(context, 16), 0, palette.dp(context, 20))
        }
        sheet.addView(empty)
    } else {
        val scroll = ScrollView(context)
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        // 一覧が長くなりすぎないよう表示は先頭200件まで
        queue.take(200).forEachIndexed { index, item ->
            list.addView(queueRow(context, palette, controller, index + 1, item))
            list.addView(divider(context, palette))
        }
        if (queue.size > 200) {
            val more = textView(
                context, palette,
                "ほか${queue.size - 200}件（先頭200件まで表示）",
                13f, palette.muted
            ).apply { setPadding(0, palette.dp(context, 12), 0, palette.dp(context, 8)) }
            list.addView(more)
        }
        scroll.addView(list)
        sheet.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                palette.dp(context, 420)
            )
        )
    }

    overlay.addView(
        sheet,
        FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        )
    )
    return overlay
}

/** 待ち一覧の1行。順番、アートワーク、エピソード名、番組名と優先順位、×ボタン。 */
private fun queueRow(
    context: Context,
    palette: Palette,
    controller: Controller,
    order: Int,
    item: QueueItem
): View {
    val state = controller.state
    val episode = item.episode
    val show = item.show
    val isCurrent = state.isCurrentEpisode(episode)
    val playingThis = isCurrent && state.isPlaying

    val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, palette.dp(context, 10), 0, palette.dp(context, 10))
        if (isCurrent) {
            background = rounded(palette.blueSoftBg, 12, context, palette)
            setPadding(
                palette.dp(context, 10), palette.dp(context, 10),
                palette.dp(context, 4), palette.dp(context, 10)
            )
        }
        isClickable = true
        isFocusable = true
        contentDescription = "${episode.title}を${if (playingThis) "一時停止" else "再生"}"
        setOnClickListener {
            // 行タップは手動再生（優先度より優先）。シートは閉じる。
            state.queueSheetOpen = false
            // 画面更新（シートを閉じる分も含む）は再生側の状態変化通知で行われる
            state.toggleEpisode(episode)
        }
    }

    val orderView = textView(
        context, palette, order.toString(), 14f,
        if (isCurrent) palette.blue else palette.muted,
        bold = isCurrent, medium = !isCurrent
    ).apply {
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(
            palette.dp(context, 32),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }
    row.addView(orderView)

    val shortLabel = show.artLabel.substringBefore("\n")
    row.addView(
        artwork(context, palette, show, 44, label = shortLabel, labelSizeSp = 10f, radiusDp = 7)
    )

    val copy = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(palette.dp(context, 12), 0, palette.dp(context, 4), 0)
    }
    copy.addView(
        textView(context, palette, episode.title, 15f, palette.text, medium = true).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.25f)
        }
    )
    val detailParts = mutableListOf(show.title, show.priority.label)
    if (episode.dateLabel.isNotBlank()) detailParts.add(episode.dateLabel)
    when {
        playingThis -> detailParts.add("再生中")
        isCurrent -> detailParts.add("現在")
        episode.playState == PlayState.IN_PROGRESS && episode.remainingMin > 0 ->
            detailParts.add("残り${episode.remainingMin}分")
        episode.durationMin > 0 -> detailParts.add("${episode.durationMin}分")
    }
    val detail = textView(
        context, palette,
        detailParts.joinToString(" ・ "),
        12f,
        if (isCurrent) palette.blue else palette.muted,
        medium = isCurrent
    ).apply {
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(0, palette.dp(context, 4), 0, 0)
    }
    copy.addView(detail)
    row.addView(
        copy,
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )

    // キューから外す（停止位置も忘れる）。再生中のものも外せる。
    val remove = FrameLayout(context).apply {
        val size = palette.dp(context, 44)
        layoutParams = LinearLayout.LayoutParams(size, size)
        isClickable = true
        isFocusable = true
        contentDescription = "${episode.title}をキューから外す"
        setOnClickListener {
            state.toggleQueue(episode)
            controller.refresh()
        }
    }
    val removeIcon = ImageView(context).apply {
        setImageResource(R.drawable.ic_close)
        imageTintList = android.content.res.ColorStateList.valueOf(palette.muted)
    }
    val removeIconSize = palette.dp(context, 20)
    remove.addView(
        removeIcon,
        FrameLayout.LayoutParams(removeIconSize, removeIconSize, Gravity.CENTER)
    )
    row.addView(remove)
    return row
}
