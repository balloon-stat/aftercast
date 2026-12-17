package com.balloonstat.aftercast.data

import com.balloonstat.aftercast.model.ParsedFeed
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * RSSフィードの取得（HttpURLConnection）。
 * 呼び出しはバックグラウンドスレッドで行うこと。
 */
object FeedFetcher {

    class FeedFetchException(message: String) : Exception(message)

    private const val USER_AGENT = "aftercast/0.2 (Android podcast player)"

    /** URL文字列を整える。http(s)でなければ例外。 */
    fun normalizeUrl(raw: String): String {
        val value = raw.trim()
        if (value.isEmpty()) throw FeedFetchException("RSSのURLを入力してください")
        val withScheme = when {
            value.startsWith("http://", ignoreCase = true) -> value
            value.startsWith("https://", ignoreCase = true) -> value
            value.startsWith("feed://", ignoreCase = true) ->
                "https://" + value.removePrefix("feed://").removePrefix("FEED://")
            // スキームが無く、ドメインらしい形なら https を補う
            value.contains('.') && !value.contains(' ') -> "https://$value"
            else -> throw FeedFetchException(
                "RSSのURLを入力してください（番組名での検索は今後の段階で用意します）"
            )
        }
        val url = try {
            URL(withScheme)
        } catch (e: Exception) {
            throw FeedFetchException("URLの形式が正しくないようです")
        }
        if (url.host.isNullOrBlank()) {
            throw FeedFetchException("URLの形式が正しくないようです")
        }
        return withScheme
    }

    /** フィードを取得して解析する。失敗時は分かりやすい例外を投げる。 */
    fun fetch(rawUrl: String): ParsedFeed {
        val feedUrl = normalizeUrl(rawUrl)
        var connection: HttpURLConnection? = null
        try {
            connection = open(feedUrl)
            val code = connection.responseCode
            if (code !in 200..299) {
                throw FeedFetchException("フィードを取得できませんでした（HTTP $code）")
            }
            val stream = if (connection.contentEncoding?.contains("gzip", true) == true) {
                GZIPInputStream(connection.inputStream)
            } else {
                connection.inputStream
            }
            return stream.use { FeedParser.parse(it, feedUrl) }
        } catch (e: FeedFetchException) {
            throw e
        } catch (e: FeedParser.FeedParseException) {
            throw FeedFetchException(e.message ?: "フィードを読み取れませんでした")
        } catch (e: IOException) {
            throw FeedFetchException("フィードを取得できませんでした（接続を確認してください）")
        } finally {
            connection?.disconnect()
        }
    }

    private fun open(feedUrl: String): HttpURLConnection {
        val connection = URL(feedUrl).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", USER_AGENT)
        connection.setRequestProperty(
            "Accept",
            "application/rss+xml, application/xml, text/xml, */*"
        )
        connection.setRequestProperty("Accept-Encoding", "gzip")
        return connection
    }
}
