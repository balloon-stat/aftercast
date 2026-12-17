package com.balloonstat.aftercast.playback

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.balloonstat.aftercast.AftercastApplication
import com.balloonstat.aftercast.ui.AppState

/**
 * Bluetooth機器の接続・切断を受ける（AndroidManifestに登録）。
 * アプリのプロセスが落ちていても接続で起こせるようにするための入口で、
 * プロセスが生きている間の細かい判定は DeviceConnectionWatcher が行う。
 * 機器の名前やアドレスは読まない（Bluetoothの許可を最小限にするため）。
 */
class BluetoothConnectionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                // 音声機器かどうかは出力先の一覧で確かめる。
                // プロファイルの接続がまだ済んでいない場合は、機器監視側の
                // 「出力機器が増えた」通知で自動再生が始まる。
                if (DeviceConnectionWatcher.hasBluetoothAudioOutput(context)) {
                    val watcher = AftercastApplication.deviceWatcher
                    if (watcher != null) {
                        watcher.onBluetoothConnected()
                    } else {
                        PlaybackService.requestAutoPlay(context)
                    }
                } else {
                    // 音声プロファイルの接続を待つため、サービスだけ起こしておく
                    PlaybackService.requestAutoPlayWhenReady(context)
                }
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                if (!DeviceConnectionWatcher.hasBluetoothAudioOutput(context)) {
                    val state = AppState.peek() ?: return
                    if (state.isPlaying) state.pausePlayback()
                }
            }
        }
    }
}
