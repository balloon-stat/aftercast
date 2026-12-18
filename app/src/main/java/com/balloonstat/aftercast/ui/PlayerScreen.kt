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
import com.balloonstat.aftercast.playback.SleepTimerOption
import com.balloonstat.aftercast.playback.sleepTimerMenuOptions
import com.balloonstat.aftercast.playback.sleepTimerToggled

/**
 * 再生画面。大きなアートワーク、シークバー、再生速度、
 * 10秒戻る／再生・一時停止／30秒進む、スリープタイマー、
 * エピソードの説明。
 * ライブラリのファイルでは、フォルダ名とファイル名を表示する。
 * この画面ではミニプレイヤーと下部タブを隠す（MainActivity側）。
 * 実際の再生に連動する。
 */
fun playerScreen(context: Context, palette: Palette, controller: Controller): View {
    val state = controller.state
    val show = state.currentArtShow

    // 番組画像・エピソード名・番組名のタップで番組画面へ移る
    // （再生画面は閉じる。再生は止めない）。ライブラリ再生中は
    // ライブラリ画面へ移る。
    val openShowOrLibrary: () -> Unit = {
        if (state.source == Source.LIBRARY) {
            controller.showTab(Tab.LIBRARY)
        } else {
            state.currentEpisode?.let { state.showById(it.showId) }
                ?.let { controller.openShow(it) }
        }
    }
    fun View.tapToShowOrLibrary(description: String): View = apply {
        isClickable = true
        isFocusable = true
        contentDescription = description
        setOnClickListener { openShowOrLibrary() }
    }

    val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(palette.bg)
    }

    // ヘッダー：閉じる、再生中＋番組名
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
        }.tapToShowOrLibrary(
            if (state.source == Source.LIBRARY) "ライブラリ画面を開く" else "番組画面を開く"
        )
    )
    header.addView(
        headerCopy,
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )
    // 閉じるボタンと対になる空きを置き、見出しを画面中央に保つ
    header.addView(
        View(context),
        LinearLayout.LayoutParams(palette.dp(context, 48), 1)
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
            .tapToShowOrLibrary(
                if (state.source == Source.LIBRARY) "ライブラリ画面を開く" else "番組画面を開く"
            )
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
    }.tapToShowOrLibrary(
        if (state.source == Source.LIBRARY) "ライブラリ画面を開く" else "番組画面を開く"
    )
    content.addView(title)
    val showName = textView(context, palette, state.currentShowName, 15f, palette.muted).apply {
        gravity = Gravity.CENTER
        setPadding(
            palette.dp(context, 16), palette.dp(context, 8),
            palette.dp(context, 16), palette.dp(context, 4)
        )
    }.tapToShowOrLibrary(
        if (state.source == Source.LIBRARY) "ライブラリ画面を開く" else "番組画面を開く"
    )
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
    // ボタンの間隔は、再生速度−10秒戻る／30秒進む−スリープタイマーが12dp、
    // 10秒戻る−再生／再生−30秒進むが24dp（両脇のボタンのタップ範囲は48dp）。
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

    // ボタン表示は従来どおり（2.0倍は「2×」）。
    fun speedLabel(speed: Float): String =
        if (speed == 1.0f) "1.0×" else "${speed}×".replace(".0×", "×")

    // メニューの選択肢は小数1桁まで出す（「1.0×／1.25×／1.5×／2.0×」）。
    fun speedMenuLabel(speed: Float): String =
        if (speed == speed.toInt().toFloat()) "${speed.toInt()}.0×" else "${speed}×"
    val speedButton = textView(
        context, palette, speedLabel(state.speeds[state.speedIndex]), 15f, palette.text, bold = true
    ).apply {
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(
            palette.dp(context, 48), palette.dp(context, 48)
        )
        isClickable = true
        contentDescription = "再生速度"
        setOnClickListener { anchor ->
            // タップで順に回すのではなく、選択肢のメニューから選ぶ
            // （スリープタイマーと同じ流儀）。
            showCheckablePopupMenu(
                anchor, palette,
                state.speeds.mapIndexed { index, speed ->
                    MenuItem(
                        label = speedMenuLabel(speed),
                        checked = state.speedIndex == index,
                        checkable = true
                    ) {
                        state.setSpeed(index)
                        text = speedLabel(speed)
                    }
                }
            )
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
                leftMargin = palette.dp(context, 12)
                rightMargin = palette.dp(context, 24)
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
                leftMargin = palette.dp(context, 24)
                rightMargin = palette.dp(context, 12)
            }
        }
    )

    // スリープタイマー：押すと選択メニューが開く。働いている間は
    // アイコンが青くなり、下に残り時間（または「終了時」）を出す。
    // 残り時間は下の ticker が表示部品だけを更新する
    // （画面全体を作り直さない）。
    val sleepTimerActive = state.sleepTimerOption != SleepTimerOption.OFF
    val sleepTimerLabel = textView(
        context, palette, state.sleepTimerLabel(), 10f, palette.blue, bold = true
    ).apply {
        gravity = Gravity.CENTER
        maxLines = 1
    }
    rightControls.addView(
        FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                palette.dp(context, 48), palette.dp(context, 54)
            )
            isClickable = true
            isFocusable = true
            contentDescription = if (sleepTimerActive) {
                "スリープタイマー（${state.sleepTimerOption.label}）"
            } else {
                "スリープタイマー"
            }
            setOnClickListener { anchor ->
                showCheckablePopupMenu(
                    anchor, palette,
                    sleepTimerMenuOptions.map { option ->
                        MenuItem(
                            label = option.label,
                            checked = state.sleepTimerOption == option,
                            checkable = true
                        ) {
                            // 選択中の項目をもう一度選ぶと解除される
                            state.setSleepTimer(
                                sleepTimerToggled(state.sleepTimerOption, option)
                            )
                        }
                    }
                )
            }
            val icon = ImageView(context).apply {
                setImageResource(R.drawable.ic_timer)
                imageTintList = android.content.res.ColorStateList.valueOf(
                    if (sleepTimerActive) palette.blue else palette.text
                )
            }
            // アイコンは他のアイコンと高さが揃うよう中央に固定し、
            // 残り時間は下端に重ねる。オフでもオンでもアイコンの
            // 位置は変わらない。
            val iconSize = palette.dp(context, 26)
            addView(
                icon,
                FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER)
            )
            addView(
                sleepTimerLabel,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                )
            )
        }
    )
    controls.addView(rightControls)
    content.addView(controls)

    // エピソードの説明（ライブラリ再生中は説明部分自体を出さない）
    if (state.source != Source.LIBRARY) {
        val descriptionBlock = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = palette.dp(context, 26) }
        }
        descriptionBlock.addView(
            textView(
                context, palette, "エピソードの説明",
                16f, palette.text, bold = true
            )
        )
        val descriptionText =
            state.currentEpisode?.description?.ifBlank { "説明はありません。" }
                ?: "説明はありません。"
        val description = descriptionTextView(
            context, palette, descriptionText, 14f, palette.muted
        ).apply {
            setLineSpacing(0f, 1.45f)
            setPadding(0, palette.dp(context, 10), 0, 0)
        }
        descriptionBlock.addView(description)
        content.addView(descriptionBlock)
    }

    // 再生位置に合わせてシークバーと時間を更新する（表示中だけ）
    val ticker = object : Runnable {
        override fun run() {
            if (!seekBar.isPressed) {
                seekBar.max = maxOf(1, state.durationSec)
                seekBar.progress = state.positionSec
                currentTime.text = formatTime(state.positionSec)
                totalTime.text = formatTime(state.durationSec)
            }
            // スリープタイマーの残り時間は表示部品だけを更新する
            val label = state.sleepTimerLabel()
            if (sleepTimerLabel.text.toString() != label) {
                sleepTimerLabel.text = label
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
