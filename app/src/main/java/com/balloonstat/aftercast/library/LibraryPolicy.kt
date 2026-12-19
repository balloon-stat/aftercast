package com.balloonstat.aftercast.library

import com.balloonstat.aftercast.model.LibraryFile

/**
 * ライブラリ（端末内のMP3・m4a）の判定（Androidに依存しない純粋なロジック）。
 * 対象ファイルの判定、ファイル名の自然順、ループの次、
 * ポッドキャストの待ちとライブラリのどちらを次に再生するかを決める。
 */

/** ライブラリで再生するファイルかどうか（MP3とm4a。大文字小文字は問わない）。 */
fun isSupportedLibraryFile(name: String): Boolean {
    val lower = name.lowercase()
    return lower.endsWith(".mp3") || lower.endsWith(".m4a")
}

/**
 * ファイル名の自然順の比較。数字の並びは数値として比べる
 * （例：「2.mp3」は「10.mp3」より前）。
 * 大文字小文字は区別せず、数字の桁数が違うだけの同値（01と1）は
 * 最後に通常の文字列比較で順序を決める。
 */
fun compareLibraryFileNames(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]
        val cb = b[j]
        if (ca.isDigit() && cb.isDigit()) {
            var endA = i
            while (endA < a.length && a[endA].isDigit()) endA++
            var endB = j
            while (endB < b.length && b[endB].isDigit()) endB++
            val numA = a.substring(i, endA).trimStart('0')
            val numB = b.substring(j, endB).trimStart('0')
            // 先行ゼロを除いた桁数が多いほうが大きい数
            if (numA.length != numB.length) return numA.length - numB.length
            val byNumber = numA.compareTo(numB)
            if (byNumber != 0) return byNumber
            i = endA
            j = endB
        } else {
            val byChar = ca.lowercaseChar().compareTo(cb.lowercaseChar())
            if (byChar != 0) return byChar
            i++
            j++
        }
    }
    val remaining = (a.length - i) - (b.length - j)
    if (remaining != 0) return remaining
    return a.compareTo(b)
}

/** ファイル名の自然順に並べ替える（同じ名前ならURI順で安定させる）。 */
fun sortedLibraryFiles(files: List<LibraryFile>): List<LibraryFile> =
    files.sortedWith { x, y ->
        val byName = compareLibraryFileNames(x.name, y.name)
        if (byName != 0) byName else x.uri.compareTo(y.uri)
    }

/** 一覧の中で現在のファイルの位置（無ければ -1）。 */
fun libraryIndexOf(files: List<LibraryFile>, currentUri: String?): Int =
    if (currentUri == null) -1 else files.indexOfFirst { it.uri == currentUri }

/**
 * 現在のファイルの次に再生するファイル（最後まで終わったら最初に戻る）。
 * 現在のファイルが一覧に無い場合（消えた等）は最初から。
 * 一覧が空なら null。
 */
fun nextLibraryFile(files: List<LibraryFile>, currentUri: String?): LibraryFile? {
    if (files.isEmpty()) return null
    val index = libraryIndexOf(files, currentUri)
    if (index < 0) return files.first()
    return files[(index + 1) % files.size]
}

/** 次に再生するものの種類。 */
enum class NextPlayback {
    /** 待ちの先頭のエピソード。 */
    EPISODE,

    /** ライブラリのファイル（現在のファイルの最初から、または次のファイル）。 */
    LIBRARY,

    /** 再生するものが無いので止まる。 */
    STOP,
}

/**
 * エピソードが終わった（または再生済みにした）あとに再生するもの。
 * 待ちがあればその先頭、無ければライブラリの現在のファイルを最初から。
 */
fun nextAfterEpisode(waitingCount: Int, libraryFileCount: Int): NextPlayback = when {
    waitingCount > 0 -> NextPlayback.EPISODE
    libraryFileCount > 0 -> NextPlayback.LIBRARY
    else -> NextPlayback.STOP
}

/**
 * ライブラリのファイルが終わったあとに再生するもの。
 * 再生中に新着が来ていても今のファイルは最後まで再生し、
 * 終わってから待ちの先頭へ進む。待ちが無ければ次のファイルへ（ループ）。
 */
fun nextAfterLibraryFile(waitingCount: Int, libraryFileCount: Int): NextPlayback = when {
    waitingCount > 0 -> NextPlayback.EPISODE
    libraryFileCount > 0 -> NextPlayback.LIBRARY
    else -> NextPlayback.STOP
}

/**
 * 一時停止中のライブラリを再開するときに再生するもの。
 * 一時停止中に新着が来ていた場合（yieldToQueue）は待ちの先頭を先に再生し、
 * 終わったらライブラリの現在のファイルを最初から再生する
 * （nextAfterEpisode がライブラリを選ぶ）。
 * 手動でライブラリを選んで一時停止していただけの場合は、そのまま再開する。
 */
fun nextOnLibraryResume(yieldToQueue: Boolean, waitingCount: Int): NextPlayback =
    if (yieldToQueue && waitingCount > 0) NextPlayback.EPISODE else NextPlayback.LIBRARY
