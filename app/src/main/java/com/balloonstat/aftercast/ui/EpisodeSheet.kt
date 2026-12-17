package com.balloonstat.aftercast.ui

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.balloonstat.aftercast.R
import com.balloonstat.aftercast.model.Episode
import com.balloonstat.aftercast.model.PlayState

/**
 * エピソード詳細モーダル。番組詳細の行を押すと下に出る。
 * アートワーク、エピソード名、番組名、日付と時間、説明文の全文と、
 * 再生／一時停止、キュー、ダウンロード、再生済み／未再生の操作を持つ。
 * 番組詳細のビューは破棄せず上に重ねるので、開閉しても
 * 番組詳細のスクロール位置は変わらない（MainActivity.refresh）。
 * モーダル内のボタンで再描画されるときも、説明文のスクロール位置を保つ。
 */
fun episodeSheet(context: Context, palette: Palette, controller: Controller): View {
    val state = controller.state
    // 状態はDBから読み直した最新のものを使う
    val episode = state.detailEpisode()
    val overlay = FrameLayout(context).apply {
        setBackgroundColor(palette.scrim)
        isClickable = true
        setOnClickListener {
            state.detailEpisodeId = null
            controller.refresh()
        }
    }
    if (episode == null) return overlay

    val show = state.showById(episode.showId)
    val isCurrent = state.isCurrentEpisode(episode)
    val playingThis = isCurrent && state.isPlaying
    val played = episode.playState == PlayState.PLAYED && !playingThis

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

    // 見出し：アートワーク、エピソード名、番組名、閉じる
    val heading = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    if (show != null) {
        heading.addView(
            artwork(context, palette, show, 64, labelSizeSp = 11f, radiusDp = 10)
        )
    }
    val headingCopy = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(palette.dp(context, 14), 0, palette.dp(context, 4), 0)
    }
    headingCopy.addView(
        textView(
            context, palette, episode.title, 18f,
            if (isCurrent) palette.blue else palette.text,
            bold = true
        ).apply { setLineSpacing(0f, 1.25f) }
    )
    if (show != null) {
        val showName = textView(context, palette, show.title, 14f, palette.blue, medium = true)
        showName.setPadding(0, palette.dp(context, 5), 0, 0)
        headingCopy.addView(showName)
    }
    heading.addView(
        headingCopy,
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )
    heading.addView(
        iconButton(context, palette, R.drawable.ic_close, palette.text, "閉じる") {
            state.detailEpisodeId = null
            controller.refresh()
        }
    )
    sheet.addView(heading)

    // 日付と時間、状態
    val metaParts = mutableListOf<String>()
    if (episode.dateLabel.isNotBlank()) metaParts.add(episode.dateLabel)
    if (episode.durationMin > 0) metaParts.add("${episode.durationMin}分")
    when {
        playingThis -> metaParts.add("再生中")
        episode.playState == PlayState.PLAYED -> metaParts.add("再生済み")
        episode.playState == PlayState.IN_PROGRESS && episode.remainingMin > 0 ->
            metaParts.add("残り${episode.remainingMin}分")
    }
    if (metaParts.isNotEmpty()) {
        val meta = textView(
            context, palette, metaParts.joinToString(" ・ "), 13f, palette.muted
        ).apply { setPadding(0, palette.dp(context, 12), 0, 0) }
        sheet.addView(meta)
    }

    // 操作：再生／一時停止、キュー、ダウンロード
    val actions = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, palette.dp(context, 14), 0, 0)
    }
    actions.addView(
        detailPlayPill(context, palette, controller, episode),
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )
    val inQueue = state.queuedIds.contains(episode.id)
    actions.addView(
        smallIconButton(
            context, palette,
            if (inQueue) R.drawable.ic_check_circle else R.drawable.ic_queue_add,
            if (inQueue) palette.blue else palette.muted,
            if (inQueue) "キューに追加済み" else "キューに追加",
            leftMarginDp = 6
        ) {
            state.toggleQueue(episode)
            controller.refresh()
        }
    )
    val downloaded = state.downloadedIds.contains(episode.id)
    actions.addView(
        smallIconButton(
            context, palette,
            if (downloaded) R.drawable.ic_check_circle else R.drawable.ic_download,
            if (downloaded) palette.blue else palette.muted,
            if (downloaded) "ダウンロード済み" else "ダウンロード",
            leftMarginDp = 6
        ) {
            state.toggleDownloaded(episode)
            controller.refresh()
        }
    )
    sheet.addView(actions)

    // 再生済みにする／未再生に戻す
    val stateActionLabel = if (played) "未再生に戻す" else "再生済みにする"
    val stateAction = textView(
        context, palette, stateActionLabel, 15f, palette.blue, medium = true
    ).apply {
        background = roundedBorder(palette.bg, palette.pillBorder, 22, context, palette)
        gravity = Gravity.CENTER
        setPadding(0, palette.dp(context, 11), 0, palette.dp(context, 11))
        isClickable = true
        isFocusable = true
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = palette.dp(context, 10) }
        setOnClickListener {
            if (played) state.markUnplayed(episode) else state.markPlayed(episode)
            controller.refresh()
        }
    }
    sheet.addView(stateAction)
    if (episode.playState == PlayState.IN_PROGRESS && !played) {
        // 途中から未再生に戻す操作も選べるようにする（ホームの「その他」と同じ）
        val unplayedAction = textView(
            context, palette, "未再生に戻す", 15f, palette.blue, medium = true
        ).apply {
            background = roundedBorder(palette.bg, palette.pillBorder, 22, context, palette)
            gravity = Gravity.CENTER
            setPadding(0, palette.dp(context, 11), 0, palette.dp(context, 11))
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = palette.dp(context, 10) }
            setOnClickListener {
                state.markUnplayed(episode)
                controller.refresh()
            }
        }
        sheet.addView(unplayedAction)
    }

    // 説明文の全文（長い場合はモーダル内をスクロール）
    if (episode.description.isNotBlank()) {
        val scroll = MaxHeightScrollView(context, palette.dp(context, 360)).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = palette.dp(context, 16) }
        }
        val description = textView(
            context, palette, episode.description, 14f, palette.text
        ).apply { setLineSpacing(0f, 1.45f) }
        scroll.addView(description)
        sheet.addView(scroll)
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

/**
 * モーダルの再生／一時停止ボタン。
 * 途中は「残り○分」、再生済みは「最初から再生」で、ホームの
 * チェックマーク無効ボタンとは違いこちらは再生できる。
 */
private fun detailPlayPill(
    context: Context,
    palette: Palette,
    controller: Controller,
    episode: Episode
): View {
    val state = controller.state
    val isCurrent = state.isCurrentEpisode(episode)
    val playingThis = isCurrent && state.isPlaying
    val label = when {
        isCurrent && state.isBuffering -> "読み込み中"
        playingThis -> "一時停止"
        episode.playState == PlayState.PLAYED -> "最初から再生"
        isCurrent && state.durationSec > 0 -> {
            val remaining = maxOf(1, (state.durationSec - state.positionSec + 59) / 60)
            "残り${remaining}分"
        }
        episode.playState == PlayState.IN_PROGRESS && episode.remainingMin > 0 ->
            "残り${episode.remainingMin}分"
        episode.durationMin > 0 -> "${episode.durationMin}分"
        else -> "再生"
    }
    val pill = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        background = rounded(palette.blue, 22, context, palette)
        setPadding(0, palette.dp(context, 13), 0, palette.dp(context, 13))
        isClickable = true
        isFocusable = true
        contentDescription = "${episode.title}を${if (playingThis) "一時停止" else "再生"}"
        setOnClickListener {
            // 画面更新は再生側の状態変化通知で行われる
            state.toggleEpisode(episode)
        }
    }
    val icon = ImageView(context).apply {
        setImageResource(if (playingThis) R.drawable.ic_pause else R.drawable.ic_play)
        imageTintList = ColorStateList.valueOf(palette.onBlue)
        layoutParams = LinearLayout.LayoutParams(
            palette.dp(context, 24), palette.dp(context, 24)
        )
    }
    pill.addView(icon)
    val labelView = textView(context, palette, label, 15f, palette.onBlue, bold = true)
    labelView.setPadding(palette.dp(context, 8), 0, 0, 0)
    pill.addView(labelView)
    return pill
}

/** 高さに上限のあるScrollView（説明文が短いときはその高さに収まる）。 */
private class MaxHeightScrollView(
    context: Context,
    private val maxHeightPx: Int
) : ScrollView(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val capped = MeasureSpec.makeMeasureSpec(maxHeightPx, MeasureSpec.AT_MOST)
        super.onMeasure(widthMeasureSpec, capped)
    }
}
