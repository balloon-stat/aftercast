package com.balloonstat.aftercast.data

/**
 * 番組・エピソードの説明文の変換（Android非依存の純粋ロジック）。
 *
 * 説明文はフィードのHTMLをそのまま保存する。表示側では
 * [prepareDescriptionHtml] で整えてから Html.fromHtml に渡し、
 * 段落・改行・字下げ・リンクを再現する。短い表示（ホームのカード等）では
 * [descriptionPlainText] で素のテキストに戻して出す。
 *
 * 旧版で保存された素テキストの説明文も、[prepareDescriptionHtml] が
 * 改行と字下げを保ったHTMLに変えるため、そのまま表示できる。
 */

private val HTML_TAG = Regex("(?is)<[a-zA-Z][^>]*>")

/** 説明文にHTMLタグが含まれているかどうか。 */
fun descriptionLooksLikeHtml(raw: String): Boolean = HTML_TAG.containsMatchIn(raw)

/**
 * 説明文を素のテキストにする（短い表示用）。
 * リンクは文字だけが残り、段落と改行は改行になる。
 */
fun descriptionPlainText(raw: String): String {
    if (raw.isBlank()) return ""
    var text = raw
        .replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), "")
        .replace(Regex("(?is)<br\\s*/?>"), "\n")
        .replace(Regex("(?is)</(p|div|li|blockquote|h[1-6]|tr)>"), "\n")
        .replace(Regex("(?is)<[^>]+>"), "")
    text = decodeEntities(text)
    return text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        .joinToString("\n").trim()
}

/**
 * 説明文を Html.fromHtml に渡せる形に整える。
 *
 * - スクリプト・スタイル・画像・埋め込み等は取り除く（実行・表示しない）
 * - 字下げ（行頭の空白、段落・改行タグの直後の空白、&nbsp;）が
 *   表示で潰れないよう、行頭の空白を &nbsp; に変える
 * - 素テキスト（旧保存分やHTMLでない説明文）は、改行と字下げを保って
 *   HTMLに変え、URLはリンクにする
 */
fun prepareDescriptionHtml(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    return if (descriptionLooksLikeHtml(trimmed)) {
        prepareHtml(trimmed)
    } else {
        preparePlainText(trimmed)
    }
}

private fun prepareHtml(html: String): String {
    var text = html
        // 実行・埋め込み・画像は出さない（画像はプレースホルダも残さない）
        .replace(Regex("(?is)<(script|style|iframe|object|embed|form)[^>]*>.*?</\\1>"), "")
        .replace(Regex("(?is)<(img|input|embed|source|track)[^>]*/?>"), "")
        // 実体のノーブレークスペースは実体参照に揃える（潰れない字下げ）
        .replace("\u00A0", "&nbsp;")
    // 行頭の空白（HTMLソース上の字下げ）を &nbsp; に変える
    text = Regex("(?m)^([ \\t]+)").replace(text) { match ->
        indentToNbsp(match.groupValues[1])
    }
    // 段落・改行などのタグの直後の空白も字下げとして保つ
    text = Regex(
        "(?i)(</?(?:p|div|li|blockquote|h[1-6]|tr)[^>]*>|<br\\s*/?>)([ \\t]+)"
    ).replace(text) { match ->
        match.groupValues[1] + indentToNbsp(match.groupValues[2])
    }
    return text.trim()
}

private fun preparePlainText(plain: String): String {
    val lines = plain.replace("\r\n", "\n").replace('\r', '\n').split("\n")
    return lines.joinToString("<br>") { line ->
        val indent = line.takeWhile { it == ' ' || it == '\t' }
        val body = line.substring(indent.length).trimEnd()
        indentToNbsp(indent) + linkify(escapeHtml(body))
    }.trim()
}

/** 字下げの空白を、表示で潰れない &nbsp; の並びに変える（タブは4つ分）。 */
private fun indentToNbsp(indent: String): String =
    indent.map { if (it == '\t') "&nbsp;&nbsp;&nbsp;&nbsp;" else "&nbsp;" }
        .joinToString("")

private fun escapeHtml(text: String): String = text
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")

/** 素テキスト中のURLをリンクにする（末尾の句読点はリンクに含めない）。 */
private fun linkify(escaped: String): String =
    Regex("https?://[^\\s<]+").replace(escaped) { match ->
        val url = match.value.trimEnd('。', '、', '）', ')', '」', '】', '.', ',')
        val rest = match.value.substring(url.length)
        "<a href=\"$url\">$url</a>$rest"
    }

private fun decodeEntities(text: String): String = text
    .replace("&nbsp;", " ")
    .replace("&#160;", " ")
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&quot;", "\"")
    .replace("&#39;", "'")
    .replace("&apos;", "'")
    .replace("&amp;", "&")
