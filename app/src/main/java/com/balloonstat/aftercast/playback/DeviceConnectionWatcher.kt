package com.balloonstat.aftercast.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import com.balloonstat.aftercast.ui.AppState

/**
 * Bluetooth音声機器と有線イヤホンの接続・切断の監視（ポーリングはしない）。
 * アプリのプロセスが生きている間ずっと見張る（AftercastApplicationが登録する）。
 *
 * - Bluetooth音声機器（車、スピーカー、イヤホンすべて）が接続されたら自動再生する。
 *   止めていた場合も含めて常に始める。現在のエピソードはその位置から、
 *   ライブラリは最初から再生する（無ければ待ちの先頭。
 *   AppState.playForAutoPlay）。
 * - Bluetoothや有線イヤホンが切断されたら一時停止して位置を記憶する。
 *   音声出力先が急に無くなったこと（ACTION_AUDIO_BECOMING_NOISY）でも止める。
 *
 * 起動時点で既に接続されている機器では自動再生しない
 * （接続された瞬間だけを対象にするため、最初の一覧を覚えておく）。
 */
class DeviceConnectionWatcher(context: Context) {

    private val appContext: Context = context.applicationContext
    private val audioManager =
        appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val handler = Handler(Looper.getMainLooper())

    // 既に知っている出力機器のid（起動時点の接続分では自動再生しない）
    private val knownDeviceIds: MutableSet<Int> = mutableSetOf()

    // 自動再生の二重実行を防ぐ（接続の通知が複数来る場合がある）
    private var lastAutoPlayAtMs: Long = 0L

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            for (device in addedDevices) {
                if (!device.isSink) continue
                val isNew = knownDeviceIds.add(device.id)
                if (isNew && shouldAutoPlayOnDeviceAdded(kindOf(device.type))) {
                    onBluetoothConnected()
                }
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            val removedIds = removedDevices.map { it.id }.toSet()
            // まだ残っているBluetooth・有線の出力（車の通話用プロファイルだけが
            // 消えた場合などに、接続直後の自動再生を止めないため）
            val remainingKinds = audioManager
                .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .filter { it.isSink && it.id !in removedIds }
                .map { kindOf(it.type) }
            for (device in removedDevices) {
                if (!device.isSink) continue
                knownDeviceIds.remove(device.id)
                if (shouldPauseOnDeviceRemoved(kindOf(device.type), remainingKinds)) {
                    pausePlayback()
                }
            }
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                // Bluetooth音声出力がまだ残っている場合は、出力先の切り替えの
                // 途中とみなして止めない（接続直後の自動再生を止めないため）
                if (!hasBluetoothAudioOutput(appContext)) {
                    pausePlayback()
                }
            }
        }
    }

    fun register() {
        knownDeviceIds.clear()
        for (device in audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            knownDeviceIds.add(device.id)
        }
        audioManager.registerAudioDeviceCallback(deviceCallback, handler)
        appContext.registerReceiver(
            noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        )
    }

    /** Bluetooth音声機器が接続されたとき（機器監視とBluetooth受信の両方から呼ばれる）。 */
    fun onBluetoothConnected() {
        val now = System.currentTimeMillis()
        if (now - lastAutoPlayAtMs < 3_000) return
        lastAutoPlayAtMs = now
        handler.post {
            PlaybackService.requestAutoPlay(appContext)
        }
    }

    private fun pausePlayback() {
        handler.post {
            val state = AppState.peek() ?: return@post
            if (state.isPlaying) state.pausePlayback()
        }
    }

    companion object {
        /** AudioDeviceInfoの型を、判定用の種類に写す。 */
        fun kindOf(type: Int): AudioDeviceKind = when (type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            // TYPE_BLE_HEADSET / TYPE_BLE_SPEAKER（API 31以降。値はそのまま比べる）
            26, 27 -> AudioDeviceKind.BLUETOOTH
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET -> AudioDeviceKind.WIRED
            else -> AudioDeviceKind.OTHER
        }

        /** Bluetooth音声機器が今つながっているかどうか。 */
        fun hasBluetoothAudioOutput(context: Context): Boolean {
            val audioManager =
                context.applicationContext
                    .getSystemService(Context.AUDIO_SERVICE) as AudioManager
            return audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .any { it.isSink && kindOf(it.type) == AudioDeviceKind.BLUETOOTH }
        }
    }
}
