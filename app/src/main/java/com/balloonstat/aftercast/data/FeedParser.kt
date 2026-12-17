package com.balloonstat.aftercast.data

import com.balloonstat.aftercast.model.Episode
import com.balloonstat.aftercast.model.ParsedFeed
import com.balloonstat.aftercast.model.Show
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import javax.xml.parsers.DocumentBuilderFactory

/**
 * RSSフィードの解析（Android標準のDOMパーサー）。
 * RSS 2.0 の channel / item と iTunes 拡張（itunes:image、itunes:author、
 * itunes:duration など）に対応する。Androidに依存しない書き方にしてあるので、
 * JVM上でも単体で動作確認できる。
 */
object FeedParser {

    class FeedParseException(message: String) : Exception(message)

    fun parse(input: InputStream, feedUrl: String): ParsedFeed {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            // 外部実体は読まない（XXE対策）。Androidの実装で未対応の場合は無視する
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        }
        val document = try {
            factory.newDocumentBuilder().parse(input)
        } catch (e: Exception) {
            throw FeedParseException("フィードを読み取れませんでした（XMLの形式が違うようです）")
        }

        val channel = document.getElementsByTagNameNS("*", "channel").item(0) as? Element
            ?: throw FeedParseException("RSSフィードではないようです（channelが見つかりません）")

        val title = childText(channel, "title").ifBlank { "（無題の番組）" }
        val publisher = firstNonBlank(
            childText(channel, "author"),          // itunes:author
            childText(channel, "managingEditor"),
            ownerName(channel),
        )
        val description = stripHtml(
            firstNonBlank(
                childText(channel, "description"),
                childText(channel, "summary"),
                childText(channel, "subtitle"),
            )
        )
        val artworkUrl = firstNonBlank(
            childAttr(channel, "image", "href"),   // itunes:image href
            channelImageUrl(channel),              // RSS標準の image/url
        )

        val show = Show(
            id = feedUrl,
            feedUrl = feedUrl,
            title = title,
            publisher = publisher,
            description = description,
            artworkUrl = artworkUrl,
            artLabel = shortArtLabel(title),
            artStart = colorFor(feedUrl, 0),
            artEnd = colorFor(feedUrl, 1),
        )

        val episodes = mutableListOf<Episode>()
        val items = channel.getElementsByTagNameNS("*", "item")
        for (i in 0 until items.length) {
            val item = items.item(i) as? Element ?: continue
            val audioUrl = enclosureUrl(item)
            if (audioUrl.isBlank()) continue // 音声の無い項目はエピソードとして扱わない
            val epTitle = childText(item, "title").ifBlank { "（無題のエピソード）" }
            val guid = firstNonBlank(childText(item, "guid"), audioUrl)
            episodes.add(
                Episode(
                    id = "$feedUrl\n$guid",
                    showId = feedUrl,
                    guid = guid,
                    title = epTitle,
                    description = stripHtml(
                        firstNonBlank(
                            childText(item, "description"),
                            childText(item, "summary"),
                            childText(item, "subtitle"),
                        )
                    ),
                    audioUrl = audioUrl,
                    artworkUrl = firstNonBlank(childAttr(item, "image", "href"), artworkUrl),
                    publishedAt = parseDate(
                        firstNonBlank(childText(item, "pubDate"), childText(item, "date"))
                    ),
                    durationSec = parseDuration(childText(item, "duration")),
                )
            )
        }
        if (episodes.isEmpty()) {
            throw FeedParseException("エピソード（音声ファイル）が見つかりませんでした")
        }
        episodes.sortByDescending { it.publishedAt }
        return ParsedFeed(show, episodes)
    }

    // ---- 要素の取り出し ----

    /** 直下の子要素（名前空間は問わない）のテキスト。 */
    private fun childText(parent: Element, localName: String): String {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType == Node.ELEMENT_NODE && localNameOf(node) == localName) {
                return node.textContent?.trim().orEmpty()
            }
        }
        return ""
    }

    private fun childAttr(parent: Element, localName: String, attr: String): String {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType == Node.ELEMENT_NODE && localNameOf(node) == localName) {
                val value = (node as Element).getAttribute(attr)
                if (!value.isNullOrBlank()) return value.trim()
            }
        }
        return ""
    }

    private fun localNameOf(node: Node): String =
        node.localName ?: node.nodeName.substringAfter(':')

    private fun ownerName(channel: Element): String {
        val children = channel.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType == Node.ELEMENT_NODE && localNameOf(node) == "owner") {
                return childText(node as Element, "name")
            }
        }
        return ""
    }

    private fun channelImageUrl(channel: Element): String {
        val children = channel.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType == Node.ELEMENT_NODE && localNameOf(node) == "image") {
                val url = childText(node as Element, "url")
                if (url.isNotBlank()) return url
            }
        }
        return ""
    }

    private fun enclosureUrl(item: Element): String {
        val children = item.childNodes
        var fallback = ""
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType != Node.ELEMENT_NODE) continue
            when (localNameOf(node)) {
                "enclosure" -> {
                    val el = node as Element
                    val url = el.getAttribute("url")?.trim().orEmpty()
                    val type = el.getAttribute("type")?.trim().orEmpty()
                    if (url.isNotBlank() && (type.startsWith("audio") || type.isBlank())) {
                        return url
                    }
                    if (url.isNotBlank() && fallback.isBlank()) fallback = url
                }
                "content" -> { // media:content
                    val el = node as Element
                    val url = el.getAttribute("url")?.trim().orEmpty()
                    val type = el.getAttribute("type")?.trim().orEmpty()
                    if (url.isNotBlank() && type.startsWith("audio") && fallback.isBlank()) {
                        fallback = url
                    }
                }
            }
        }
        return fallback
    }

    // ---- 値の変換 ----

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    /** HTMLタグと実体参照を取り除いて素のテキストにする。 */
    fun stripHtml(raw: String): String {
        if (raw.isBlank()) return ""
        var text = raw
            .replace(Regex("(?is)<br\\s*/?>"), "\n")
            .replace(Regex("(?is)</p>"), "\n")
            .replace(Regex("(?is)<[^>]+>"), "")
        text = text
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&amp;", "&")
        return text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            .joinToString("\n").trim()
    }

    /** itunes:duration（秒数、または mm:ss / hh:mm:ss）を秒にする。 */
    fun parseDuration(raw: String): Int {
        val value = raw.trim()
        if (value.isEmpty()) return 0
        value.toDoubleOrNull()?.let { return it.toInt() }
        val parts = value.split(":").map { it.trim().toIntOrNull() ?: return 0 }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> 0
        }
    }

    private val datePatterns = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm:ss zzz",
        "EEE, d MMM yyyy HH:mm:ss Z",
        "dd MMM yyyy HH:mm:ss Z",
        "yyyy-MM-dd'T'HH:mm:ssZ",
        "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd HH:mm:ss",
    )

    /** pubDate（RFC 822形式など）を epoch ミリ秒にする。読めなければ0。 */
    fun parseDate(raw: String): Long {
        val value = raw.trim()
        if (value.isEmpty()) return 0L
        // ISO8601の +09:00 形式は +0900 に直してから読む
        val normalized = value.replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2")
        for (pattern in datePatterns) {
            try {
                val format = SimpleDateFormat(pattern, Locale.US).apply {
                    // 曜日の表記がずれているフィードもあるため、厳密にはしない
                    if (pattern.endsWith("'Z'")) timeZone = TimeZone.getTimeZone("UTC")
                }
                return format.parse(normalized)?.time ?: continue
            } catch (e: Exception) {
                // 次の形式を試す
            }
        }
        return 0L
    }

    /** アートワーク画像が無いときの仮ラベル（番組名の頭を短く）。 */
    private fun shortArtLabel(title: String): String {
        val compact = title.replace(Regex("\\s+"), "")
        return if (compact.length <= 8) compact else compact.take(8)
    }

    private val palettePairs = listOf(
        0xFF1557B0.toInt() to 0xFF7BAAF7.toInt(),
        0xFF7B1FA2.toInt() to 0xFFCE93D8.toInt(),
        0xFF00695C.toInt() to 0xFF80CBC4.toInt(),
        0xFF8D4E00.toInt() to 0xFFF9AB78.toInt(),
        0xFFAD1457.toInt() to 0xFFF48FB1.toInt(),
        0xFF283593.toInt() to 0xFF9FA8DA.toInt(),
        0xFF37474F.toInt() to 0xFF90A4AE.toInt(),
        0xFF4E342E.toInt() to 0xFFBCAAA4.toInt(),
    )

    /** フィードURLから決まる仮アートワークの色（毎回同じ色になる）。 */
    private fun colorFor(feedUrl: String, which: Int): Int {
        val pair = palettePairs[(feedUrl.hashCode() and Int.MAX_VALUE) % palettePairs.size]
        return if (which == 0) pair.first else pair.second
    }
}
