package com.balloonstat.aftercast.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import com.balloonstat.aftercast.R
import com.balloonstat.aftercast.data.descriptionPlainText
import com.balloonstat.aftercast.model.Episode
import com.balloonstat.aftercast.model.PlayState

/**
 * エピソード詳細モーダル。番組詳細の行を押すと下に出る。
 * アートワーク、エピソード名、番組名、日付と時間、説明文の全文と、
 * 再生／一時停止、キュー、ダウンロードの操作を持つ。
 * 再生済みにする／未再生に戻すはモーダルには置かず、カードの
 * 「その他」メニューで行う（0.9-step9e）。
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

    // 番組画像・エピソード名・番組名のタップで、モーダルを閉じて
    // 番組画面へ移る。既にその番組画面の上に開いている場合は
    // モーダルを閉じるだけにして、スクロール位置を保つ。
    val openShow: () -> Unit = {
        if (show != null) {
            if (state.screen == Screen.SHOW && state.currentShow?.id == show.id) {
                state.detailEpisodeId = null
                controller.refresh()
            } else {
                controller.openShow(show)
            }
        }
    }
    fun View.tapToShow(): View = apply {
        isClickable = true
        isFocusable = true
        contentDescription = "番組画面を開く"
        setOnClickListener { openShow() }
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

    // 見出し：アートワーク、エピソード名、番組名、閉じる
    val heading = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    if (show != null) {
        heading.addView(
            artwork(context, palette, show, 64, labelSizeSp = 11f, radiusDp = 10)
                .tapToShow()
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
        ).apply { setLineSpacing(0f, 1.25f) }.tapToShow()
    )
    if (show != null) {
        val showName = textView(context, palette, show.title, 14f, palette.blue, medium = true)
        showName.setPadding(0, palette.dp(context, 5), 0, palette.dp(context, 4))
        headingCopy.addView(showName.tapToShow())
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
            metaParts.add(remainingLabel(episode.remainingMin))
    }
    if (metaParts.isNotEmpty()) {
        val meta = textView(
            context, palette, metaParts.joinToString(" ・ "), 13f, palette.muted
        ).apply { setPadding(0, palette.dp(context, 12), 0, 0) }
        sheet.addView(meta)
    }

    // 操作：再生／一時停止、キュー、ダウンロード、お気に入り
    val actions = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, palette.dp(context, 14), 0, 0)
    }
    // 再生ボタンはカードと同じ形・幅（表記に合わせた幅。共通の playPill）。
    // 再生済みのときだけ表記が「最初から再生」になる
    actions.addView(playPill(context, palette, controller, episode, detail = true))
    actions.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
    val inQueue = state.queuedIds.contains(episode.id)
    actions.addView(
        smallIconButton(
            context, palette,
            if (inQueue) R.drawable.ic_queue_checked else R.drawable.ic_queue_add,
            if (inQueue) palette.blue else palette.muted,
            if (inQueue) "キューに追加済み" else "キューに追加",
            leftMarginDp = 6
        ) {
            state.toggleQueue(episode)
            controller.refresh()
        }
    )
    actions.addView(
        downloadButton(context, palette, controller, episode, leftMarginDp = 6)
    )
    actions.addView(
        favoriteButton(context, palette, controller, episode, leftMarginDp = 6)
    )
    sheet.addView(actions)

    // 説明文の全文（長い場合はモーダル内をスクロール）
    if (descriptionPlainText(episode.description).isNotBlank()) {
        val scroll = MaxHeightScrollView(
            context,
            (context.resources.displayMetrics.heightPixels * 0.7f).toInt()
        ).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = palette.dp(context, 16) }
        }
        val description = descriptionTextView(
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
