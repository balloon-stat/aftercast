package com.balloonstat.aftercast.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.balloonstat.aftercast.model.Episode
import com.balloonstat.aftercast.model.ParsedFeed
import com.balloonstat.aftercast.model.PlayState
import com.balloonstat.aftercast.model.Priority
import com.balloonstat.aftercast.model.Show

/**
 * 購読番組とエピソードの保存（SQLite）。
 * フィード再取得時は番組・エピソードの情報だけを更新し、
 * 再生位置・再生状態・キュー／ダウンロードの見た目・優先順位・購読状態は残す。
 */
class Database(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "aftercast.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE shows (
                id TEXT PRIMARY KEY,
                feed_url TEXT NOT NULL,
                title TEXT NOT NULL,
                publisher TEXT NOT NULL DEFAULT '',
                description TEXT NOT NULL DEFAULT '',
                artwork_url TEXT NOT NULL DEFAULT '',
                art_label TEXT NOT NULL DEFAULT '',
                art_start INTEGER NOT NULL DEFAULT 0,
                art_end INTEGER NOT NULL DEFAULT 0,
                priority TEXT NOT NULL DEFAULT 'NORMAL',
                subscribed INTEGER NOT NULL DEFAULT 1,
                updated_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE episodes (
                id TEXT PRIMARY KEY,
                show_id TEXT NOT NULL,
                guid TEXT NOT NULL,
                title TEXT NOT NULL,
                description TEXT NOT NULL DEFAULT '',
                audio_url TEXT NOT NULL,
                artwork_url TEXT NOT NULL DEFAULT '',
                published_at INTEGER NOT NULL DEFAULT 0,
                duration_sec INTEGER NOT NULL DEFAULT 0,
                position_sec INTEGER NOT NULL DEFAULT 0,
                play_state TEXT NOT NULL DEFAULT 'UNPLAYED',
                in_queue INTEGER NOT NULL DEFAULT 0,
                downloaded INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_episodes_show ON episodes(show_id, published_at DESC)")
        db.execSQL("CREATE INDEX idx_episodes_published ON episodes(published_at DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // まだ版は1だけ。今後の段階で必要になったらここで移行する。
    }

    // ---- 読み込み ----

    fun loadShows(): List<Show> {
        val shows = mutableListOf<Show>()
        readableDatabase.query(
            "shows", null, null, null, null, null, "title COLLATE NOCASE ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                shows.add(
                    Show(
                        id = cursor.getString(0),
                        feedUrl = cursor.getString(1),
                        title = cursor.getString(2),
                        publisher = cursor.getString(3),
                        description = cursor.getString(4),
                        artworkUrl = cursor.getString(5),
                        artLabel = cursor.getString(6),
                        artStart = cursor.getInt(7),
                        artEnd = cursor.getInt(8),
                        priority = runCatching { Priority.valueOf(cursor.getString(9)) }
                            .getOrDefault(Priority.NORMAL),
                        subscribed = cursor.getInt(10) != 0,
                    )
                )
            }
        }
        return shows
    }

    /** ホーム用：購読中番組のエピソードを新しい順に。 */
    fun loadHomeEpisodes(limit: Int = 50): List<Episode> =
        queryEpisodes(
            """
            SELECT e.* FROM episodes e
            JOIN shows s ON s.id = e.show_id
            WHERE s.subscribed = 1
            ORDER BY e.published_at DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(limit.toString())
        )

    /** 番組詳細用：その番組のエピソードを新しい順に。 */
    fun loadEpisodesOf(showId: String, limit: Int = 200): List<Episode> =
        queryEpisodes(
            "SELECT * FROM episodes WHERE show_id = ? ORDER BY published_at DESC LIMIT ?",
            arrayOf(showId, limit.toString())
        )

    fun loadEpisode(id: String): Episode? =
        queryEpisodes("SELECT * FROM episodes WHERE id = ?", arrayOf(id)).firstOrNull()

    private fun queryEpisodes(sql: String, args: Array<String>): List<Episode> {
        val episodes = mutableListOf<Episode>()
        readableDatabase.rawQuery(sql, args).use { cursor ->
            while (cursor.moveToNext()) {
                episodes.add(
                    Episode(
                        id = cursor.getString(0),
                        showId = cursor.getString(1),
                        guid = cursor.getString(2),
                        title = cursor.getString(3),
                        description = cursor.getString(4),
                        audioUrl = cursor.getString(5),
                        artworkUrl = cursor.getString(6),
                        publishedAt = cursor.getLong(7),
                        durationSec = cursor.getInt(8),
                        positionSec = cursor.getInt(9),
                        playState = runCatching { PlayState.valueOf(cursor.getString(10)) }
                            .getOrDefault(PlayState.UNPLAYED),
                        inQueue = cursor.getInt(11) != 0,
                        downloaded = cursor.getInt(12) != 0,
                    )
                )
            }
        }
        return episodes
    }

    // ---- 書き込み ----

    /**
     * フィードの内容を保存する。新規購読のときは subscribed=true で入れる。
     * 既存の番組では優先順位と購読状態を、既存エピソードでは
     * 再生位置・再生状態・キュー／ダウンロードをそのまま残す。
     */
    fun saveFeed(feed: ParsedFeed, subscribe: Boolean) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val show = feed.show
            val existing = db.query(
                "shows", arrayOf("priority", "subscribed"), "id = ?",
                arrayOf(show.id), null, null, null
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) to cursor.getInt(1) else null
            }
            val showValues = ContentValues().apply {
                put("id", show.id)
                put("feed_url", show.feedUrl)
                put("title", show.title)
                put("publisher", show.publisher)
                put("description", show.description)
                put("artwork_url", show.artworkUrl)
                put("art_label", show.artLabel)
                put("art_start", show.artStart)
                put("art_end", show.artEnd)
                put("priority", existing?.first ?: show.priority.name)
                put(
                    "subscribed",
                    when {
                        subscribe -> 1
                        existing != null -> existing.second
                        else -> if (show.subscribed) 1 else 0
                    }
                )
                put("updated_at", System.currentTimeMillis())
            }
            db.insertWithOnConflict(
                "shows", null, showValues, SQLiteDatabase.CONFLICT_REPLACE
            )

            for (episode in feed.episodes) {
                val old = db.query(
                    "episodes",
                    arrayOf("position_sec", "play_state", "in_queue", "downloaded", "duration_sec"),
                    "id = ?", arrayOf(episode.id), null, null, null
                ).use { cursor ->
                    if (cursor.moveToFirst()) {
                        listOf(
                            cursor.getInt(0), cursor.getString(1),
                            cursor.getInt(2), cursor.getInt(3), cursor.getInt(4)
                        )
                    } else null
                }
                val values = ContentValues().apply {
                    put("id", episode.id)
                    put("show_id", episode.showId)
                    put("guid", episode.guid)
                    put("title", episode.title)
                    put("description", episode.description)
                    put("audio_url", episode.audioUrl)
                    put("artwork_url", episode.artworkUrl)
                    put("published_at", episode.publishedAt)
                    // フィードに長さが無いときは、再生で分かった長さを残す
                    put(
                        "duration_sec",
                        if (episode.durationSec > 0) episode.durationSec
                        else (old?.get(4) as? Int) ?: 0
                    )
                    put("position_sec", (old?.get(0) as? Int) ?: episode.positionSec)
                    put("play_state", (old?.get(1) as? String) ?: episode.playState.name)
                    put("in_queue", (old?.get(2) as? Int) ?: if (episode.inQueue) 1 else 0)
                    put("downloaded", (old?.get(3) as? Int) ?: if (episode.downloaded) 1 else 0)
                }
                db.insertWithOnConflict(
                    "episodes", null, values, SQLiteDatabase.CONFLICT_REPLACE
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun setSubscribed(showId: String, subscribed: Boolean) {
        writableDatabase.update(
            "shows",
            ContentValues().apply { put("subscribed", if (subscribed) 1 else 0) },
            "id = ?", arrayOf(showId)
        )
    }

    fun setPriority(showId: String, priority: Priority) {
        writableDatabase.update(
            "shows",
            ContentValues().apply { put("priority", priority.name) },
            "id = ?", arrayOf(showId)
        )
    }

    /** 再生位置と再生状態を保存する。長さが分かったときはそれも保存する。 */
    fun savePlayback(episodeId: String, positionSec: Int, state: PlayState, durationSec: Int) {
        val values = ContentValues().apply {
            put("position_sec", positionSec)
            put("play_state", state.name)
            if (durationSec > 0) put("duration_sec", durationSec)
        }
        writableDatabase.update("episodes", values, "id = ?", arrayOf(episodeId))
    }

    /** キューに入っているエピソードのid（ホーム表示分に限らない）。 */
    fun loadQueuedIds(): Set<String> = loadIdsWhere("in_queue = 1")

    /** ダウンロード済み表示のエピソードのid。 */
    fun loadDownloadedIds(): Set<String> = loadIdsWhere("downloaded = 1")

    private fun loadIdsWhere(where: String): Set<String> {
        val ids = mutableSetOf<String>()
        readableDatabase.query(
            "episodes", arrayOf("id"), where, null, null, null, null
        ).use { cursor ->
            while (cursor.moveToNext()) ids.add(cursor.getString(0))
        }
        return ids
    }

    /**
     * 停止位置を忘れる（キューから外したとき）。
     * 途中だったものは未再生に戻す。再生済みはそのまま。
     */
    fun clearPosition(episodeId: String) {
        writableDatabase.execSQL(
            """
            UPDATE episodes
            SET position_sec = 0,
                play_state = CASE WHEN play_state = 'IN_PROGRESS'
                                  THEN 'UNPLAYED' ELSE play_state END
            WHERE id = ?
            """.trimIndent(),
            arrayOf(episodeId)
        )
    }

    /** 最後まで再生したとき：再生済みにし、位置を消してキューからも外す。 */
    fun markPlayed(episodeId: String, durationSec: Int) {
        val values = ContentValues().apply {
            put("position_sec", 0)
            put("play_state", PlayState.PLAYED.name)
            put("in_queue", 0)
            if (durationSec > 0) put("duration_sec", durationSec)
        }
        writableDatabase.update("episodes", values, "id = ?", arrayOf(episodeId))
    }

    fun setInQueue(episodeId: String, inQueue: Boolean) {
        writableDatabase.update(
            "episodes",
            ContentValues().apply { put("in_queue", if (inQueue) 1 else 0) },
            "id = ?", arrayOf(episodeId)
        )
    }

    fun setDownloaded(episodeId: String, downloaded: Boolean) {
        writableDatabase.update(
            "episodes",
            ContentValues().apply { put("downloaded", if (downloaded) 1 else 0) },
            "id = ?", arrayOf(episodeId)
        )
    }
}
