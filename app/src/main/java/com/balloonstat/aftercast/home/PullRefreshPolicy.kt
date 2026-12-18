package com.balloonstat.aftercast.home

/**
 * ホームの下スワイプ（引っ張って更新）の判定（Androidに依存しない純粋なロジック）。
 * 一覧の先頭から下に引っ張ったときだけ働き、引っ張った量には抵抗をかけて
 * 一覧のずれ（offset）に変える。ずれがしきい値以上で離したら更新を始める。
 * 実際のタッチ処理は ui/HomeScreen.kt の PullRefreshScrollView。
 */

/** 引っ張った量に対する一覧のずれの割合（抵抗）。 */
const val PULL_RESISTANCE = 0.5f

/**
 * 指の移動量（下方向が正、ピクセル）から一覧のずれを求める。
 * タッチの遊び（touchSlop）まではずらさず、それを超えた分に抵抗をかけ、
 * 最大のずれ（maxOffset）で止める。
 */
fun pullOffset(dragPx: Float, touchSlopPx: Float, maxOffsetPx: Float): Float {
    val beyond = dragPx - touchSlopPx
    if (beyond <= 0f) return 0f
    return minOf(beyond * PULL_RESISTANCE, maxOffsetPx)
}

/** 離したときに更新を始めるか（ずれがしきい値以上かどうか）。 */
fun pullShouldRefresh(offsetPx: Float, thresholdPx: Float): Boolean =
    offsetPx >= thresholdPx
