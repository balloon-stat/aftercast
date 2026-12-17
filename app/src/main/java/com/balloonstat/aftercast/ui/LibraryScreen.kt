package com.balloonstat.aftercast.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.balloonstat.aftercast.R
import com.balloonstat.aftercast.model.LibraryFile

/**
 * ライブラリ。選んだフォルダ直下のMP3・m4aの番号つきファイル名一覧で、
 * 各行はファイル名と再生ボタンだけ（再生位置バーや時間は出さない）。
 * 並びはファイル名の自然順（数字は数値として比べる）。
 * フォルダは右上のメニューの「フォルダを選ぶ」で選び、未選択のときは
 * 案内と選択ボタンを表示する。一覧はタブを開いたときに読み直す。
 *
 * 現在位置の表示：
 * - 位置だけ示すとき（案B）：再生アイコンと青いファイル名
 * - 実際に再生しているとき（案A）：左の青い線＋薄い青の背景＋動くイコライザー
 */
fun libraryScreen(context: Context, palette: Palette, controller: Controller): View {
    val state = controller.state
    val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(palette.bg)
    }
    root.addView(tabHeader(context, palette, "ライブラリ") { anchor ->
        showPopupMenu(anchor, palette, listOf(
            "フォルダを選ぶ" to { controller.pickLibraryFolder() }
        ))
    })

    val scroll = ScrollView(context).apply { isFillViewport = true }
    val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, palette.dp(context, 8), 0, palette.dp(context, 20))
    }

    when {
        state.libraryFolderUri == null -> {
            content.addView(libraryGuidance(
                context, palette, controller,
                "フォルダが選ばれていません。",
                "フォルダを選ぶと、その直下にあるMP3とm4aファイルを表示します。" +
                    "ポッドキャストの待ちがないときに、上から順に再生します。",
                "フォルダを選ぶ"
            ))
        }
        state.libraryFolderUnreadable -> {
            content.addView(libraryGuidance(
                context, palette, controller,
                "フォルダを開けませんでした。",
                "フォルダが移動・削除されたか、アクセス許可が失われています。" +
                    "フォルダを選び直してください。",
                "フォルダを選び直す"
            ))
        }
        else -> {
            val heading = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(palette.dp(context, 20), 0, palette.dp(context, 20), palette.dp(context, 8))
            }
            heading.addView(
                textView(
                    context, palette,
                    state.libraryFolderName ?: "ライブラリ",
                    17f, palette.text, bold = true
                ).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            heading.addView(
                textView(context, palette, "${state.libraryFiles.size}件", 13f, palette.muted)
            )
            content.addView(heading)

            if (state.libraryFiles.isEmpty()) {
                content.addView(libraryGuidance(
                    context, palette, controller,
                    "音声ファイルがありません。",
                    "このフォルダの直下にMP3・m4aファイルがありません" +
                        "（サブフォルダの中は含めません）。",
                    "フォルダを選び直す"
                ))
            } else {
                state.libraryFiles.forEachIndexed { index, file ->
                    content.addView(libraryRow(context, palette, controller, index, file))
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
            }
        }
    }

    scroll.addView(content)
    root.addView(
        scroll,
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
    )
    return root
}

/** 未選択・読めない・ファイルが無いときの案内とフォルダ選択ボタン。 */
private fun libraryGuidance(
    context: Context,
    palette: Palette,
    controller: Controller,
    title: String,
    body: String,
    buttonLabel: String
): View {
    val holder = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(
            palette.dp(context, 32), palette.dp(context, 48),
            palette.dp(context, 32), palette.dp(context, 16)
        )
    }
    holder.addView(
        textView(context, palette, title, 17f, palette.text, bold = true).apply {
            gravity = Gravity.CENTER
        }
    )
    holder.addView(
        textView(context, palette, body, 14f, palette.muted).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.4f)
            setPadding(0, palette.dp(context, 12), 0, 0)
        }
    )
    holder.addView(
        textView(context, palette, buttonLabel, 15f, palette.blue, bold = true).apply {
            background = roundedBorder(palette.bg, palette.blue, 22, context, palette)
            gravity = Gravity.CENTER
            setPadding(
                palette.dp(context, 28), palette.dp(context, 11),
                palette.dp(context, 28), palette.dp(context, 11)
            )
            isClickable = true
            isFocusable = true
            contentDescription = buttonLabel
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = palette.dp(context, 24) }
            setOnClickListener { controller.pickLibraryFolder() }
        }
    )
    return holder
}

private fun libraryRow(
    context: Context,
    palette: Palette,
    controller: Controller,
    index: Int,
    file: LibraryFile
): View {
    val state = controller.state
    val fileName = file.name
    val playingThis = state.isLibraryCurrent(file) && state.isPlaying
    val positionOnly = state.isLibraryPositionOnly(file)

    val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, palette.dp(context, 6), palette.dp(context, 12), palette.dp(context, 6))
        if (playingThis) setBackgroundColor(palette.blueSoftBg)
        isClickable = true
        contentDescription = fileName
        setOnClickListener {
            // 画面更新は状態変化通知（AppState.toggleLibraryFile）で行われる
            state.toggleLibraryFile(file)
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
            state.toggleLibraryFile(file)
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
