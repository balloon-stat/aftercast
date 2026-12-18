package com.balloonstat.aftercast.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import com.balloonstat.aftercast.R

/** 下部タブ（ホーム／購読／ライブラリ）。探索機能は付けない。 */
fun bottomNav(context: Context, palette: Palette, controller: Controller): View {
    val state = controller.state
    val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(palette.navBg)
    }
    root.addView(
        View(context).apply {
            setBackgroundColor(palette.border)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                maxOf(1, palette.dp(context, 1) / 2)
            )
        }
    )

    val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(
            palette.dp(context, 12), palette.dp(context, 8),
            palette.dp(context, 12), palette.dp(context, 10)
        )
    }

    val items = listOf(
        Tab.HOME to R.drawable.ic_home,
        Tab.SUBSCRIBE to R.drawable.ic_rss,
        Tab.LIBRARY to R.drawable.ic_library
    )
    // 番組画面は購読画面の下位の画面として、購読タブを選択状態にする
    val selectedTab = if (state.screen == Screen.SHOW) Tab.SUBSCRIBE else state.tab
    items.forEach { (tab, iconRes) ->
        val selected = selectedTab == tab
        val item = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            isFocusable = true
            contentDescription = tab.label
            setOnClickListener { controller.showTab(tab) }
        }

        // 選択中のアイコンには薄い青の丸みのある背景を付ける
        val iconHolder = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            if (selected) background = rounded(palette.blueSoft, 16, context, palette)
            setPadding(
                palette.dp(context, 20), palette.dp(context, 4),
                palette.dp(context, 20), palette.dp(context, 4)
            )
        }
        val icon = ImageView(context).apply {
            setImageResource(iconRes)
            imageTintList = android.content.res.ColorStateList.valueOf(
                if (selected) palette.blue else palette.muted
            )
            layoutParams = LinearLayout.LayoutParams(
                palette.dp(context, 24), palette.dp(context, 24)
            )
        }
        iconHolder.addView(icon)
        // アイコンの中央とテキストの中央を合わせる
        item.addView(
            iconHolder,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.CENTER_HORIZONTAL }
        )

        val label = textView(
            context, palette,
            tab.label,
            12f,
            if (selected) palette.blue else palette.muted,
            bold = selected,
            medium = !selected
        )
        label.setPadding(0, palette.dp(context, 4), 0, 0)
        label.gravity = Gravity.CENTER_HORIZONTAL
        item.addView(
            label,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.CENTER_HORIZONTAL }
        )

        row.addView(
            item,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
    }
    root.addView(row)
    return root
}
