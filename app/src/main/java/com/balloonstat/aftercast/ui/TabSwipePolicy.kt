package com.balloonstat.aftercast.ui

import kotlin.math.abs

/**
 * 左右スワイプによるタブ移動の判定（Androidに依存しない純粋なロジック）。
 * 左スワイプで次のタブ、右スワイプで前のタブへ移動し、端では止まる。
 * 横方向に64dp以上、かつ縦より横の動きが大きいときに切り替わる。
 */
fun tabAfterSwipe(current: Tab, dxDp: Float, dyDp: Float): Tab? {
    if (abs(dxDp) < 64f || abs(dxDp) <= abs(dyDp)) return null
    val tabs = Tab.values()
    val index = tabs.indexOf(current)
    val nextIndex = if (dxDp < 0) index + 1 else index - 1
    return tabs.getOrNull(nextIndex)
}
