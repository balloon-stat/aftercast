package com.balloonstat.aftercast.ui

import android.content.Context
import android.graphics.Color
import android.text.Html
import android.text.method.LinkMovementMethod
import android.widget.TextView
import com.balloonstat.aftercast.data.prepareDescriptionHtml

/**
 * 説明文（HTML保存）の表示。
 * 段落・改行・字下げ・リンクを再現し、リンクはタップで開ける。
 * リンクの色は青（Palette.blue）に揃える。
 * 短い表示（ホームのカード等）では使わず、素のテキストで出す。
 */
fun descriptionTextView(
    context: Context,
    palette: Palette,
    rawDescription: String,
    sizeSp: Float,
    color: Int = palette.text,
): TextView {
    val view = textView(context, palette, "", sizeSp, color)
    view.text = Html.fromHtml(
        prepareDescriptionHtml(rawDescription),
        Html.FROM_HTML_MODE_LEGACY
    )
    view.movementMethod = LinkMovementMethod.getInstance()
    view.setLinkTextColor(palette.blue)
    view.highlightColor = Color.TRANSPARENT
    return view
}
