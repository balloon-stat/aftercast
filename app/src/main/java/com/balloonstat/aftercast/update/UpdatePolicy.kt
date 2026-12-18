package com.balloonstat.aftercast.update

/**
 * アプリの更新に関する判定（Android非依存の純粋ロジック）。
 * ダウンロードフォルダの aftercast.apk を更新に使えるかどうかと、
 * 更新後にAPKを削除すべきかどうかをここに分離する。
 */

/** 更新用APKの固定ファイル名（配布名もこれに揃える）。 */
const val UPDATE_APK_NAME = "aftercast.apk"

/** 更新用APKの確認結果。 */
enum class UpdateDecision {
    /** 新しい版で、パッケージ名と署名も一致する。確認を出して更新できる。 */
    READY,

    /** パッケージ名が aftercast ではない。 */
    WRONG_PACKAGE,

    /** 署名が現在のアプリと一致しない（上書きインストールできない）。 */
    SIGNATURE_MISMATCH,

    /** 現在と同じ版。 */
    SAME_VERSION,

    /** 現在より古い版。 */
    OLDER_VERSION,
}

/**
 * 更新用APKを使えるかどうかを決める。
 * パッケージ名、署名、版の順に確認する。
 */
fun decideUpdate(
    currentPackageName: String,
    currentVersionCode: Long,
    apkPackageName: String?,
    apkVersionCode: Long,
    signatureMatches: Boolean,
): UpdateDecision = when {
    apkPackageName != currentPackageName -> UpdateDecision.WRONG_PACKAGE
    !signatureMatches -> UpdateDecision.SIGNATURE_MISMATCH
    apkVersionCode == currentVersionCode -> UpdateDecision.SAME_VERSION
    apkVersionCode < currentVersionCode -> UpdateDecision.OLDER_VERSION
    else -> UpdateDecision.READY
}

/**
 * 更新後にダウンロードフォルダのAPKを削除すべきかどうか。
 *
 * インストール画面を開くときに、更新前の版（pendingFromVersionCode）と
 * 更新先の版（pendingToVersionCode）を記録しておく。次回起動時に
 * 現在の版が更新先以上になっていれば更新が終わったとみなして削除する。
 * 現在の版が更新前のままなら、インストールをキャンセルしたか
 * まだ終わっていないので、ファイルは残して次にまた試せるようにする。
 * 記録が無い（0以下）場合は削除しない。
 */
fun shouldDeleteUpdateApk(
    pendingFromVersionCode: Long,
    pendingToVersionCode: Long,
    currentVersionCode: Long,
): Boolean {
    if (pendingFromVersionCode <= 0L || pendingToVersionCode <= pendingFromVersionCode) {
        return false
    }
    return currentVersionCode > pendingFromVersionCode &&
        currentVersionCode >= pendingToVersionCode
}
