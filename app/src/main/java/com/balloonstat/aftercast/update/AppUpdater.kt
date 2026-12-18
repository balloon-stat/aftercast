package com.balloonstat.aftercast.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * ダウンロードフォルダの aftercast.apk からアプリを更新する処理。
 *
 * 全ファイルアクセス（MANAGE_EXTERNAL_STORAGE）の許可をもらって、
 * ダウンロードフォルダの固定名 aftercast.apk を直接確認する
 * （2026-12-18変更。以前はファイル自体を選んでもらい許可を保持する形
 * だったが、更新後にAPKを削除して次回ダウンロードすると別ファイルに
 * なり許可が効かず、毎回選び直しになっていた）。
 * 許可が無い場合の案内は画面側（MainActivity）が行う。
 *
 * APKの読み取り・確認・削除は専用スレッドで行い、UIスレッドを占有しない。
 * ポーリングはしない。
 */
class AppUpdater(context: Context) {

    private val appContext: Context = context.applicationContext
    private val prefs = appContext.getSharedPreferences("aftercast", Context.MODE_PRIVATE)
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    /** 現在のアプリの版。 */
    data class CurrentVersion(val versionCode: Long, val versionName: String)

    /** 更新用APKの確認結果（画面側の表示に使う）。 */
    sealed class Inspection {
        /** ダウンロードフォルダにファイルが無い、または開けない。 */
        object FileUnavailable : Inspection()

        /** APKとして読み取れなかった。 */
        object Unreadable : Inspection()

        /** 読み取れた。使えるかどうかは decision で決まる。 */
        data class Checked(
            val decision: UpdateDecision,
            val current: CurrentVersion,
            val apkVersionCode: Long,
            val apkVersionName: String,
        ) : Inspection()
    }

    fun currentVersion(): CurrentVersion {
        val info = packageInfo(appContext.packageName)
        return CurrentVersion(
            versionCode = versionCodeOf(info),
            versionName = info.versionName ?: "",
        )
    }

    /**
     * 全ファイルアクセスが許可されているか。
     * 全ファイルアクセスの概念が無いAndroid 10以下では、直接読めるか
     * 試す形にするため true を返す（読めなければ FileUnavailable になる）。
     */
    fun hasAllFilesAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }

    /** ダウンロードフォルダの更新用APK。 */
    private fun updateApkFile(): File {
        @Suppress("DEPRECATION")
        val downloads = Environment.getExternalStoragePublicDirectory(
            Environment.DIRECTORY_DOWNLOADS
        )
        return File(downloads, UPDATE_APK_NAME)
    }

    /**
     * ダウンロードフォルダの aftercast.apk を別スレッドで確認し、
     * 結果をメインスレッドで返す。
     * ファイルはキャッシュへ写してから中身を読む（パッケージ情報の取得に
     * ファイルの場所が必要なため。インストールもこの写しから行う）。
     */
    fun inspect(onResult: (Inspection) -> Unit) {
        executor.execute {
            val result = inspectBlocking()
            mainHandler.post { onResult(result) }
        }
    }

    private fun inspectBlocking(): Inspection {
        val apkFile = updateApkFile()
        if (!apkFile.isFile) return Inspection.FileUnavailable
        val cacheFile = updateCacheFile()
        val copied = try {
            cacheFile.parentFile?.mkdirs()
            apkFile.inputStream().use { stream ->
                cacheFile.outputStream().use { output -> stream.copyTo(output) }
            }
            cacheFile.length() > 0L
        } catch (e: Exception) {
            // 許可が無い、読み取りに失敗した等
            false
        }
        if (!copied) return Inspection.Unreadable

        val archive = archiveInfo(cacheFile) ?: return Inspection.Unreadable
        val current = currentVersion()
        val apkVersionCode = versionCodeOf(archive)
        val decision = decideUpdate(
            currentPackageName = appContext.packageName,
            currentVersionCode = current.versionCode,
            apkPackageName = archive.packageName,
            apkVersionCode = apkVersionCode,
            signatureMatches = signaturesMatch(archive),
        )
        return Inspection.Checked(
            decision = decision,
            current = current,
            apkVersionCode = apkVersionCode,
            apkVersionName = archive.versionName ?: "",
        )
    }

    /** インストール画面を開くためのインテント（キャッシュの写しを渡す）。 */
    fun installIntent(): Intent {
        val uri = Uri.Builder()
            .scheme("content")
            .authority(UpdateFileProvider.AUTHORITY)
            .appendPath(UPDATE_APK_NAME)
            .build()
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = android.content.ClipData.newRawUri(UPDATE_APK_NAME, uri)
        }
    }

    /** このアプリからのインストールが許可されているか。 */
    fun canInstall(): Boolean =
        appContext.packageManager.canRequestPackageInstalls()

    /**
     * インストール画面を開く前に、更新前の版と更新先の版を記録する。
     * 更新後の最初の起動時に、この記録と現在の版を比べてAPKを削除する。
     */
    fun recordPendingUpdate(fromVersionCode: Long, toVersionCode: Long) {
        prefs.edit()
            .putLong(KEY_PENDING_FROM_VERSION, fromVersionCode)
            .putLong(KEY_PENDING_TO_VERSION, toVersionCode)
            .apply()
    }

    /**
     * 更新が終わっていれば、ダウンロードフォルダの aftercast.apk を削除する。
     * 起動時に呼ぶ。削除は別スレッドで行い、失敗しても動作を壊さない。
     * 削除できた場合だけ onDeleted をメインスレッドで呼ぶ。
     */
    fun deleteUpdateApkIfUpdated(onDeleted: () -> Unit) {
        val from = prefs.getLong(KEY_PENDING_FROM_VERSION, 0L)
        val to = prefs.getLong(KEY_PENDING_TO_VERSION, 0L)
        if (!shouldDeleteUpdateApk(from, to, currentVersion().versionCode)) return
        // 記録は先に消す（削除に失敗しても毎回試し続けない）。
        // 旧方式（ファイル選択）で保存したURIの記録も片付ける。
        prefs.edit()
            .remove(KEY_PENDING_FROM_VERSION)
            .remove(KEY_PENDING_TO_VERSION)
            .remove(KEY_UPDATE_APK_URI_LEGACY)
            .apply()
        executor.execute {
            val deleted = try {
                val apkFile = updateApkFile()
                apkFile.isFile && apkFile.delete()
            } catch (e: Exception) {
                false
            }
            // キャッシュの写しも片付ける
            try {
                updateCacheFile().delete()
            } catch (e: Exception) {
                // 消せなくても問題ない
            }
            if (deleted) mainHandler.post { onDeleted() }
        }
    }

    private fun updateCacheFile(): File =
        File(File(appContext.cacheDir, "update"), UPDATE_APK_NAME)

    private fun packageInfo(packageName: String): PackageInfo {
        val flags = signingFlags()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.packageManager.getPackageInfo(
                packageName, PackageManager.PackageInfoFlags.of(flags.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            appContext.packageManager.getPackageInfo(packageName, flags)
        }
    }

    private fun archiveInfo(file: File): PackageInfo? {
        val flags = signingFlags()
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.packageManager.getPackageArchiveInfo(
                file.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            appContext.packageManager.getPackageArchiveInfo(file.absolutePath, flags)
        } ?: return null
        // 署名の取得に必要なため、場所を教えておく
        info.applicationInfo?.sourceDir = file.absolutePath
        info.applicationInfo?.publicSourceDir = file.absolutePath
        return info
    }

    private fun signingFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

    private fun versionCodeOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }

    /** 更新用APKの署名が現在のアプリと一致するか。 */
    private fun signaturesMatch(archive: PackageInfo): Boolean {
        val current = signatureDigests(packageInfo(appContext.packageName))
        val apk = signatureDigests(archive)
        return current.isNotEmpty() && current == apk
    }

    private fun signatureDigests(info: PackageInfo): Set<String> {
        val signatures: Array<Signature> =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.signingInfo?.apkContentsSigners ?: emptyArray()
            } else {
                @Suppress("DEPRECATION")
                info.signatures ?: emptyArray()
            }
        return signatures.map { signature ->
            MessageDigest.getInstance("SHA-256")
                .digest(signature.toByteArray())
                .joinToString("") { byte -> "%02x".format(byte) }
        }.toSet()
    }

    companion object {
        const val APK_MIME_TYPE = "application/vnd.android.package-archive"

        /** 旧方式（ファイル選択）で保存していたURIの記録。片付け用。 */
        private const val KEY_UPDATE_APK_URI_LEGACY = "update_apk_uri"
        private const val KEY_PENDING_FROM_VERSION = "update_pending_from_version"
        private const val KEY_PENDING_TO_VERSION = "update_pending_to_version"
    }
}
