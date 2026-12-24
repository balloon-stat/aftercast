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
    onClick: (View) -> Unit
): FrameLayout {
    val size = palette.dp(context, 52)
    val frame = FrameLayout(context).apply {
        layoutParams = LinearLayout.LayoutParams(size, size).apply {
            leftMargin = palette.dp(context, leftMarginDp)
        }
        isClickable = true
        isFocusable = true
        this.contentDescription = contentDescription
        setOnClickListener { onClick(this) }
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
 * onBack があるときはタイトルの左に戻るボタンを置く
 * （ホームの絞り込み中に、解除してホームへ戻るため）。
 * onTitleClick があるときはタイトルの右に小さい下向きの山形を付け、
 * タイトルをタップできるようにする（ホームの絞り込み選択）。
 * 山形は文字ではなく、タイトルの太字に合わせた線のアイコン
 * （ic_chevron_down）を文字の高さの中心に揃え、少し薄い灰色で出す。
 */
fun tabHeader(
    context: Context,
    palette: Palette,
    title: String,
    onBack: (() -> Unit)? = null,
    onTitleClick: ((View) -> Unit)? = null,
    onMenu: ((View) -> Unit)? = null
): LinearLayout {
    val header = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(palette.bg)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            palette.dp(context, 60)
        )
        setPadding(
            palette.dp(context, if (onBack != null) 8 else 20), 0,
            palette.dp(context, 8), 0
        )
    }
    if (onBack != null) {
        header.addView(
            iconButton(
                context, palette,
                com.balloonstat.aftercast.R.drawable.ic_arrow_back,
                palette.text,
                "ホームに戻る"
            ) { onBack() }
        )
    }
    if (onTitleClick != null) {
        // タイトル＋下向きの山形をまとめてタップ範囲にする（周りに余白を取る）
        val titleArea = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            contentDescription = "表示を選ぶ（現在：$title）"
            setPadding(
                palette.dp(context, if (onBack != null) 4 else 0),
                palette.dp(context, 12),
                palette.dp(context, 16),
                palette.dp(context, 12)
            )
            setOnClickListener { onTitleClick(this) }
        }
        titleArea.addView(
            textView(context, palette, title, 22f, palette.text, bold = true)
        )
        val chevron = ImageView(context).apply {
            setImageResource(com.balloonstat.aftercast.R.drawable.ic_chevron_down)
            imageTintList = ColorStateList.valueOf(palette.muted)
            layoutParams = LinearLayout.LayoutParams(
                palette.dp(context, 16), palette.dp(context, 16)
            ).apply {
                leftMargin = palette.dp(context, 4)
                // 文字の高さの中心よりわずかに下げ、山形の見た目の中心を揃える
                topMargin = palette.dp(context, 1)
            }
        }
        titleArea.addView(chevron)
        header.addView(
            titleArea,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        // 右のメニューアイコンを右端へ寄せるための余白
        header.addView(
            View(context),
            LinearLayout.LayoutParams(0, 1, 1f)
        )
    } else {
        val titleView = textView(context, palette, title, 22f, palette.text, bold = true)
        header.addView(
            titleView,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
    }
    if (onMenu != null) {
        header.addView(
            iconButton(
                context, palette,
                com.balloonstat.aftercast.R.drawable.ic_menu,
                palette.text,
                "メニュー",
                onMenu
            )
        )
    }
    return header
}

/**
 * ポップアップメニューの1項目。
 * checked の項目には左にチェックを付ける（オン／オフの切り替え用）。
 * label が null の項目は区切り線になる。
 */
data class MenuItem(
    val label: String?,
    val checked: Boolean = false,
    /** オン／オフ切り替え項目（チェック欄を確保して文字位置を揃える）。 */
    val checkable: Boolean = false,
    val action: () -> Unit = {},
)

/**
 * メニューボタンの下に出る小さなメニュー。
 * 項目を選んだときだけ処理を行う（押しただけで実行しない）。
 */
fun showPopupMenu(
    anchor: View,
    palette: Palette,
    items: List<Pair<String, () -> Unit>>
) {
    showCheckablePopupMenu(anchor, palette, items.map { (label, action) -> MenuItem(label, action = action) })
}

/**
 * チェックや区切り線のあるメニュー（ホームの絞り込みなど）。
 * popupGravity はアンカーに対する寄せ方（右上メニューは END、タイトルは START）。
 */
fun showCheckablePopupMenu(
    anchor: View,
    palette: Palette,
    items: List<MenuItem>,
    popupGravity: Int = Gravity.END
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
    val hasCheckColumn = items.any { it.checkable }
    items.forEach { menuItem ->
        if (menuItem.label == null) {
            // 区切り線
            content.addView(View(context).apply {
                setBackgroundColor(palette.border)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    maxOf(1, palette.dp(context, 1) / 2)
                ).apply {
                    topMargin = palette.dp(context, 6)
                    bottomMargin = palette.dp(context, 6)
                }
            })
            return@forEach
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(
                palette.dp(context, 16), palette.dp(context, 14),
                palette.dp(context, 32), palette.dp(context, 14)
            )
            isClickable = true
            isFocusable = true
            contentDescription = menuItem.label +
                if (menuItem.checked) "（オン）" else ""
            setOnClickListener {
                popup.dismiss()
                menuItem.action()
            }
        }
        if (hasCheckColumn) {
            val check = textView(
                context, palette,
                if (menuItem.checked) "✓" else "",
                16f, palette.blue, bold = true
            ).apply { gravity = Gravity.CENTER }
            row.addView(
                check,
                LinearLayout.LayoutParams(palette.dp(context, 28), LinearLayout.LayoutParams.WRAP_CONTENT)
            )
        }
        row.addView(textView(context, palette, menuItem.label, 16f, palette.text))
        content.addView(row)
    }
    // アンカーの下に収まらない場合は、アンカーの上に出す
    // （再生画面の操作列のように画面の下寄りにあるボタンから開く
    // メニューが下部で見切れないようにするため）。
    content.measure(
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
    )
    val anchorLocation = IntArray(2)
    anchor.getLocationOnScreen(anchorLocation)
    val screenHeight = context.resources.displayMetrics.heightPixels
    val spaceBelow = screenHeight - (anchorLocation[1] + anchor.height)
    val yOffset = if (content.measuredHeight > spaceBelow &&
        anchorLocation[1] > content.measuredHeight
    ) {
        -(anchor.height + content.measuredHeight)
    } else {
        0
    }
    popup.showAsDropDown(anchor, 0, yOffset, popupGravity)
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
