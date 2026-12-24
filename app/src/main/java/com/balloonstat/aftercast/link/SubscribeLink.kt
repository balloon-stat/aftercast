package com.balloonstat.aftercast.link

/**
 * 購読リンクと共有文章の解釈（第6段階：Museからの購読登録）。
 *
 * 受け取る形は3つ。
 * 1. aftercast専用の購読リンク `aftercast://subscribe?url=<URLエンコードしたRSSのURL>`
 * 2. 他のアプリからのテキスト共有（文章の中の最初のURLだけを対象にする）
 * 3. `feed://` で始まるリンク（httpsに読み替える）
 *
 * ここでは文字列の解釈だけを行い、取得や保存はしない
 * （URLの最終確認は data/FeedFetcher.normalizeUrl が行う）。
 * Androidに依存しないのでJVMで単体検証できる。
 */

/** ホームを開くリンク（aftercast://open）かどうか。 */
fun isOpenLink(link: String): Boolean {
    val value = link.trim()
    if (!value.startsWith("aftercast://", ignoreCase = true)) return false
    val rest = value.substring("aftercast://".length)
    val host = rest.takeWhile { it != '?' && it != '/' && it != '#' }
    return host.equals("open", ignoreCase = true)
}

/** aftercast専用の購読リンクを作る（RSSのURLはURLエンコードする）。 */
fun subscribeLinkFor(feedUrl: String): String =
    "aftercast://subscribe?url=" + percentEncode(feedUrl)

/**
 * リンク1つからRSSのURLを取り出す。取り出せなければ null。
 * aftercast専用リンク、feed://、http(s):// のいずれかを受け付ける。
 */
fun feedUrlFromLink(link: String): String? {
    val value = link.trim()
    return when {
        value.startsWith("aftercast://", ignoreCase = true) ->
            feedUrlFromSubscribeLink(value)
        value.startsWith("feed://", ignoreCase = true) ->
            // 購読追加で feed:// を補完している処理（FeedFetcher.normalizeUrl）と
            // 同じく https に読み替える
            "https://" + value.substring("feed://".length)
        value.startsWith("http://", ignoreCase = true) ||
            value.startsWith("https://", ignoreCase = true) -> value
        else -> null
    }
}

/** 共有された文章から最初のURLを取り出す。無ければ null。 */
fun firstFeedUrlInText(text: String): String? {
    for (match in URL_IN_TEXT.findAll(text)) {
        val candidate = trimTrailingPunctuation(match.value)
        feedUrlFromLink(candidate)?.let { return it }
    }
    return null
}

// 文章の中のURL候補。空白や引用符、日本語の閉じ括弧では区切る。
private val URL_IN_TEXT = Regex(
    """(?:aftercast://|feed://|https?://)[^\s<>"'）」』】]+""",
    RegexOption.IGNORE_CASE
)

/** `aftercast://subscribe?url=...` の url の値を取り出して戻す。 */
private fun feedUrlFromSubscribeLink(link: String): String? {
    val rest = link.substring("aftercast://".length)
    // ホストは subscribe だけを受け付ける（インテントフィルタと同じ範囲）
    val host = rest.takeWhile { it != '?' && it != '/' && it != '#' }
    if (!host.equals("subscribe", ignoreCase = true)) return null
    val queryStart = rest.indexOf('?')
    if (queryStart < 0) return null
    val query = rest.substring(queryStart + 1)
    // url の値はクエリの残り全部とする。エンコードされていないRSSのURLに
    // & が含まれていても途中で切れないようにするため（このリンクの
    // パラメータは url だけなので、残りを全部取って問題ない）。
    val valueStart = query.indexOf("url=")
    if (valueStart < 0) return null
    if (valueStart > 0 && query[valueStart - 1] != '&') return null
    val decoded = percentDecode(query.substring(valueStart + "url=".length)).trim()
    if (decoded.isEmpty()) return null
    return when {
        decoded.startsWith("feed://", ignoreCase = true) ->
            "https://" + decoded.substring("feed://".length)
        decoded.startsWith("http://", ignoreCase = true) ||
            decoded.startsWith("https://", ignoreCase = true) -> decoded
        // スキームが無く、ドメインらしい形なら https を補う
        decoded.contains('.') && !decoded.contains(' ') -> "https://$decoded"
        else -> null
    }
}

/**
 * 文章中のURLの末尾に付いた句読点や閉じ括弧を取り除く。
 * URL自体に含まれる括弧（開きと閉じが揃っているもの）は残す。
 */
private fun trimTrailingPunctuation(url: String): String {
    var value = url
    while (value.isNotEmpty()) {
        val last = value.last()
        val drop = when {
            last in ".,;:!?。、・" -> true
            last == ')' -> value.count { it == ')' } > value.count { it == '(' }
            last == ']' -> value.count { it == ']' } > value.count { it == '[' }
            last == '}' -> value.count { it == '}' } > value.count { it == '{' }
            else -> false
        }
        if (!drop) break
        value = value.dropLast(1)
    }
    return value
}

/** URLエンコード（予約されていない文字以外を %XX にする）。 */
private fun percentEncode(value: String): String {
    val builder = StringBuilder()
    for (byte in value.toByteArray(Charsets.UTF_8)) {
        val code = byte.toInt() and 0xFF
        val ch = code.toChar()
        if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' ||
            ch == '-' || ch == '.' || ch == '_' || ch == '~'
        ) {
            builder.append(ch)
        } else {
            builder.append('%')
            builder.append("0123456789ABCDEF"[code shr 4])
            builder.append("0123456789ABCDEF"[code and 0x0F])
        }
    }
    return builder.toString()
}

/**
 * %XX の復号。+ はそのまま残す（購読リンクは encodeURIComponent 相当の
 * 形で作るため、+ は空白ではなく文字そのものとして扱う）。
 * 形式が壊れた % はそのまま残す。
 */
private fun percentDecode(value: String): String {
    if (!value.contains('%')) return value
    val bytes = mutableListOf<Byte>()
    var i = 0
    while (i < value.length) {
        val ch = value[i]
        val decoded = if (ch == '%' && i + 2 < value.length) {
            val high = Character.digit(value[i + 1], 16)
            val low = Character.digit(value[i + 2], 16)
            if (high >= 0 && low >= 0) (high shl 4) or low else -1
        } else {
            -1
        }
        if (decoded >= 0) {
            bytes.add(decoded.toByte())
            i += 3
        } else {
            // % 以外の文字はUTF-8のバイト列としてそのまま通す
            val end = i + Character.charCount(value.codePointAt(i))
            value.substring(i, end).toByteArray(Charsets.UTF_8)
                .forEach { bytes.add(it) }
            i = end
        }
    }
    return String(bytes.toByteArray(), Charsets.UTF_8)
}
