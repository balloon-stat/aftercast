package com.balloonstat.aftercast.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.balloonstat.aftercast.model.Show

/**
 * 色と寸法。design/prototype.css の変数（白基調・青アクセント）に合わせる。
 * ダークテーマは端末の設定に追従する。
 */
class Palette(context: Context) {

    val dark: Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    val bg: Int = if (dark) 0xFF131314.toInt() else 0xFFFFFFFF.toInt()
    val surface2: Int = if (dark) 0xFF282A2C.toInt() else 0xFFF8F9FA.toInt()
    val text: Int = if (dark) 0xFFE3E3E3.toInt() else 0xFF202124.toInt()
    val muted: Int = if (dark) 0xFFC4C7C5.toInt() else 0xFF5F6368.toInt()
    val faint: Int = if (dark) 0xFF9AA0A6.toInt() else 0xFF80868B.toInt()
    val border: Int = if (dark) 0xFF3C4043.toInt() else 0xFFE0E3E7.toInt()
    val blue: Int = if (dark) 0xFFA8C7FA.toInt() else 0xFF0B57D0.toInt()
    val blueSoft: Int = if (dark) 0xFF004A77.toInt() else 0xFFD3E3FD.toInt()
    val blueSoftBg: Int = if (dark) 0xFF1F2A3A.toInt() else 0xFFE8F0FE.toInt()
    val navBg: Int = if (dark) 0xFF202124.toInt() else 0xFFEDF2F7.toInt()
    val onBlue: Int = if (dark) 0xFF062E6F.toInt() else 0xFFFFFFFF.toInt()
    val scrim: Int = 0x66000000

    fun dp(context: Context, value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
}

/** 角丸の単色背景。 */
fun rounded(color: Int, radiusDp: Int, context: Context, palette: Palette): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = palette.dp(context, radiusDp).toFloat()
    }

/** 角丸＋枠線の背景。 */
fun roundedBorder(
    color: Int,
    borderColor: Int,
    radiusDp: Int,
    context: Context,
    palette: Palette
): GradientDrawable = GradientDrawable().apply {
    setColor(color)
    cornerRadius = palette.dp(context, radiusDp).toFloat()
    setStroke(palette.dp(context, 1), borderColor)
}

/** 丸い背景。 */
fun circle(color: Int): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(color)
}

fun textView(
    context: Context,
    palette: Palette,
    text: String,
    sizeSp: Float,
    color: Int = palette.text,
    bold: Boolean = false,
    medium: Boolean = false
): TextView = TextView(context).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    setTextColor(color)
    typeface = when {
        bold -> Typeface.create("sans-serif", Typeface.BOLD)
        medium -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        else -> Typeface.create("sans-serif", Typeface.NORMAL)
    }
    includeFontPadding = false
}

/**
 * 番組アートワーク（仮）。グラデーションの角丸四角に番組名の文字を入れる。
 * 第2段階でRSSのアートワーク画像に置き換える。
 */
fun artwork(
    context: Context,
    palette: Palette,
    show: Show,
    sizeDp: Int,
    label: String = show.artLabel,
    labelSizeSp: Float = 11f,
    radiusDp: Int = 8
): FrameLayout {
    val size = palette.dp(context, sizeDp)
    val frame = FrameLayout(context).apply {
        layoutParams = LinearLayout.LayoutParams(size, size)
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(show.artStart, show.artEnd)
        ).apply {
            cornerRadius = palette.dp(context, radiusDp).toFloat()
        }
    }
    val labelView = textView(context, palette, label, labelSizeSp, 0xFFFFFFFF.toInt(), bold = true).apply {
        gravity = Gravity.CENTER
        setLineSpacing(0f, 1.15f)
    }
    frame.addView(
        labelView,
        FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ).apply {
            val pad = palette.dp(context, 5)
            setMargins(pad, pad, pad, pad)
        }
    )
    return frame
}

/** 秒を「分:秒」に整える。 */
fun formatTime(totalSec: Int): String {
    val clamped = maxOf(0, totalSec)
    return "%d:%02d".format(clamped / 60, clamped % 60)
}
