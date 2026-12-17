package com.balloonstat.aftercast.ui

import android.content.Context
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.balloonstat.aftercast.data.ArtworkCache
import com.balloonstat.aftercast.model.Show

/**
 * 色と寸法。design/prototype.css の変数（白基調・青アクセント）に合わせる。
 * 背景は白系に固定し、端末のダークテーマには追従しない
 * （2026-12-17、実機確認で黒背景だと分かりにくいため）。
 */
class Palette(context: Context) {

    val bg: Int = 0xFFFFFFFF.toInt()
    val surface2: Int = 0xFFF8F9FA.toInt()
    /** ミニプレイヤーの背景（下部タブと同じ薄い青）。文字は黒系、再生アイコンは青。 */
    val miniBg: Int = 0xFFEDF2F7.toInt()
    val miniText: Int = 0xFF202124.toInt()
    val miniMuted: Int = 0xFF5F6368.toInt()
    /** ミニプレイヤーの進み具合バーの地（薄い青）。 */
    val miniTrack: Int = 0xFFD3E3FD.toInt()
    /** カード下部の時間つき再生ボタンの枠線（薄めの灰色）。 */
    val pillBorder: Int = 0xFFBDC1C6.toInt()
    val text: Int = 0xFF202124.toInt()
    val muted: Int = 0xFF5F6368.toInt()
    val faint: Int = 0xFF80868B.toInt()
    val border: Int = 0xFFDADCE0.toInt()
    val blue: Int = 0xFF0B57D0.toInt()
    val blueSoft: Int = 0xFFD3E3FD.toInt()
    val blueSoftBg: Int = 0xFFE8F0FE.toInt()
    val navBg: Int = 0xFFEDF2F7.toInt()
    val onBlue: Int = 0xFFFFFFFF.toInt()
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
 * 番組アートワーク。RSSのアートワーク画像があればそれを表示し、
 * 無い・取得できないときはグラデーションの角丸四角に番組名の文字を入れる。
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
    if (show.artworkUrl.isNotBlank()) {
        val image = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            // 角丸に切り抜く
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(
                        0, 0, view.width, view.height,
                        palette.dp(context, radiusDp).toFloat()
                    )
                }
            }
            clipToOutline = true
        }
        frame.addView(
            image,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        ArtworkCache.load(context, show.artworkUrl) { bitmap ->
            image.setImageBitmap(bitmap)
        }
    }
    return frame
}

/** 秒を「分:秒」（1時間以上は「時:分:秒」）に整える。 */
fun formatTime(totalSec: Int): String {
    val clamped = maxOf(0, totalSec)
    return if (clamped >= 3600) {
        "%d:%02d:%02d".format(clamped / 3600, (clamped % 3600) / 60, clamped % 60)
    } else {
        "%d:%02d".format(clamped / 60, clamped % 60)
    }
}
