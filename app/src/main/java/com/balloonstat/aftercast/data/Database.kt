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
import com.balloonstat.aftercast.home.HomeFilter
import com.balloonstat.aftercast.queue.FeedSaveMode
import com.balloonstat.aftercast.queue.feedSaveMode
import com.balloonstat.aftercast.queue.newEpisodeState

/**
 * 購読番組とエピソードの保存（SQLite）。
 * フィード再取得時は番組・エピソードの情報だけを更新し、
 * 再生位置・再生状態・キュー／ダウンロード／新着・優先順位・購読状態は残す。
 * 新しく見つかったエピソードの扱い（初回購読では待ちに入れず、
 * 購読中の更新は新着として待ちに入れる）は queue/QueuePolicy.kt の判定に従う。
 */
/** フィード保存の結果（場面の区別と、新着として待ちに入れたエピソード）。 */
data class SaveFeedResult(
    val mode: FeedSaveMode,
    /** 新しく見つかって新着として待ちに入れたエピソード（公開日時の古い順）。 */
    val newQueuedEpisodes: List<Episode>,
) {
    val newQueuedCount: Int get() = newQueuedEpisodes.size
}

class Database(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "aftercast.db", null, 6) {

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
                updated_at INTEGER NOT NULL DEFAULT 0,
                archived INTEGER NOT NULL DEFAULT 0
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
                downloaded INTEGER NOT NULL DEFAULT 0,
                is_new INTEGER NOT NULL DEFAULT 0,
                queue_seq INTEGER NOT NULL DEFAULT 0,
                download_size INTEGER NOT NULL DEFAULT 0,
                favorite INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_episodes_show ON episodes(show_id, published_at DESC)")
        db.execSQL("CREATE INDEX idx_episodes_published ON episodes(published_at DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // 版1→2（第3段階）：新着フラグを追加する。
        // 既存の購読・再生位置・状態はそのまま残し、新着は無し（0）から始める。
        if (oldVersion < 2) {
            db.execSQL(
                "ALTER TABLE episodes ADD COLUMN is_new INTEGER NOT NULL DEFAULT 0"
            )
        }
        // 版2→3（第3段階修正）：キューに入れた順の連番を追加する。
        // 既にキューに入っている分には、移行時点の並び
        // （優先順位の高い順、同じ中では公開日時の古い順）を保つよう
        // 1から順に割り当てる。購読・位置・状態・キュー入りはそのまま残す。
        if (oldVersion < 3) {
            db.execSQL(
                "ALTER TABLE episodes ADD COLUMN queue_seq INTEGER NOT NULL DEFAULT 0"
            )
            val ids = mutableListOf<String>()
            db.rawQuery(
                """
                SELECT e.id FROM episodes e
                JOIN shows s ON s.id = e.show_id
                WHERE e.in_queue = 1
                ORDER BY CASE s.priority
                             WHEN 'HIGHEST' THEN 0
                             WHEN 'LOW' THEN 2
                             ELSE 1
                         END,
                         e.published_at ASC, e.id ASC
                """.trimIndent(),
                null
            ).use { cursor ->
                while (cursor.moveToNext()) ids.add(cursor.getString(0))
            }
            ids.forEachIndexed { index, id ->
                db.update(
                    "episodes",
                    ContentValues().apply { put("queue_seq", (index + 1).toLong()) },
                    "id = ?", arrayOf(id)
                )
            }
        }
        // 版3→4（第7段階）：ダウンロードしたファイルの大きさを追加する。
        // 既存の購読・再生位置・状態・キュー・ダウンロード済み表示はそのまま残す。
        // 旧版のダウンロード済み表示は実ファイルが無いため、起動時の
        // 食い違い直し（AppState）で未ダウンロードに戻る。
        if (oldVersion < 4) {
            db.execSQL(
                "ALTER TABLE episodes ADD COLUMN download_size INTEGER NOT NULL DEFAULT 0"
            )
        }
        // 版4→5：番組のアーカイブを追加する。既存の番組はアーカイブ無しから始める。
        if (oldVersion < 5) {
            db.execSQL(
                "ALTER TABLE shows ADD COLUMN archived INTEGER NOT NULL DEFAULT 0"
            )
        }
        // 版5→6：エピソードのお気に入りを追加する。
        if (oldVersion < 6) {
            db.execSQL(
                "ALTER TABLE episodes ADD COLUMN favorite INTEGER NOT NULL DEFAULT 0"
            )
        }
    }

    /** 次にキューへ入れるものへ割り当てる連番（既存の最大値+1）。 */
    private fun nextQueueSeq(db: SQLiteDatabase): Long =
        db.rawQuery("SELECT COALESCE(MAX(queue_seq), 0) FROM episodes", null)
            .use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) + 1 else 1L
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
                        archived = cursor.getInt(12) != 0,
                    )
                )
            }
        }
        return shows
    }

    /**
     * ホーム用：購読中番組のエピソードを表示する。
     * 絞り込み（home/HomeFilter.kt）があるときは、絞り込んだ結果に対して
     * 上限が効くよう、WHEREで絞ってからLIMITする。
     * 並びは「キュー」のときだけキューの順番（優先順位の高い順、同じ中では
     * キューに入れた順）で、他は新しい順。HomeFilter.sorted と一致させる。
     */
    fun loadHomeEpisodes(
        filter: HomeFilter? = null,
        limit: Int = 30,
        excludePlayed: Boolean = false
    ): List<Episode> {
        val filterCondition = when (filter) {
            null -> ""
            // 新着：フィード更新で新しく見つかって、まだ既読でないもの
            HomeFilter.NEW_EPISODES -> " AND e.is_new = 1"
            HomeFilter.DOWNLOADED -> " AND e.downloaded = 1"
            HomeFilter.QUEUED -> " AND e.in_queue = 1"
            HomeFilter.FAVORITES -> " AND e.favorite = 1"
        }
        // 「再生済みを除く」（絞り込みとは別のオン／オフ）。
        // 上限は除いた結果に対して効くよう、WHEREで除いてからLIMITする。
        val condition = filterCondition +
            if (excludePlayed) " AND e.play_state != 'PLAYED'" else ""
        val order = if (filter == HomeFilter.QUEUED) {
            """
            CASE s.priority
                WHEN 'HIGHEST' THEN 0
                WHEN 'LOW' THEN 2
                ELSE 1
            END, e.queue_seq ASC, e.id ASC
            """.trimIndent()
        } else {
            "e.published_at DESC, e.id ASC"
        }
        return queryEpisodes(
            """
            SELECT e.* FROM episodes e
            JOIN shows s ON s.id = e.show_id
            WHERE s.subscribed = 1 AND s.archived = 0$condition
            ORDER BY $order
            LIMIT ?
            """.trimIndent(),
            arrayOf(limit.toString())
        )
    }

    /** ホーム用エピソードの総数（「もっと見る」の残り件数表示用）。 */
    fun countHomeEpisodes(
        filter: HomeFilter? = null,
        excludePlayed: Boolean = false
    ): Int {
        val filterCondition = when (filter) {
            null -> ""
            HomeFilter.NEW_EPISODES -> " AND e.is_new = 1"
            HomeFilter.DOWNLOADED -> " AND e.downloaded = 1"
            HomeFilter.QUEUED -> " AND e.in_queue = 1"
            HomeFilter.FAVORITES -> " AND e.favorite = 1"
        }
        val condition = filterCondition +
            if (excludePlayed) " AND e.play_state != 'PLAYED'" else ""
        return readableDatabase.rawQuery(
            """
            SELECT COUNT(*) FROM episodes e
            JOIN shows s ON s.id = e.show_id
            WHERE s.subscribed = 1 AND s.archived = 0$condition
            """.trimIndent(),
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    /**
     * 番組詳細用：その番組のエピソードを新しい順に。
     * 表示は最初20件で「もっと見る」で50件ずつ増やす（保存自体は全件）。
     */
    fun loadEpisodesOf(showId: String, limit: Int = 20): List<Episode> =
        queryEpisodes(
            "SELECT * FROM episodes WHERE show_id = ? ORDER BY published_at DESC LIMIT ?",
            arrayOf(showId, limit.toString())
        )

    /** 番組詳細用：その番組のエピソード総数（「もっと見る」の残り件数表示用）。 */
    fun countEpisodesOf(showId: String): Int =
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM episodes WHERE show_id = ?",
            arrayOf(showId)
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) else 0 }

    fun loadEpisode(id: String): Episode? =
        queryEpisodes("SELECT * FROM episodes WHERE id = ?", arrayOf(id)).firstOrNull()

    /** 待ちの候補（購読中番組の、キュー入りで再生済みでないエピソード）。順序付けは QueuePolicy。 */
    fun loadQueueCandidates(): List<Episode> =
        queryEpisodes(
            """
            SELECT e.* FROM episodes e
            JOIN shows s ON s.id = e.show_id
            WHERE s.subscribed = 1 AND s.archived = 0 AND e.in_queue = 1 AND e.play_state != 'PLAYED'
            """.trimIndent(),
            emptyArray()
        )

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
                        isNew = cursor.getInt(13) != 0,
                        queueSeq = cursor.getLong(14),
                        downloadSize = cursor.getLong(15),
                        favorite = cursor.getInt(16) != 0,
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
     * 再生位置・再生状態・キュー／ダウンロード／新着をそのまま残す。
     * 新しく見つかったエピソードは場面に応じて扱う（QueuePolicy参照）：
     * 初回購読では待ちに入れず、購読中の更新は新着として待ちに入れ、
     * 再購読時は既存状態を変えず新規分も待ちに入れない。
     */
    fun saveFeed(feed: ParsedFeed, subscribe: Boolean): SaveFeedResult {
        val db = writableDatabase
        lateinit var mode: FeedSaveMode
        lateinit var newQueuedEpisodes: List<Episode>
        db.beginTransaction()
        try {
            val show = feed.show
            val existing = db.query(
                "shows", arrayOf("priority", "subscribed"), "id = ?",
                arrayOf(show.id), null, null, null
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) to cursor.getInt(1) else null
            }
            mode = feedSaveMode(existing?.second?.let { it != 0 }, subscribe)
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

            // 既存エピソードの状態を先に読み、新着として待ちに入る分には
            // 公開日時の古い順に連番を割り当てる（新着同士は時系列で聞けるように）。
            val oldById = feed.episodes.associate { episode ->
                episode.id to db.query(
                    "episodes",
                    arrayOf(
                        "position_sec", "play_state", "in_queue",
                        "downloaded", "duration_sec", "is_new", "queue_seq",
                        "download_size"
                    ),
                    "id = ?", arrayOf(episode.id), null, null, null
                ).use { cursor ->
                    if (cursor.moveToFirst()) {
                        listOf<Any>(
                            cursor.getInt(0), cursor.getString(1),
                            cursor.getInt(2), cursor.getInt(3),
                            cursor.getInt(4), cursor.getInt(5),
                            cursor.getLong(6), cursor.getLong(7)
                        )
                    } else null
                }
            }
            val newQueued = if (newEpisodeState(mode).inQueue) {
                feed.episodes
                    .filter { oldById[it.id] == null }
                    .sortedWith(compareBy({ it.publishedAt }, { it.id }))
            } else emptyList()
            var seq = nextQueueSeq(db)
            val seqById = newQueued.associate { it.id to seq++ }
            newQueuedEpisodes = newQueued

            for (episode in feed.episodes) {
                val old = oldById[episode.id]
                // 新規エピソードだけ、場面に応じた初期状態にする
                val initial = if (old == null) {
                    newEpisodeState(mode)
                } else null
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
                    put(
                        "in_queue",
                        (old?.get(2) as? Int)
                            ?: if (initial?.inQueue == true) 1 else 0
                    )
                    put("downloaded", (old?.get(3) as? Int) ?: if (episode.downloaded) 1 else 0)
                    put(
                        "is_new",
                        (old?.get(5) as? Int)
                            ?: if (initial?.isNew == true) 1 else 0
                    )
                    // 既存分は連番をそのまま残し、新着で待ちに入る分は割り当てた連番
                    put("queue_seq", (old?.get(6) as? Long) ?: seqById[episode.id] ?: 0L)
                    put("download_size", (old?.get(7) as? Long) ?: episode.downloadSize)
                }
                db.insertWithOnConflict(
                    "episodes", null, values, SQLiteDatabase.CONFLICT_REPLACE
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return SaveFeedResult(mode, newQueuedEpisodes)
    }

    fun setArchived(showId: String, archived: Boolean) {
        writableDatabase.update(
            "shows",
            ContentValues().apply { put("archived", if (archived) 1 else 0) },
            "id = ?", arrayOf(showId)
        )
    }

    fun setSubscribed(showId: String, subscribed: Boolean) {
        writableDatabase.update(
            "shows",
            ContentValues().apply { put("subscribed", if (subscribed) 1 else 0) },
            "id = ?", arrayOf(showId)
        )
    }

    /**
     * 番組の優先順位を設定する。
     * 「最優先」は1つの番組だけに付けられるため、設定するときは
     * 前に最優先だった他の番組をすべて「通常」に戻す。
     * 既存データで複数付いている場合も、この時点で1つに収まる
     * （起動時などに勝手には変えない）。
     */
    fun setPriority(showId: String, priority: Priority) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (priority == Priority.HIGHEST) {
                db.update(
                    "shows",
                    ContentValues().apply { put("priority", Priority.NORMAL.name) },
                    "priority = ? AND id != ?",
                    arrayOf(Priority.HIGHEST.name, showId)
                )
            }
            db.update(
                "shows",
                ContentValues().apply { put("priority", priority.name) },
                "id = ?", arrayOf(showId)
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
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

    /** お気に入りのエピソードのid。 */
    fun loadFavoriteIds(): Set<String> = loadIdsWhere("favorite = 1")

    fun setFavorite(episodeId: String, favorite: Boolean) {
        writableDatabase.update(
            "episodes",
            ContentValues().apply { put("favorite", if (favorite) 1 else 0) },
            "id = ?", arrayOf(episodeId)
        )
    }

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
                is_new = 0,
                play_state = CASE WHEN play_state = 'IN_PROGRESS'
                                  THEN 'UNPLAYED' ELSE play_state END
            WHERE id = ?
            """.trimIndent(),
            arrayOf(episodeId)
        )
    }

    /** 最後まで再生したとき：再生済みにし、位置を消してキューからも外す。新着でもなくなる。 */
    fun markPlayed(episodeId: String, durationSec: Int) {
        val values = ContentValues().apply {
            put("position_sec", 0)
            put("play_state", PlayState.PLAYED.name)
            put("in_queue", 0)
            put("is_new", 0)
            if (durationSec > 0) put("duration_sec", durationSec)
        }
        writableDatabase.update("episodes", values, "id = ?", arrayOf(episodeId))
    }

    /**
     * 「聞かない分を再生済みにする」の対象id。
     * 購読中番組の、キューに入っていない未再生のエピソード
     * （途中と現在のエピソードとお気に入りは含めない）。
     */
    fun loadUnplayedNotQueuedIds(excludeEpisodeId: String?): List<String> {
        val ids = mutableListOf<String>()
        readableDatabase.rawQuery(
            """
            SELECT e.id FROM episodes e
            JOIN shows s ON s.id = e.show_id
            WHERE s.subscribed = 1 AND s.archived = 0
              AND e.play_state = 'UNPLAYED'
              AND e.in_queue = 0
              AND e.favorite = 0
              AND (? IS NULL OR e.id != ?)
            """.trimIndent(),
            arrayOf(excludeEpisodeId, excludeEpisodeId)
        ).use { cursor ->
            while (cursor.moveToNext()) ids.add(cursor.getString(0))
        }
        return ids
    }

    /** 指定したエピソードをまとめて再生済みにする（新着でもなくなる）。 */
    fun markPlayedBulk(episodeIds: List<String>) {
        if (episodeIds.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val values = ContentValues().apply {
                put("position_sec", 0)
                put("play_state", PlayState.PLAYED.name)
                put("in_queue", 0)
                put("is_new", 0)
            }
            episodeIds.forEach { id ->
                db.update("episodes", values, "id = ?", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * 「すべて既読にする」：購読中番組の新着をすべて既読にする
     * （キューに入っているものも含む。再生中のものは再生開始時点で
     * 既読のはず）。再生状態、停止位置、キュー、ダウンロード済み
     * ファイルは変えない。既読にした件数を返す。
     */
    fun markAllRead(): Int {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val count = db.rawQuery(
                """
                SELECT COUNT(*) FROM episodes e
                JOIN shows s ON s.id = e.show_id
                WHERE s.subscribed = 1 AND s.archived = 0 AND e.is_new = 1
                """.trimIndent(),
                null
            ).use { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) else 0 }
            if (count > 0) {
                db.execSQL(
                    """
                    UPDATE episodes
                    SET is_new = 0
                    WHERE is_new = 1
                      AND show_id IN (SELECT id FROM shows WHERE subscribed = 1 AND archived = 0)
                    """.trimIndent()
                )
            }
            db.setTransactionSuccessful()
            return count
        } finally {
            db.endTransaction()
        }
    }

    fun setInQueue(episodeId: String, inQueue: Boolean) {
        if (inQueue) {
            enqueue(episodeId)
            return
        }
        // 外しても連番は残す（連番が単調に増え続けるように）。
        // 入れ直したときは新しい連番が割り当てられ、末尾に来る。
        writableDatabase.update(
            "episodes",
            ContentValues().apply { put("in_queue", 0) },
            "id = ?", arrayOf(episodeId)
        )
    }

    /** ダウンロード済みかどうかと、ファイルの大きさを保存する。 */
    fun setDownloaded(episodeId: String, downloaded: Boolean, sizeBytes: Long = 0L) {
        writableDatabase.update(
            "episodes",
            ContentValues().apply {
                put("downloaded", if (downloaded) 1 else 0)
                put("download_size", if (downloaded) sizeBytes else 0L)
            },
            "id = ?", arrayOf(episodeId)
        )
    }

    /**
     * 複数のエピソードのダウンロード済みフラグと容量をまとめて消す
     * （起動時の食い違い直しなど。1回の取引で行う）。
     */
    fun clearDownloaded(episodeIds: Collection<String>) {
        if (episodeIds.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val values = ContentValues().apply {
                put("downloaded", 0)
                put("download_size", 0L)
            }
            episodeIds.forEach { episodeId ->
                db.update("episodes", values, "id = ?", arrayOf(episodeId))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * 複数のエピソードをダウンロード済みにして容量を記録する
     * （起動時の食い違い直し用。1回の取引で行う）。
     */
    fun markDownloaded(sizesByEpisodeId: Map<String, Long>) {
        if (sizesByEpisodeId.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            sizesByEpisodeId.forEach { (episodeId, sizeBytes) ->
                db.update(
                    "episodes",
                    ContentValues().apply {
                        put("downloaded", 1)
                        put("download_size", sizeBytes)
                    },
                    "id = ?", arrayOf(episodeId)
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * ダウンロード済みの件数と合計容量（購読中番組の分）。
     * ホームの「ダウンロード」絞り込みで、タイトルとカード一覧の間に表示する。
     */
    fun loadDownloadedSummary(): Pair<Int, Long> =
        readableDatabase.rawQuery(
            """
            SELECT COUNT(*), COALESCE(SUM(e.download_size), 0)
            FROM episodes e
            JOIN shows s ON s.id = e.show_id
            WHERE s.subscribed = 1 AND s.archived = 0 AND e.downloaded = 1
            """.trimIndent(),
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) to cursor.getLong(1)
            else 0 to 0L
        }

    /**
     * 全エピソードの状態（id → ダウンロード済みかどうかと再生済みかどうか）。
     * 起動時に実ファイルと比べて食い違いを直すために使う。
     */
    fun loadEpisodeDownloadStates(): Map<String, Pair<Boolean, Boolean>> {
        val states = mutableMapOf<String, Pair<Boolean, Boolean>>()
        readableDatabase.query(
            "episodes", arrayOf("id", "downloaded", "play_state", "favorite"),
            null, null, null, null, null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                // お気に入りは再生済みでもファイルを消さないため、
                // 食い違い直しでは再生済みとして扱わない
                states[cursor.getString(0)] =
                    (cursor.getInt(1) != 0) to
                        (cursor.getString(2) == PlayState.PLAYED.name &&
                            cursor.getInt(3) == 0)
            }
        }
        return states
    }

    /**
     * キューに入れる。再生済みだったものは未再生（位置0）に戻して待ちに入れる。
     * 途中だったものの位置はそのまま保持する。
     * 入れた順の連番は、新しく入る場合だけ末尾の値を割り当てる
     * （既に入っている場合は順序を変えない）。
     */
    fun enqueue(episodeId: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val alreadyIn = db.query(
                "episodes", arrayOf("in_queue"), "id = ?",
                arrayOf(episodeId), null, null, null
            ).use { cursor ->
                cursor.moveToFirst() && cursor.getInt(0) != 0
            }
            if (alreadyIn) {
                db.execSQL(
                    """
                    UPDATE episodes
                    SET position_sec = CASE WHEN play_state = 'PLAYED'
                                            THEN 0 ELSE position_sec END,
                        play_state = CASE WHEN play_state = 'PLAYED'
                                          THEN 'UNPLAYED' ELSE play_state END
                    WHERE id = ?
                    """.trimIndent(),
                    arrayOf(episodeId)
                )
            } else {
                val seq = nextQueueSeq(db)
                db.execSQL(
                    """
                    UPDATE episodes
                    SET in_queue = 1,
                        queue_seq = ?,
                        position_sec = CASE WHEN play_state = 'PLAYED'
                                            THEN 0 ELSE position_sec END,
                        play_state = CASE WHEN play_state = 'PLAYED'
                                          THEN 'UNPLAYED' ELSE play_state END
                    WHERE id = ?
                    """.trimIndent(),
                    arrayOf(seq, episodeId)
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** 未再生に戻す（位置を消す）。キューへの出し入れは変えない。 */
    fun markUnplayed(episodeId: String) {
        val values = ContentValues().apply {
            put("position_sec", 0)
            put("play_state", PlayState.UNPLAYED.name)
            put("is_new", 0)
        }
        writableDatabase.update("episodes", values, "id = ?", arrayOf(episodeId))
    }

    /** 新着でなくする（再生を始めたときなど）。 */
    fun clearNew(episodeId: String) {
        writableDatabase.update(
            "episodes",
            ContentValues().apply { put("is_new", 0) },
            "id = ?", arrayOf(episodeId)
        )
    }
}
