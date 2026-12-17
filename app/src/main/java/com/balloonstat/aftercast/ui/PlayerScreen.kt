package com.balloonstat.aftercast.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import com.balloonstat.aftercast.R

/**
 * 再生画面。大きなアートワーク、シークバー、再生速度、
 * 10秒戻る／再生・一時停止／30秒進む、スリープタイマー、
 * キュー・保存・共有・詳細、エピソードの説明。
 * ライブラリのファイルでは、フォルダ名とファイル名を表示し、
 * 下段の道具は「キュー」だけにする（保存・共有・詳細はエピソード用）。
 * この画面ではミニプレイヤーと下部タブを隠す（MainActivity側）。
 * 実際の再生に連動する。
 */
fun playerScreen(context: Context, palette: Palette, controller: Controller): View {
    val state = controller.state
    val show = state.currentArtShow

    val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(palette.bg)
    }

    // ヘッダー：閉じる、再生中＋番組名、その他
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
        iconButton(context, palette, R.drawable.ic_chevron_down, palette.text, "閉じる") {
            controller.goBack()
        }
    )
    val headerCopy = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
    }
    headerCopy.addView(
        textView(context, palette, "再生中", 12f, palette.muted).apply {
            gravity = Gravity.CENTER
        }
    )
    headerCopy.addView(
        textView(context, palette, state.currentShowName, 15f, palette.text, bold = true).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
    )
    header.addView(
        headerCopy,
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )
    header.addView(
        iconButton(context, palette, R.drawable.ic_more, palette.text, "その他の操作") {
            controller.toast("その他の操作は今後の段階で用意します")
        }
    )
    root.addView(header)

    val scroll = ScrollView(context).apply { isFillViewport = true }
    val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(
            palette.dp(context, 24), palette.dp(context, 12),
            palette.dp(context, 24), palette.dp(context, 28)
        )
    }

    // 大きなアートワーク（画面幅に合わせて上限を決める）
    val screenWidthDp = context.resources.displayMetrics.widthPixels /
        context.resources.displayMetrics.density
    val artSize = minOf(300, (screenWidthDp - 48).toInt()).coerceAtLeast(200)
    content.addView(
        artwork(context, palette, show, artSize, labelSizeSp = 30f, radiusDp = 16)
    )

    // タイトルと番組名
    val title = textView(context, palette, state.currentTitle, 21f, palette.text, bold = true).apply {
        gravity = Gravity.CENTER
        setLineSpacing(0f, 1.3f)
        setPadding(0, palette.dp(context, 24), 0, 0)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }
    content.addView(title)
    val showName = textView(context, palette, state.currentShowName, 15f, palette.muted).apply {
        gravity = Gravity.CENTER
        setPadding(0, palette.dp(context, 8), 0, 0)
    }
    content.addView(showName)

    // シークバーと再生時間
    val currentTime = textView(
        context, palette, formatTime(state.positionSec), 13f, palette.muted
    )
    val seekBar = SeekBar(context).apply {
        max = maxOf(1, state.durationSec)
        progress = state.positionSec
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = palette.dp(context, 20) }
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    currentTime.text = formatTime(progress)
                }
            }

            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) {
                state.seekTo(progress)
            }
        })
    }
    content.addView(seekBar)

    val timeRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }
    timeRow.addView(
        currentTime,
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )
    val totalTime = textView(context, palette, formatTime(state.durationSec), 13f, palette.muted)
    timeRow.addView(totalTime)
    content.addView(timeRow)

    // 操作列：再生速度、10秒戻る、再生／一時停止、30秒進む、スリープタイマー。
    // 再生ボタンの中央が画面の横方向の真ん中に来るよう、左右のボタン群を
    // 同じ重み（weight 1）の領域に入れて対称に置く。左右の領域が同じ幅に
    // なるため、画面幅によらず再生ボタンは中央に来る。
    // ボタンの間隔は、再生速度−10秒戻る／30秒進む−スリープタイマーが6dp、
    // 10秒戻る−再生／再生−30秒進むが16dp（間隔を広げるため、
    // 両脇のボタンのタップ範囲は56dpから48dpにした。アイコンの大きさは同じ）。
    val controls = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = palette.dp(context, 18) }
    }
    val leftControls = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        )
    }
    val rightControls = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        )
    }

    fun speedLabel(): String {
        val speed = state.speeds[state.speedIndex]
        return if (speed == 1.0f) "1.0×" else "${speed}×".replace(".0×", "×")
    }
    val speedButton = textView(
        context, palette, speedLabel(), 15f, palette.text, bold = true
    ).apply {
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(
            palette.dp(context, 48), palette.dp(context, 48)
        )
        isClickable = true
        contentDescription = "再生速度"
        setOnClickListener {
            state.cycleSpeed()
            text = speedLabel()
        }
    }
    leftControls.addView(speedButton)

    leftControls.addView(
        skipButton(context, palette, R.drawable.ic_replay_10, "10秒戻る") {
            state.skipBy(-10)
            seekBar.progress = state.positionSec
            currentTime.text = formatTime(state.positionSec)
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).apply {
                leftMargin = palette.dp(context, 6)
                rightMargin = palette.dp(context, 16)
            }
        }
    )
    controls.addView(leftControls)

    // 大きな再生／一時停止ボタン（中央は画面の真ん中）
    val mainPlay = FrameLayout(context).apply {
        val size = palette.dp(context, 72)
        layoutParams = LinearLayout.LayoutParams(size, size)
        background = circle(palette.blue)
        isClickable = true
        isFocusable = true
        contentDescription = if (state.isPlaying) "一時停止" else "再生"
        setOnClickListener {
            // 画面更新は再生側の状態変化通知で行われる
            state.togglePlayPause()
        }
    }
    val mainIcon = ImageView(context).apply {
        setImageResource(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        imageTintList = android.content.res.ColorStateList.valueOf(palette.onBlue)
    }
    val mainIconSize = palette.dp(context, 36)
    mainPlay.addView(
        mainIcon,
        FrameLayout.LayoutParams(mainIconSize, mainIconSize, Gravity.CENTER)
    )
    controls.addView(mainPlay)

    rightControls.addView(
        skipButton(context, palette, R.drawable.ic_forward_30, "30秒進む") {
            state.skipBy(30)
            seekBar.progress = state.positionSec
            currentTime.text = formatTime(state.positionSec)
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).apply {
                leftMargin = palette.dp(context, 16)
                rightMargin = palette.dp(context, 6)
            }
        }
    )

    rightControls.addView(
        FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                palette.dp(context, 48), palette.dp(context, 48)
            )
            isClickable = true
            contentDescription = "スリープタイマー"
            setOnClickListener {
                controller.toast("スリープタイマーは今後の段階で用意します")
            }
            val icon = ImageView(context).apply {
                setImageResource(R.drawable.ic_timer)
                imageTintList = android.content.res.ColorStateList.valueOf(palette.text)
            }
            val iconSize = palette.dp(context, 26)
            addView(icon, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
        }
    )
    controls.addView(rightControls)
    content.addView(controls)

    // 下段の道具：キュー、保存、共有、詳細（ライブラリではキューのみ）
    val tools = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = palette.dp(context, 26) }
    }
    // キューは待ち一覧シートを開く。他は今後の段階のためトーストのまま。
    val queueTool = Triple(R.drawable.ic_queue, "キュー") {
        state.queueSheetOpen = true
        controller.refresh()
    }
    val toolItems: List<Triple<Int, String, () -> Unit>> =
        if (state.source == Source.LIBRARY) {
            listOf(queueTool)
        } else {
            listOf(
                queueTool,
                Triple(R.drawable.ic_download, "保存") {
                    controller.toast("ダウンロードは今後の段階で用意します")
                },
                Triple(R.drawable.ic_share, "共有") {
                    controller.toast("共有は今後の段階で用意します")
                },
                Triple(R.drawable.ic_info, "詳細") {
                    controller.toast("詳細は今後の段階で用意します")
                }
            )
        }
    toolItems.forEach { (iconRes, label, action) ->
        val tool = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            contentDescription = label
            setPadding(0, palette.dp(context, 8), 0, palette.dp(context, 8))
            setOnClickListener { action() }
        }
        val icon = ImageView(context).apply {
            setImageResource(iconRes)
            imageTintList = android.content.res.ColorStateList.valueOf(palette.muted)
            layoutParams = LinearLayout.LayoutParams(
                palette.dp(context, 24), palette.dp(context, 24)
            )
        }
        tool.addView(icon)
        val labelView = textView(context, palette, label, 12f, palette.muted)
        labelView.setPadding(0, palette.dp(context, 6), 0, 0)
        tool.addView(labelView)
        tools.addView(
            tool,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
    }
    content.addView(tools)

    // エピソードの説明
    val descriptionBlock = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = palette.dp(context, 26) }
    }
    descriptionBlock.addView(
        textView(
            context, palette,
            if (state.source == Source.LIBRARY) "ファイルについて" else "エピソードの説明",
            16f, palette.text, bold = true
        )
    )
    val descriptionText = if (state.source == Source.LIBRARY) {
        "ライブラリのファイルです。ポッドキャストの待ちがないときに、" +
            "フォルダの上から順に再生します。"
    } else {
        state.currentEpisode?.description?.ifBlank { "説明はありません。" }
            ?: "説明はありません。"
    }
    val description = textView(context, palette, descriptionText, 14f, palette.muted).apply {
        setLineSpacing(0f, 1.45f)
        setPadding(0, palette.dp(context, 10), 0, 0)
    }
    descriptionBlock.addView(description)
    content.addView(descriptionBlock)

    // 再生位置に合わせてシークバーと時間を更新する（表示中だけ）
    val ticker = object : Runnable {
        override fun run() {
            if (!seekBar.isPressed) {
                seekBar.max = maxOf(1, state.durationSec)
                seekBar.progress = state.positionSec
                currentTime.text = formatTime(state.positionSec)
                totalTime.text = formatTime(state.durationSec)
            }
            seekBar.postDelayed(this, 500)
        }
    }
    seekBar.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            seekBar.post(ticker)
        }

        override fun onViewDetachedFromWindow(v: View) {
            seekBar.removeCallbacks(ticker)
        }
    })

    scroll.addView(content)
    root.addView(
        scroll,
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
    )
    return root
}

private fun skipButton(
    context: Context,
    palette: Palette,
    iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit
): View {
    val frame = FrameLayout(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            palette.dp(context, 48), palette.dp(context, 48)
        )
        isClickable = true
        isFocusable = true
        this.contentDescription = contentDescription
        setOnClickListener { onClick() }
    }
    val icon = ImageView(context).apply {
        setImageResource(iconRes)
        imageTintList = android.content.res.ColorStateList.valueOf(palette.text)
    }
    val iconSize = palette.dp(context, 30)
    frame.addView(icon, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
    return frame
}
