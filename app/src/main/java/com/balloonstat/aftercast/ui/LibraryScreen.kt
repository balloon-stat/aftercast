package com.balloonstat.aftercast.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.balloonstat.aftercast.R
import com.balloonstat.aftercast.data.SampleData

/**
 * ライブラリ。端末内のMP3の番号つきファイル名一覧で、
 * 各行はファイル名と再生ボタンだけ（再生位置バーや時間は出さない）。
 *
 * 現在位置の表示：
 * - 位置だけ示すとき（案B）：再生アイコンと青いファイル名
 * - 実際に再生しているとき（案A）：左の青い線＋薄い青の背景＋動くイコライザー
 */
fun libraryScreen(context: Context, palette: Palette, controller: Controller): View {
    val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(palette.bg)
    }
    root.addView(tabHeader(context, palette, "ライブラリ") {
        controller.toast("メニューは今後の段階で用意します")
    })

    val scroll = ScrollView(context).apply { isFillViewport = true }
    val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, palette.dp(context, 8), 0, palette.dp(context, 20))
    }

    val heading = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(palette.dp(context, 20), 0, palette.dp(context, 20), palette.dp(context, 8))
    }
    heading.addView(
        textView(context, palette, "端末内のMP3", 17f, palette.text, bold = true),
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )
    heading.addView(
        textView(context, palette, "${SampleData.localFiles.size}件", 13f, palette.muted)
    )
    content.addView(heading)

    SampleData.localFiles.forEachIndexed { index, file ->
        content.addView(libraryRow(context, palette, controller, index, file.name))
    }

    val note = textView(
        context, palette,
        "ポッドキャストの待ちがないときに、上から順に再生します。",
        12f, palette.muted
    ).apply {
        setPadding(
            palette.dp(context, 20), palette.dp(context, 16),
            palette.dp(context, 20), 0
        )
    }
    content.addView(note)

    scroll.addView(content)
    root.addView(
        scroll,
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
    )
    return root
}

private fun libraryRow(
    context: Context,
    palette: Palette,
    controller: Controller,
    index: Int,
    fileName: String
): View {
    val state = controller.state
    val playingThis = state.isLibraryCurrent(index) && state.isPlaying
    val positionOnly = state.isLibraryPositionOnly(index)

    val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, palette.dp(context, 6), palette.dp(context, 12), palette.dp(context, 6))
        if (playingThis) setBackgroundColor(palette.blueSoftBg)
        isClickable = true
        contentDescription = fileName
        setOnClickListener {
            // 画面更新は状態変化通知（AppState.toggleLibraryFile）で行われる
            state.toggleLibraryFile(index)
        }
    }

    // 案A：左の青い線（再生していない行では透明にして幅をそろえる）
    val leftBar = View(context).apply {
        setBackgroundColor(if (playingThis) palette.blue else 0x00000000)
        layoutParams = LinearLayout.LayoutParams(
            palette.dp(context, 3),
            palette.dp(context, 44)
        )
    }
    row.addView(leftBar)

    // 番号
    val indexView = textView(
        context, palette,
        "${index + 1}",
        14f,
        if (playingThis || positionOnly) palette.blue else palette.muted,
        medium = true
    ).apply {
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(
            palette.dp(context, 36),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }
    row.addView(indexView)

    // 案A：動くイコライザー（再生中の行だけ。幅は常に確保してずれないようにする）
    val eqHolder = FrameLayout(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            palette.dp(context, 22),
            palette.dp(context, 22)
        )
    }
    if (playingThis) {
        eqHolder.addView(
            EqualizerView(context, palette.blue),
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
    }
    row.addView(eqHolder)

    // ファイル名（案Bでは青くする）
    val nameView = textView(
        context, palette,
        fileName,
        15f,
        if (playingThis || positionOnly) palette.blue else palette.text,
        medium = playingThis || positionOnly
    ).apply {
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        setPadding(palette.dp(context, 12), 0, palette.dp(context, 8), 0)
    }
    row.addView(
        nameView,
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )

    // 再生／一時停止ボタン（案Bでは再生アイコンを青くする）
    val button = FrameLayout(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            palette.dp(context, 48), palette.dp(context, 48)
        )
        isClickable = true
        isFocusable = true
        contentDescription = "$fileName を${if (playingThis) "一時停止" else "再生"}"
        setOnClickListener {
            // 画面更新は状態変化通知（AppState.toggleLibraryFile）で行われる
            state.toggleLibraryFile(index)
        }
    }
    val icon = ImageView(context).apply {
        setImageResource(if (playingThis) R.drawable.ic_pause else R.drawable.ic_play)
        imageTintList = android.content.res.ColorStateList.valueOf(
            if (playingThis || positionOnly) palette.blue else palette.muted
        )
    }
    val iconSize = palette.dp(context, 26)
    button.addView(icon, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
    row.addView(button)

    return row
}
