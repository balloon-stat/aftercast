package com.balloonstat.aftercast.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import com.balloonstat.aftercast.R

/**
 * ミニプレイヤー（初期の形、2026-12-18に見本を承認）。
 * 画面幅いっぱいの平らなバーで、背景は下部タブと同じ色。
 * 左にアートワーク、中央にエピソード名と番組名、右に再生／一時停止だけを置き、
 * 下端に細い進み具合バーを置く。
 * バー自体を押すと再生画面へ移り、再生／一時停止を押したときは移らない。
 */
fun miniPlayer(context: Context, palette: Palette, controller: Controller): View {
    val state = controller.state
    val show = state.currentArtShow

    val bar = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(palette.miniBg)
        isClickable = true
        contentDescription = "再生画面を開く"
        setOnClickListener { controller.openPlayer() }
    }

    val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(
            palette.dp(context, 14), palette.dp(context, 10),
            palette.dp(context, 8), palette.dp(context, 10)
        )
    }

    val shortLabel = show.artLabel.substringBefore("\n")
    row.addView(
        artwork(context, palette, show, 56, label = shortLabel, labelSizeSp = 12f, radiusDp = 10)
    )

    val copy = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(palette.dp(context, 12), 0, palette.dp(context, 8), 0)
    }
    copy.addView(
        textView(context, palette, state.currentTitle, 17f, palette.miniText, medium = true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
    )
    val showName = textView(
        context, palette,
        if (state.isBuffering) "読み込み中…" else state.currentShowName,
        14f, palette.miniMuted
    ).apply {
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(0, palette.dp(context, 4), 0, 0)
    }
    copy.addView(showName)
    row.addView(
        copy,
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )

    // 再生／一時停止（青いアイコンのみ、押しても再生画面へは移らない）
    val playButton = FrameLayout(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            palette.dp(context, 60), palette.dp(context, 60)
        )
        isClickable = true
        isFocusable = true
        contentDescription = if (state.isPlaying) "一時停止" else "再生"
        setOnClickListener {
            // 画面更新は再生側の状態変化通知で行われる
            state.togglePlayPause()
        }
    }
    val icon = ImageView(context).apply {
        setImageResource(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        imageTintList = android.content.res.ColorStateList.valueOf(palette.blue)
    }
    val iconSize = palette.dp(context, 36)
    playButton.addView(icon, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
    row.addView(playButton)

    bar.addView(row)

    // 下端の進み具合バー（薄い青の地に青、再生中は位置に追随する）
    val progress = ProgressLineView(context, palette.miniTrack, palette.blue).apply {
        fraction = state.progress
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            palette.dp(context, 3)
        )
    }
    val ticker = object : Runnable {
        override fun run() {
            progress.fraction = state.progress
            progress.postDelayed(this, 500)
        }
    }
    progress.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            progress.post(ticker)
        }

        override fun onViewDetachedFromWindow(v: View) {
            progress.removeCallbacks(ticker)
        }
    })
    bar.addView(progress)

    return bar
}
