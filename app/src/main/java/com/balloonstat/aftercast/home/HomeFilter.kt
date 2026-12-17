package com.balloonstat.aftercast.home

import com.balloonstat.aftercast.model.Episode
import com.balloonstat.aftercast.model.PlayState
import com.balloonstat.aftercast.model.Priority
import com.balloonstat.aftercast.model.Show

/**
 * ホームの絞り込み（Androidに依存しない純粋なロジック）。
 * ホーム右上のメニューでオン／オフを切り替え、どれか1つだけオンにできる。
 * オンにしている項目をもう一度選ぶと解除して全件表示に戻る。
 * 絞り込み中はホームのタイトル自体がその名前（title）に変わり、
 * タイトルの左の戻るボタンで解除できる。
 * 表示上限50件は絞り込んだ結果に対して効く
 * （実際の取得は data/Database.kt のSQLで、ここの判定・並びと一致させる）。
 */
enum class HomeFilter(val menuLabel: String, val title: String) {
    /** 新着：再生済みでも再生途中でもないエピソード（未再生のみ）。 */
    NEW_EPISODES("新着を表示", "新着"),

    /** ダウンロード済みフラグのものだけを表示する。 */
    DOWNLOADED("ダウンロード済み", "ダウンロード"),

    /** キューに入っているものだけを、キューの順番で表示する。 */
    QUEUED("キューに追加済み", "キュー"),
}

/** エピソードが絞り込みに当てはまるか。 */
fun HomeFilter.matches(episode: Episode): Boolean = when (this) {
    HomeFilter.NEW_EPISODES -> episode.playState == PlayState.UNPLAYED
    HomeFilter.DOWNLOADED -> episode.downloaded
    HomeFilter.QUEUED -> episode.inQueue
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
 * メニューで絞り込み項目を選んだときの次の状態。
 * 別の項目を選ぶとそちらだけがオンになり（他は外れる）、
 * オンにしている項目をもう一度選ぶと解除（null）になる。
 */
fun toggledHomeFilter(current: HomeFilter?, selected: HomeFilter): HomeFilter? =
    if (current == selected) null else selected

/**
 * 保存済みの絞り込み状態を読み戻す。
 * 旧「再生済みを除く」（EXCLUDE_PLAYED）は「新着」として引き継ぐ。
 */
fun homeFilterFromSaved(saved: String?): HomeFilter? = when (saved) {
    null -> null
    "EXCLUDE_PLAYED" -> HomeFilter.NEW_EPISODES
    else -> runCatching { HomeFilter.valueOf(saved) }.getOrNull()
}
