package com.balloonstat.aftercast.ui

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.balloonstat.aftercast.R
import com.balloonstat.aftercast.download.DownloadState
import com.balloonstat.aftercast.download.formatBytes
import com.balloonstat.aftercast.model.Episode
import com.balloonstat.aftercast.model.PlayState

/**
 * 進み具合だけを差し替える対象の目印（ボタンの tag に付ける）。
 * パーセントが変わるたびに画面全体を作り直すと、一覧の行数分の
 * ビュー生成や文字の配置計算がUIスレッドで繰り返されてしまうため、
 * 進み具合の通知ではこの目印の付いたラベルだけを更新する。
 * 開始・待ち・中止・完了・失敗のような状態の変化では、
 * 従来どおり画面全体を更新する（回数が少ないため）。
 */
class DownloadProgressTarget(
    val episodeId: String,
    val labelView: TextView,
)

/**
 * 表示中の画面の中から、そのエピソードのダウンロード進み具合ラベルを探して
 * パーセントだけを差し替える（ホームのカード、番組詳細の行、
 * エピソード詳細モーダルが対象）。
 * 対象が表示されていなければ何もしない。
 */
fun updateDownloadProgressViews(root: View, episodeId: String, percent: Int) {
    val target = root.tag as? DownloadProgressTarget
    if (target != null && target.episodeId == episodeId) {
        val label = if (percent >= 0) "$percent%" else "…"
        if (target.labelView.text.toString() != label) {
            target.labelView.text = label
        }
        root.contentDescription = if (percent >= 0) {
            "ダウンロード中 $percent%（押すと中止）"
        } else {
            "ダウンロード中（押すと中止）"
        }
    }
    if (root is ViewGroup) {
        for (i in 0 until root.childCount) {
            updateDownloadProgressViews(root.getChildAt(i), episodeId, percent)
        }
    }
}

/**
 * エピソードのダウンロードボタン（ホームのカード、番組詳細の行、
 * エピソード詳細モーダルで共通。52dpのタップ範囲）。
 *
 * - 未ダウンロード：ダウンロードアイコン。押すとダウンロードを始める
 * - ダウンロード待ち：「待機」の文字。押すと中止する。
 *   自動ダウンロードでWi-Fi接続を待っている場合は「Wi-Fi待ち」と出す
 * - ダウンロード中：アイコンとパーセント。押すと中止する
 *   （全体の大きさが分からないときは「…」）
 * - ダウンロード済み：チェックのアイコン。押すと削除の確認を出す
 * - 再生済みで未ダウンロード：無効表示（押せない）。
 *   ダウンロードしたい場合は先に未再生に戻す
 *   （再生済みになると自動削除されるため、始めても完了時に消えてしまう）
 */
fun downloadButton(
    context: Context,
    palette: Palette,
    controller: Controller,
    episode: Episode,
    leftMarginDp: Int = 0,
): View {
    val state = controller.state
    val downloadState = state.downloadState(episode)
    val percent = state.downloader.progressOf(episode.id)?.percent ?: -1
    val waitingForWifi = state.downloader.isWaitingForWifi(episode.id)
    val disabled = isDownloadDisabled(episode, downloadState)

    val size = palette.dp(context, 52)
    val frame = FrameLayout(context).apply {
        layoutParams = LinearLayout.LayoutParams(size, size).apply {
            leftMargin = palette.dp(context, leftMarginDp)
        }
        isClickable = !disabled
        isFocusable = !disabled
        isEnabled = !disabled
        alpha = if (disabled) 0.55f else 1f
        contentDescription = if (disabled) {
            "再生済みのためダウンロードできません"
        } else {
            when (downloadState) {
                DownloadState.NONE -> "ダウンロード"
                DownloadState.QUEUED ->
                    if (waitingForWifi) {
                        "自動ダウンロードのWi-Fi接続待ち（押すと中止）"
                    } else {
                        "ダウンロード待ち（押すと中止）"
                    }
                DownloadState.DOWNLOADING ->
                    if (percent >= 0) "ダウンロード中 $percent%（押すと中止）"
                    else "ダウンロード中（押すと中止）"
                DownloadState.DOWNLOADED -> "ダウンロード済み（押すと削除）"
            }
        }
        if (!disabled) {
            setOnClickListener {
                handleDownloadClick(context, controller, episode)
            }
        }
    }

    val downloading = downloadState == DownloadState.DOWNLOADING ||
        downloadState == DownloadState.QUEUED
    val icon = ImageView(context).apply {
        setImageResource(
            if (downloadState == DownloadState.DOWNLOADED) {
                R.drawable.ic_check_circle
            } else {
                R.drawable.ic_download
            }
        )
        imageTintList = ColorStateList.valueOf(
            when {
                disabled -> palette.faint
                downloadState == DownloadState.NONE -> palette.muted
                else -> palette.blue
            }
        )
    }
    val iconSize = palette.dp(context, 28)
    if (downloading) {
        // アイコンを少し上に寄せ、下にパーセント（または「待機」）を出す
        frame.addView(
            icon,
            FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER_HORIZONTAL)
                .apply { topMargin = palette.dp(context, 4) }
        )
        val label = when {
            downloadState == DownloadState.QUEUED && waitingForWifi -> "Wi-Fi待ち"
            downloadState == DownloadState.QUEUED -> "待機"
            percent >= 0 -> "$percent%"
            else -> "…"
        }
        val labelView = textView(
            context, palette, label,
            if (waitingForWifi) 9f else 11f, palette.blue, medium = true
        )
            .apply { gravity = Gravity.CENTER }
        frame.addView(
            labelView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply { bottomMargin = palette.dp(context, 2) }
        )
        // 進み具合の通知で、このラベルだけを差し替えられるようにする
        frame.tag = DownloadProgressTarget(episode.id, labelView)
    } else {
        frame.addView(icon, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
    }
    return frame
}

/**
 * 再生済みで未ダウンロードのときはダウンロードを始められない。
 * ダウンロード中・待ち・済みのものは、中止や削除ができるよう無効にしない
 * （再生済みになる前に始めたものは、再生済み化の処理で中止・削除される）。
 */
fun isDownloadDisabled(episode: Episode, downloadState: DownloadState): Boolean =
    episode.playState == PlayState.PLAYED && downloadState == DownloadState.NONE

/**
 * ダウンロードボタンを押したときの動き。
 * 未ダウンロードなら始め、ダウンロード中・待ちなら中止し、
 * ダウンロード済みなら削除の確認を出す。
 */
fun handleDownloadClick(
    context: Context,
    controller: Controller,
    episode: Episode,
) {
    val state = controller.state
    if (isDownloadDisabled(episode, state.downloadState(episode))) return
    when (state.downloadState(episode)) {
        DownloadState.NONE -> {
            state.startDownload(episode)
            controller.refresh()
        }
        DownloadState.QUEUED, DownloadState.DOWNLOADING -> {
            state.cancelDownload(episode)
            controller.refresh()
        }
        DownloadState.DOWNLOADED -> confirmDeleteDownload(context, controller, episode)
    }
}

/**
 * ダウンロード済みファイルの削除確認
 * （ダウンロード済みアイコンと、カードのメニューの「ダウンロードを削除」で共通）。
 * 削除すると未ダウンロードに戻り、合計容量の表示にも反映される。
 */
fun confirmDeleteDownload(
    context: Context,
    controller: Controller,
    episode: Episode,
) {
    val state = controller.state
    val size = episode.downloadSize
    val sizeText = if (size > 0) "（${formatBytes(size)}）" else ""
    AlertDialog.Builder(context)
        .setTitle("ダウンロードを削除しますか")
        .setMessage(
            "「${episode.title}」のダウンロード済みファイル$sizeText" +
                "を削除します。聞くときは通信で再生します。"
        )
        .setPositiveButton("削除する") { _, _ ->
            state.deleteDownload(episode)
            controller.refresh()
        }
        .setNegativeButton("キャンセル", null)
        .show()
}
