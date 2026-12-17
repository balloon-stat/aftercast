package com.balloonstat.aftercast.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * アートワーク画像の取得とキャッシュ（メモリ＋端末内ファイル）。
 * 取得できなければ何もせず、仮のグラデーション表示のままにする。
 */
object ArtworkCache {

    private val memory = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val executor = Executors.newFixedThreadPool(3)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun load(context: Context, url: String, onLoaded: (Bitmap) -> Unit) {
        if (url.isBlank()) return
        memory.get(url)?.let {
            onLoaded(it)
            return
        }
        val appContext = context.applicationContext
        executor.execute {
            val bitmap = loadFromDisk(appContext, url) ?: download(appContext, url)
            if (bitmap != null) {
                memory.put(url, bitmap)
                mainHandler.post { onLoaded(bitmap) }
            }
        }
    }

    private fun cacheFile(context: Context, url: String): File {
        val dir = File(context.filesDir, "artwork").apply { mkdirs() }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(url.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(dir, digest)
    }

    private fun loadFromDisk(context: Context, url: String): Bitmap? {
        val file = cacheFile(context, url)
        if (!file.exists() || file.length() == 0L) return null
        return runCatching { decodeScaled(file.readBytes()) }.getOrNull()
    }

    private fun download(context: Context, url: String): Bitmap? {
        var connection: HttpURLConnection? = null
        return try {
            connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "aftercast/0.2 (Android podcast player)")
            if (connection.responseCode !in 200..299) return null
            val bytes = connection.inputStream.use { it.readBytes() }
            if (bytes.isEmpty() || bytes.size > 8 * 1024 * 1024) return null
            val bitmap = decodeScaled(bytes) ?: return null
            runCatching { cacheFile(context, url).writeBytes(bytes) }
            bitmap
        } catch (e: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    /** 大きすぎる画像は表示に十分な大きさまで縮小して読み込む。 */
    private fun decodeScaled(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 600 && bounds.outHeight / (sample * 2) >= 600) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}
