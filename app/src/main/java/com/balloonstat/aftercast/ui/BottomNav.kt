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
            palette.dp(context, 12), palette.dp(context, 6),
            palette.dp(context, 12), palette.dp(context, 8)
        )
    }

    val items = listOf(
        Tab.HOME to R.drawable.ic_home,
        Tab.SUBSCRIBE to R.drawable.ic_rss,
        Tab.LIBRARY to R.drawable.ic_library
    )
    items.forEach { (tab, iconRes) ->
        val selected = state.tab == tab && state.screen == Screen.TAB
        // タップ範囲はタブ全体。見た目は中央のピルに寄せる
        val item = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = tab.label
            setOnClickListener { controller.showTab(tab) }
        }

        // アイコンとラベルを1つのまとまりにする。
        // 選択中は全体を薄い青のピル状の背景で包み、未選択も同じ配置で一体に見せる
        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            if (selected) background = rounded(palette.blueSoft, 28, context, palette)
            setPadding(
                palette.dp(context, 26), palette.dp(context, 6),
                palette.dp(context, 26), palette.dp(context, 7)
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
        pill.addView(icon)

        val label = textView(
            context, palette,
            tab.label,
            12f,
            if (selected) palette.blue else palette.muted,
            bold = selected,
            medium = !selected
        )
        label.setPadding(0, palette.dp(context, 2), 0, 0)
        pill.addView(label)
        item.addView(pill)

        row.addView(
            item,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
    }
    root.addView(row)
    return root
}
