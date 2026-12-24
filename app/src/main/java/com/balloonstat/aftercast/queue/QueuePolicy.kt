package com.balloonstat.aftercast.queue

import com.balloonstat.aftercast.model.Episode
import com.balloonstat.aftercast.model.PlayState
import com.balloonstat.aftercast.model.Priority
import com.balloonstat.aftercast.model.Show

/**
 * 優先度つきキューの判定（Androidに依存しない純粋なロジック）。
 * 待ちの順序、フィード保存時に新規エピソードをどう扱うか、
 * 再生してもキューに入れない仕様での停止位置・状態の扱いを決める。
 */

/** 待ち一覧の1件（エピソードと、その番組）。 */
data class QueueItem(
    val episode: Episode,
    val show: Show,
)

/**
 * 待ちの順序に並べる。
 * 対象は購読中番組の、キューに入っていて再生済みでないエピソード。
 * 優先順位の高い順（最優先→通常→低め）、同じ優先順位の中では
 * キューに入れた順（queueSeq昇順）。公開日時は順序に使わない。
 * ライブラリのファイルは一番下で、待ちが無くなったときに再生する
 * （その判定は library/LibraryPolicy.kt）。
 */
fun waitingQueue(episodes: List<Episode>, shows: List<Show>): List<QueueItem> {
    val showsById = shows.associateBy { it.id }
    return episodes
        .mapNotNull { episode ->
            val show = showsById[episode.showId] ?: return@mapNotNull null
            if (!show.subscribed) return@mapNotNull null
            if (!episode.inQueue) return@mapNotNull null
            if (episode.playState == PlayState.PLAYED) return@mapNotNull null
            QueueItem(episode, show)
        }
        .sortedWith(
            compareBy<QueueItem> { it.show.priority.ordinal }
                .thenBy { it.episode.queueSeq }
                .thenBy { it.episode.id }
        )
}

/**
 * Bluetooth接続での自動再生で、再開しようとしているエピソードではなく
 * キューの先頭を先に再生するかどうか。
 *
 * 比べるのは番組の優先順位だけ（最優先→通常→低めの順に高い）。
 * キューの中にある他のすべてのエピソード（自分自身を除く）の中に、
 * 現在のエピソードの番組より優先順位の高いものがあれば譲る。
 * キューに入れた順は比べないため、同じ優先順位のものが前にあっても譲らない。
 * 譲る場合に再生するのはキューの先頭で、優先順位の高いものが
 * 先頭に来る並び（waitingQueue）になっている。
 */
fun shouldYieldToQueueHeadOnBluetoothAutoPlay(
    currentEpisodeId: String,
    currentPriority: Priority,
    queue: List<QueueItem>,
): Boolean = queue.any { item ->
    item.episode.id != currentEpisodeId &&
        item.show.priority.ordinal < currentPriority.ordinal
}

/** フィードを保存する場面の区別（新規エピソードの扱いが変わる）。 */
enum class FeedSaveMode {
    /** 初めて購読する（番組の記録がまだ無い）。待ちには入れない。 */
    FIRST_SUBSCRIBE,

    /** 購読を解除していた番組を再購読する。既存エピソードの状態は変えない。 */
    RESUBSCRIBE,

    /** 購読中の番組のフィード更新。新しく見つかったエピソードは新着として待ちに入れる。 */
    REFRESH_SUBSCRIBED,

    /** 購読していない番組のフィード更新。新規エピソードは待ちに入れない。 */
    REFRESH_UNSUBSCRIBED,
}

/**
 * 保存の場面を判定する。
 * @param existingSubscribed 既存の購読状態。番組の記録が無ければ null。
 * @param subscribe 今回の保存で購読するかどうか。
 */
fun feedSaveMode(existingSubscribed: Boolean?, subscribe: Boolean): FeedSaveMode = when {
    existingSubscribed == null && subscribe -> FeedSaveMode.FIRST_SUBSCRIBE
    existingSubscribed == null -> FeedSaveMode.REFRESH_UNSUBSCRIBED
    subscribe && !existingSubscribed -> FeedSaveMode.RESUBSCRIBE
    existingSubscribed -> FeedSaveMode.REFRESH_SUBSCRIBED
    else -> FeedSaveMode.REFRESH_UNSUBSCRIBED
}

/** 新規エピソードの初期状態（キューに入れるか、新着にするか）。 */
data class NewEpisodeState(
    val inQueue: Boolean,
    val isNew: Boolean,
)

/**
 * フィード保存で新しく見つかったエピソードの初期状態。
 * - 初回購読：待ちに入れない（新着にもしない）。
 * - 再購読：既存状態を変えない方針のため、新規分も待ちに入れない
 *   （解除中に増えた分を勝手に待ちへ入れない）。
 * - 購読中の更新：新着として自動で待ちに入れる。
 * - 未購読の更新：待ちに入れない。
 */
fun newEpisodeState(mode: FeedSaveMode): NewEpisodeState = when (mode) {
    FeedSaveMode.REFRESH_SUBSCRIBED ->
        NewEpisodeState(inQueue = true, isNew = true)
    FeedSaveMode.FIRST_SUBSCRIBE,
    FeedSaveMode.RESUBSCRIBE,
    FeedSaveMode.REFRESH_UNSUBSCRIBED ->
        NewEpisodeState(inQueue = false, isNew = false)
}

/**
 * 再生を始める前の状態として覚えておく値。
 * 途中だったもの（キュー入りで位置を保持しているもの）は、
 * 離れるときにキュー入りかどうかで位置保持が決まるため、
 * ここでは未再生として扱う（再生済みだけを区別する）。
 */
fun prePlayStateOf(state: PlayState): PlayState =
    if (state == PlayState.PLAYED) PlayState.PLAYED else PlayState.UNPLAYED

/** 現在のエピソードから別のものへ移るときの扱い。 */
enum class LeaveAction {
    /** キューに入っている：停止位置を保持して待機に戻る。 */
    KEEP_POSITION,

    /** キューに入っていない：位置を忘れて未再生に戻る。 */
    REVERT_TO_UNPLAYED,

    /** キューに入っていない再生済みの再再生：位置を忘れて再生済みに戻る。 */
    REVERT_TO_PLAYED,
}

/**
 * 現在のエピソードから離れるときの判定。
 * 停止位置は再生待機中（キューに入っている間）だけ保持し、
 * キューに入っていないものは再生前の状態に戻す。
 */
fun leaveAction(inQueue: Boolean, prePlayState: PlayState): LeaveAction = when {
    inQueue -> LeaveAction.KEEP_POSITION
    prePlayState == PlayState.PLAYED -> LeaveAction.REVERT_TO_PLAYED
    else -> LeaveAction.REVERT_TO_UNPLAYED
}

/** 現在のエピソードの再生位置を保存するときの扱い。 */
enum class SaveAction {
    /** 保存しない。 */
    NONE,

    /** 位置を保存する。 */
    SAVE_POSITION,

    /** 最後まで聞いたものとして再生済みにする。 */
    MARK_PLAYED,
}

/**
 * 現在のエピソードの再生位置保存の判定。
 * キューに入っていなくても、現在のエピソードである間は保存する
 * （再起動後の再開のため）。ただし、別のものへ移った後（ライブラリ再生中など）は
 * 保存し直さない。再生中にキューから外して位置を忘れることにした場合も
 * 位置は保存しないが、最後まで聞いたら再生済みにはする。
 */
fun saveAction(
    sourceIsEpisode: Boolean,
    isSessionEpisode: Boolean,
    positionForgotten: Boolean,
    nearEnd: Boolean,
): SaveAction = when {
    !sourceIsEpisode || !isSessionEpisode -> SaveAction.NONE
    nearEnd -> SaveAction.MARK_PLAYED
    positionForgotten -> SaveAction.NONE
    else -> SaveAction.SAVE_POSITION
}

/** 保存する位置に対応する再生状態（位置0は未再生、それ以外は途中）。 */
fun playStateForPosition(positionSec: Int): PlayState =
    if (positionSec > 0) PlayState.IN_PROGRESS else PlayState.UNPLAYED
