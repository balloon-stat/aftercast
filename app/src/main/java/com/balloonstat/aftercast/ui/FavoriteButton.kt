package com.balloonstat.aftercast.ui

import android.content.Context
import android.view.View
import com.balloonstat.aftercast.R
import com.balloonstat.aftercast.model.Episode

/**
 * お気に入りボタン（エピソード詳細モーダル）。
 * お気に入りでないときは枠線のみの星、お気に入りは黄色い星。
 */
fun favoriteButton(
    context: Context,
    palette: Palette,
    controller: Controller,
    episode: Episode,
    leftMarginDp: Int = 0,
): View {
    val state = controller.state
    val favorite = state.favoriteIds.contains(episode.id)
    return smallIconButton(
        context, palette,
        if (favorite) R.drawable.ic_star else R.drawable.ic_star_border,
        if (favorite) 0xFFF9AB00.toInt() else palette.muted,
        if (favorite) "お気に入りから外す" else "お気に入り",
        leftMarginDp = leftMarginDp
    ) {
        state.toggleFavorite(episode)
        controller.refresh()
    }
}
