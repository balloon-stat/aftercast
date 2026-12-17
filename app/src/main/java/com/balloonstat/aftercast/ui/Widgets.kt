package com.balloonstat.aftercast.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow

/** アイコンだけのボタン（48dpのタップ範囲に24dpのアイコン）。 */
fun iconButton(
    context: Context,
    palette: Palette,
    iconRes: Int,
    tint: Int,
    contentDescription: String,
    onClick: (View) -> Unit
): FrameLayout {
    val size = palette.dp(context, 48)
    val frame = FrameLayout(context).apply {
        layoutParams = LinearLayout.LayoutParams(size, size)
        isClickable = true
        isFocusable = true
        this.contentDescription = contentDescription
        setOnClickListener { onClick(this) }
    }
    val icon = ImageView(context).apply {
        setImageResource(iconRes)
        imageTintList = ColorStateList.valueOf(tint)
    }
    val iconSize = palette.dp(context, 24)
    frame.addView(
        icon,
        FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER)
    )
    return frame
}

/** エピソード行の操作ボタン（52dpのタップ範囲に28dpのアイコン、押しやすさ重視で大きめ）。 */
fun smallIconButton(
    context: Context,
    palette: Palette,
    iconRes: Int,
    tint: Int,
    contentDescription: String,
    leftMarginDp: Int = 0,
    onClick: () -> Unit
): FrameLayout {
    val size = palette.dp(context, 52)
    val frame = FrameLayout(context).apply {
        layoutParams = LinearLayout.LayoutParams(size, size).apply {
            leftMargin = palette.dp(context, leftMarginDp)
        }
        isClickable = true
        isFocusable = true
        this.contentDescription = contentDescription
        setOnClickListener { onClick() }
    }
    val icon = ImageView(context).apply {
        setImageResource(iconRes)
        imageTintList = ColorStateList.valueOf(tint)
    }
    val iconSize = palette.dp(context, 28)
    frame.addView(icon, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
    return frame
}

/**
 * タブ画面共通のヘッダー。左にタブ名、右にメニューアイコン。
 * 検索欄・キャストアイコン・中央のアプリ名・アカウントアイコンは置かない。
 */
fun tabHeader(
    context: Context,
    palette: Palette,
    title: String,
    onMenu: (View) -> Unit
): LinearLayout {
    val header = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(palette.bg)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            palette.dp(context, 60)
        )
        setPadding(palette.dp(context, 20), 0, palette.dp(context, 8), 0)
    }
    val titleView = textView(context, palette, title, 22f, palette.text, bold = true)
    header.addView(
        titleView,
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )
    header.addView(
        iconButton(
            context, palette,
            com.balloonstat.aftercast.R.drawable.ic_menu,
            palette.text,
            "メニュー",
            onMenu
        )
    )
    return header
}

/**
 * メニューボタンの下に出る小さなメニュー。
 * 項目を選んだときだけ処理を行う（押しただけで実行しない）。
 */
fun showPopupMenu(
    anchor: View,
    palette: Palette,
    items: List<Pair<String, () -> Unit>>
) {
    val context = anchor.context
    val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBorder(palette.bg, palette.border, 12, context, palette)
        setPadding(0, palette.dp(context, 6), 0, palette.dp(context, 6))
    }
    val popup = PopupWindow(
        content,
        LinearLayout.LayoutParams.WRAP_CONTENT,
        LinearLayout.LayoutParams.WRAP_CONTENT,
        true
    ).apply {
        isOutsideTouchable = true
        elevation = palette.dp(context, 8).toFloat()
    }
    items.forEach { (label, action) ->
        val item = textView(context, palette, label, 16f, palette.text).apply {
            setPadding(
                palette.dp(context, 20), palette.dp(context, 14),
                palette.dp(context, 32), palette.dp(context, 14)
            )
            isClickable = true
            isFocusable = true
            setOnClickListener {
                popup.dismiss()
                action()
            }
        }
        content.addView(item)
    }
    popup.showAsDropDown(anchor, 0, 0, Gravity.END)
}

/** 進み具合の細いバー（ミニプレイヤー下端）。 */
class ProgressLineView(
    context: Context,
    private val trackColor: Int,
    private val fillColor: Int
) : View(context) {

    var fraction: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val h = height.toFloat()
        val radius = h / 2f
        paint.color = trackColor
        canvas.drawRoundRect(0f, 0f, width.toFloat(), h, radius, radius, paint)
        if (fraction > 0f) {
            paint.color = fillColor
            canvas.drawRoundRect(0f, 0f, width * fraction, h, radius, radius, paint)
        }
    }
}

/**
 * 再生中を示す動くイコライザー（ライブラリ案A）。
 * 表示されている間だけ、3本の棒が上下する。
 */
class EqualizerView(
    context: Context,
    private val barColor: Int
) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = barColor }
    private var phase: Float = 0f
    private var running: Boolean = false

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            phase += 0.35f
            invalidate()
            postDelayed(this, 90)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        post(tick)
    }

    override fun onDetachedFromWindow() {
        running = false
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val barCount = 3
        val gap = width * 0.14f
        val barWidth = (width - gap * (barCount - 1)) / barCount
        for (i in 0 until barCount) {
            val wave = 0.5f + 0.5f * kotlin.math.sin(phase + i * 1.9f).toFloat()
            val barHeight = height * (0.3f + 0.7f * wave)
            val left = i * (barWidth + gap)
            val top = height - barHeight
            canvas.drawRoundRect(
                left, top, left + barWidth, height.toFloat(),
                barWidth / 2f, barWidth / 2f, paint
            )
        }
    }
}
