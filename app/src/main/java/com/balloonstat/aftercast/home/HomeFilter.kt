package com.balloonstat.aftercast.home

import com.balloonstat.aftercast.model.Episode
import com.balloonstat.aftercast.model.PlayState
import com.balloonstat.aftercast.model.Priority
import com.balloonstat.aftercast.model.Show

/**
 * ホームの絞り込み（Androidに依存しない純粋なロジック）。
 * ホームのタイトルをタップして開くメニューで
 * 「ホーム（全件）／新着／キュー／ダウンロード／お気に入り」から1つ選ぶ。
 * 絞り込み中はホームのタイトル自体がその名前（title）に変わり、
 * タイトルの左の戻るボタンでも解除できる。
 * 表示上限30件は絞り込んだ結果に対して効く
 * （実際の取得は data/Database.kt のSQLで、ここの判定・並びと一致させる）。
 */
enum class HomeFilter(val title: String) {
    /**
     * 新着：フィード更新で新しく見つかって、まだ既読になっていないもの。
     * 再生を始める、「再生済みにする」、キューから外す、「すべて既読にする」
     * のいずれかで既読になり、新着でなくなる。見た目の印は付けない。
     */
    NEW_EPISODES("新着"),

    /** キューに入っているものだけを、キューの順番で表示する。 */
    QUEUED("キュー"),

    /** ダウンロード済みフラグのものだけを表示する。 */
    DOWNLOADED("ダウンロード"),

    /** お気に入りのものだけを表示する。 */
    FAVORITES("お気に入り"),
}

/** エピソードが絞り込みに当てはまるか。 */
fun HomeFilter.matches(episode: Episode): Boolean = when (this) {
    HomeFilter.NEW_EPISODES -> episode.isNew
    HomeFilter.DOWNLOADED -> episode.downloaded
    HomeFilter.QUEUED -> episode.inQueue
    HomeFilter.FAVORITES -> episode.favorite
}

/**
 * ホームに表示するか（絞り込みと「再生済みを除く」の両方）。
 * 「再生済みを除く」は絞り込みとは別のオン／オフで、オンのときは
 * 再生済みエピソードを表示しない。キュー（再生済みは入らない）・
 * ダウンロード（再生済みはファイル削除済み）では結果は変わらず、
 * 実質効くのは通常表示（全件）のときだけ。新着は再生済みでも
 * 残っている場合があり得るため、その分は除かれる。
 * 実際の取得は data/Database.kt のSQLで、ここの判定と一致させる。
 */
fun homeEpisodeVisible(
    episode: Episode,
    filter: HomeFilter?,
    excludePlayed: Boolean
): Boolean {
    if (excludePlayed && episode.playState == PlayState.PLAYED) return false
    return filter?.matches(episode) ?: true
}

/**
 * 絞り込み表示の並び。
 * 「キュー」だけキューの順番（番組の優先順位の高い順、同じ中では
 * キューに入れた順）で、他は新しい順。
 */
fun HomeFilter.sorted(episodes: List<Episode>, shows: List<Show>): List<Episode> =
    if (this == HomeFilter.QUEUED) {
        val priorityByShowId = shows.associate { it.id to it.priority }
        episodes.sortedWith(
            compareBy<Episode> {
                (priorityByShowId[it.showId] ?: Priority.NORMAL).ordinal
            }.thenBy { it.queueSeq }.thenBy { it.id }
        )
    } else {
        episodes.sortedWith(
            compareByDescending<Episode> { it.publishedAt }.thenBy { it.id }
        )
    }

/**
 * 保存済みの絞り込み状態を読み戻す。
 * 旧「再生済みを除く」（EXCLUDE_PLAYED）は「新着」として引き継ぐ。
 */
fun homeFilterFromSaved(saved: String?): HomeFilter? = when (saved) {
    null -> null
    "EXCLUDE_PLAYED" -> HomeFilter.NEW_EPISODES
    else -> runCatching { HomeFilter.valueOf(saved) }.getOrNull()
}
