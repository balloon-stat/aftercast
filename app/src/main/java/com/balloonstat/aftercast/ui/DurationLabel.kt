package com.balloonstat.aftercast.ui

/**
 * 分単位の長さを「○ h ○ min」表記にする。
 *
 * 間隔の規則（2026-12-18決定、2026-12-19に広い空白へ変更）:
 * - 数字と単位の間は細い空白（thin space、U+2009。半角スペースの約半分）
 * - hと次の数字の間は広い空白（en space、U+2002。半角スペースの約2倍）
 * - 「残り」の後は広い空白（en space、U+2002）
 *
 * 端末のフォントでは通常の半角スペースと細い空白の幅の差が小さく、
 * hと分の間が細い空白のように見えたため、広い空白に変えた。
 * 字形が無い場合は通常の空白に近い幅で表示されることがある
 * （表示自体は崩れない）。
 *
 * - 1時間未満は分だけ（例: 45分 →「45 min」）
 * - 1時間以上は時間と分（例: 83分 →「1 h 23 min」）
 * - ちょうど1時間は0分も出す（60分 →「1 h 0 min」）
 * - 0分以下（長さが分からない場合を含む）は「0 min」とする。
 *   表示するかどうかは呼び出し側で決める。
 */

/** 細い空白（thin space）。 */
private const val THIN_SPACE = "\u2009"

/** 広い空白（en space）。 */
private const val EN_SPACE = "\u2002"

fun minutesLabel(totalMin: Int): String {
    val clamped = maxOf(0, totalMin)
    return if (clamped >= 60) {
        "${clamped / 60}${THIN_SPACE}h${EN_SPACE}${clamped % 60}${THIN_SPACE}min"
    } else {
        "$clamped${THIN_SPACE}min"
    }
}

/** 残り時間の表示（例:「残り 23 min」「残り 1 h 23 min」。「残り」の後は広い空白）。 */
fun remainingLabel(totalMin: Int): String = "残り${EN_SPACE}${minutesLabel(totalMin)}"
