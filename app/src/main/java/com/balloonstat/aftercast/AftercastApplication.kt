package com.balloonstat.aftercast

import android.app.Application
import com.balloonstat.aftercast.playback.DeviceConnectionWatcher

/**
 * アプリ全体の入口。Bluetooth音声機器と有線イヤホンの接続・切断を
 * プロセスが生きている間ずっと見張り、接続で自動再生、切断で一時停止する。
 */
class AftercastApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        deviceWatcher = DeviceConnectionWatcher(this).also { it.register() }
    }

    companion object {
        /** 機器の接続監視（Bluetooth受信からも同じものを使う）。 */
        var deviceWatcher: DeviceConnectionWatcher? = null
            private set
    }
}
