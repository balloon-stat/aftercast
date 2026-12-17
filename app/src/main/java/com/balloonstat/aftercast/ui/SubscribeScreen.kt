package com.balloonstat.aftercast.ui

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.balloonstat.aftercast.R
import com.balloonstat.aftercast.data.SampleData
import com.balloonstat.aftercast.model.Candidate
import com.balloonstat.aftercast.model.Priority
import com.balloonstat.aftercast.model.Show
import java.net.URI

/**
 * 購読タブ。購読中の番組を3列タイルで並べ、最後に追加アイコンを置く。
 * 最優先の番組には「最優先」バッジを表示する。
 */
fun subscribeScreen(context: Context, palette: Palette, controller: Controller): View {
    val state = controller.state
    val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(palette.bg)
    }
    root.addView(tabHeader(context, palette, "購読") {
        controller.toast("メニューは今後の段階で用意します")
    })

    val scroll = ScrollView(context).apply { isFillViewport = true }
    val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(
            palette.dp(context, 20), palette.dp(context, 8),
            palette.dp(context, 20), palette.dp(context, 20)
        )
    }

    val subscribed = state.shows.filter { state.subscribedIds.contains(it.id) }
    val heading = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    heading.addView(
        textView(context, palette, "購読中", 17f, palette.text, bold = true),
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )
    heading.addView(textView(context, palette, "${subscribed.size}件", 13f, palette.muted))
    content.addView(heading)

    // 3列タイル（左上から詰める）。最後のセルは追加アイコン。
    val grid = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, palette.dp(context, 16), 0, 0)
    }
    val cells = mutableListOf<View>()
    subscribed.forEach { show ->
        cells.add(showTile(context, palette, controller, show))
    }
    cells.add(addTile(context, palette, controller))
    cells.chunked(3).forEach { rowCells ->
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        rowCells.forEach { cell ->
            row.addView(
                cell,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    val margin = palette.dp(context, 6)
                    setMargins(margin, margin, margin, margin)
                }
            )
        }
        // 行が3つに満たない分は空セルで埋めて幅をそろえる
        repeat(3 - rowCells.size) {
            row.addView(
                View(context),
                LinearLayout.LayoutParams(0, 1, 1f).apply {
                    val margin = palette.dp(context, 6)
                    setMargins(margin, margin, margin, margin)
                }
            )
        }
        grid.addView(row)
    }
    content.addView(grid)
    scroll.addView(content)
    root.addView(
        scroll,
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
    )
    return root
}

private fun showTile(
    context: Context,
    palette: Palette,
    controller: Controller,
    show: Show
): View {
    val tile = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        isClickable = true
        isFocusable = true
        contentDescription = show.title
        setOnClickListener { controller.openShow(show) }
    }

    // アートワークは正方形。幅に合わせて高さを決めるため FrameLayout で包む
    val artHolder = FrameLayout(context)
    val art = artwork(
        context, palette, show,
        sizeDp = 96,
        labelSizeSp = 13f,
        radiusDp = 14
    )
    art.layoutParams = FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        palette.dp(context, 96)
    )
    artHolder.addView(art)

    if (controller.state.priorityOf(show) == Priority.HIGHEST) {
        val badge = textView(context, palette, "最優先", 11f, palette.onBlue, bold = true).apply {
            background = rounded(palette.blue, 10, context, palette)
            setPadding(
                palette.dp(context, 8), palette.dp(context, 3),
                palette.dp(context, 8), palette.dp(context, 3)
            )
        }
        artHolder.addView(
            badge,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply {
                val margin = palette.dp(context, 6)
                setMargins(margin, margin, margin, margin)
            }
        )
    }
    tile.addView(artHolder)

    val label = textView(context, palette, show.title, 13f, palette.text, medium = true).apply {
        maxLines = 2
        ellipsize = android.text.TextUtils.TruncateAt.END
        setLineSpacing(0f, 1.2f)
        setPadding(0, palette.dp(context, 8), 0, 0)
    }
    tile.addView(label)
    return tile
}

private fun addTile(context: Context, palette: Palette, controller: Controller): View {
    val tile = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        isClickable = true
        isFocusable = true
        contentDescription = "番組を追加"
        setOnClickListener {
            controller.state.addSheetOpen = true
            controller.refresh()
        }
    }
    val box = FrameLayout(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            palette.dp(context, 96)
        )
        background = roundedBorder(palette.surface2, palette.border, 14, context, palette)
    }
    val icon = ImageView(context).apply {
        setImageResource(R.drawable.ic_plus)
        imageTintList = android.content.res.ColorStateList.valueOf(palette.blue)
    }
    val iconSize = palette.dp(context, 32)
    box.addView(icon, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
    tile.addView(box)
    val label = textView(context, palette, "追加", 13f, palette.text, medium = true)
    label.setPadding(0, palette.dp(context, 8), 0, 0)
    tile.addView(label)
    return tile
}

/**
 * 番組追加シート（下から出る）。RSSのURLを入れると、そのフィードを候補として表示する。
 * 第1段階は試作動作で、実際のRSS取得は第2段階。
 */
fun addShowSheet(context: Context, palette: Palette, controller: Controller): View {
    val state = controller.state
    val overlay = FrameLayout(context).apply {
        setBackgroundColor(palette.scrim)
        isClickable = true
        setOnClickListener {
            state.addSheetOpen = false
            controller.refresh()
        }
    }

    val sheet = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(palette.bg, 20, context, palette)
        setPadding(
            palette.dp(context, 20), palette.dp(context, 10),
            palette.dp(context, 20), palette.dp(context, 20)
        )
        isClickable = true
    }

    // つまみ
    val handle = View(context).apply {
        background = rounded(palette.border, 3, context, palette)
        layoutParams = LinearLayout.LayoutParams(
            palette.dp(context, 40), palette.dp(context, 4)
        ).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = palette.dp(context, 14)
        }
    }
    sheet.addView(handle)

    val heading = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    heading.addView(
        textView(context, palette, "番組を追加", 19f, palette.text, bold = true),
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )
    heading.addView(
        iconButton(context, palette, R.drawable.ic_close, palette.text, "閉じる") {
            state.addSheetOpen = false
            controller.refresh()
        }
    )
    sheet.addView(heading)

    // RSS URL入力欄
    val inputRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = roundedBorder(palette.surface2, palette.border, 24, context, palette)
        setPadding(
            palette.dp(context, 14), palette.dp(context, 4),
            palette.dp(context, 6), palette.dp(context, 4)
        )
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = palette.dp(context, 12) }
    }
    val searchIcon = ImageView(context).apply {
        setImageResource(R.drawable.ic_search)
        imageTintList = android.content.res.ColorStateList.valueOf(palette.muted)
        layoutParams = LinearLayout.LayoutParams(
            palette.dp(context, 20), palette.dp(context, 20)
        )
    }
    inputRow.addView(searchIcon)

    val input = EditText(context).apply {
        hint = "RSSのURL"
        setHintTextColor(palette.faint)
        setTextColor(palette.text)
        textSize = 15f
        background = null
        setSingleLine(true)
        setPadding(palette.dp(context, 10), palette.dp(context, 10), palette.dp(context, 6), palette.dp(context, 10))
    }
    inputRow.addView(
        input,
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )

    val candidateNote = textView(
        context, palette, "RSSのURLを入力してください", 12f, palette.muted
    )
    val candidateList = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }

    fun renderCandidates() {
        val query = input.text.toString().trim()
        val candidates = candidatesFor(query)
        candidateNote.text = when {
            query.isEmpty() -> "RSSのURLを入力してください"
            isUrlLike(query) -> "URLから候補を表示しています"
            else -> "「$query」の候補です"
        }
        candidateList.removeAllViews()
        if (candidates.isEmpty()) {
            val empty = textView(
                context, palette,
                "候補が見つかりませんでした。RSSのURLを入力してください。",
                14f, palette.muted
            )
            empty.setPadding(0, palette.dp(context, 16), 0, palette.dp(context, 8))
            candidateList.addView(empty)
        } else {
            candidates.forEach { candidate ->
                candidateList.addView(
                    candidateRow(context, palette, controller, candidate) {
                        renderCandidates()
                    }
                )
            }
        }
    }

    val showButton = textView(context, palette, "候補を表示", 14f, palette.onBlue, bold = true).apply {
        background = rounded(palette.blue, 20, context, palette)
        setPadding(
            palette.dp(context, 14), palette.dp(context, 9),
            palette.dp(context, 14), palette.dp(context, 9)
        )
        isClickable = true
        setOnClickListener { renderCandidates() }
    }
    inputRow.addView(showButton)
    sheet.addView(inputRow)

    val candidateHeading = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, palette.dp(context, 18), 0, palette.dp(context, 4))
    }
    candidateHeading.addView(
        textView(context, palette, "候補", 16f, palette.text, bold = true),
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )
    candidateHeading.addView(candidateNote)
    sheet.addView(candidateHeading)
    sheet.addView(candidateList)

    val note = textView(
        context, palette,
        "Museから送られた購読リンクや共有を開いた場合も、ここで確認して登録します。",
        12f, palette.muted
    ).apply {
        setLineSpacing(0f, 1.35f)
        setPadding(0, palette.dp(context, 16), 0, 0)
    }
    sheet.addView(note)

    input.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) {
            renderCandidates()
        }
    })
    renderCandidates()

    overlay.addView(
        sheet,
        FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        )
    )
    return overlay
}

private fun isUrlLike(query: String): Boolean =
    query.startsWith("http://", ignoreCase = true) ||
        query.startsWith("https://", ignoreCase = true) ||
        query.contains(".xml") ||
        query.contains("/feed")

private fun candidatesFor(query: String): List<Candidate> {
    if (query.isEmpty()) return SampleData.candidateCatalog.take(3)
    if (isUrlLike(query)) {
        val host = try {
            URI(query).host ?: "RSSフィード"
        } catch (e: Exception) {
            "RSSフィード"
        }
        return listOf(
            Candidate(
                id = "url:$query",
                title = "入力したRSSフィード",
                publisher = host,
                description = query,
                artLabel = "RSS",
                artStart = 0xFF1557B0.toInt(),
                artEnd = 0xFF7BAAF7.toInt(),
                keywords = query
            )
        )
    }
    val normalized = query.lowercase()
    return SampleData.candidateCatalog.filter { candidate ->
        "${candidate.title} ${candidate.publisher} ${candidate.description} ${candidate.keywords}"
            .lowercase()
            .contains(normalized)
    }
}

private fun candidateRow(
    context: Context,
    palette: Palette,
    controller: Controller,
    candidate: Candidate,
    onAdded: () -> Unit
): View {
    val state = controller.state
    val added = state.subscribedIds.contains(candidate.id)

    val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, palette.dp(context, 10), 0, palette.dp(context, 10))
    }
    val artShow = Show(
        id = candidate.id,
        title = candidate.title,
        publisher = candidate.publisher,
        description = candidate.description,
        artLabel = candidate.artLabel,
        artStart = candidate.artStart,
        artEnd = candidate.artEnd
    )
    row.addView(
        artwork(context, palette, artShow, 52, label = candidate.artLabel, labelSizeSp = 11f, radiusDp = 10)
    )

    val copy = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(palette.dp(context, 14), 0, palette.dp(context, 10), 0)
    }
    copy.addView(textView(context, palette, candidate.title, 15f, palette.text, medium = true))
    val sub = textView(
        context, palette,
        "${candidate.publisher} ・ ${candidate.description}",
        13f, palette.muted
    ).apply {
        maxLines = 2
        ellipsize = android.text.TextUtils.TruncateAt.END
        setLineSpacing(0f, 1.3f)
        setPadding(0, palette.dp(context, 4), 0, 0)
    }
    copy.addView(sub)
    row.addView(copy, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

    val button = textView(
        context, palette,
        if (added) "購読中" else "購読",
        14f,
        if (added) palette.muted else palette.blue,
        bold = true
    ).apply {
        background = roundedBorder(
            palette.bg,
            if (added) palette.border else palette.blue,
            18, context, palette
        )
        setPadding(
            palette.dp(context, 16), palette.dp(context, 8),
            palette.dp(context, 16), palette.dp(context, 8)
        )
        isClickable = !added
        if (!added) {
            setOnClickListener {
                state.addCandidate(candidate)
                controller.toast("「${candidate.title}」を購読しました（仮）")
                onAdded()
            }
        }
    }
    row.addView(button)
    return row
}
