package com.balloonstat.aftercast.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest

/**
 * Wi-Fi接続の有無を監視する（自動ダウンロード用）。
 * ポーリングはせず、ネットワーク状態の変化のコールバックで受ける。
 * Wi-Fiが既定の通信経路でない場合（モバイル通信が優先されている等）でも
 * 気づけるよう、Wi-Fiのネットワークそのものを監視する。
 */
@Suppress("DEPRECATION")
class WifiWatcher(
    context: Context,
    private val onChanged: (Boolean) -> Unit,
) {
    private val connectivityManager =
        context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val lock = Any()
    private val wifiNetworks = mutableSetOf<Network>()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val changed = synchronized(lock) {
                val was = wifiNetworks.isNotEmpty()
                wifiNetworks.add(network)
                !was
            }
            if (changed) onChanged(true)
        }

        override fun onLost(network: Network) {
            val changed = synchronized(lock) {
                wifiNetworks.remove(network)
                wifiNetworks.isEmpty()
            }
            if (changed) onChanged(false)
        }
    }

    init {
        // 登録前からつながっているWi-Fiも拾う
        try {
            connectivityManager.allNetworks.forEach { network ->
                val capabilities =
                    connectivityManager.getNetworkCapabilities(network)
                if (capabilities?.hasTransport(
                        NetworkCapabilities.TRANSPORT_WIFI
                    ) == true
                ) {
                    synchronized(lock) { wifiNetworks.add(network) }
                }
            }
        } catch (e: Exception) {
            // 読めなくてもコールバック側で拾える
        }
        try {
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            connectivityManager.registerNetworkCallback(request, callback)
        } catch (e: Exception) {
            // 登録できなくても isWifiConnected の直接確認で判定する
        }
    }

    /** 今Wi-Fiにつながっているかどうか。 */
    fun isWifiConnected(): Boolean {
        synchronized(lock) {
            if (wifiNetworks.isNotEmpty()) return true
        }
        // コールバックを取りこぼした場合に備えて直接も確認する
        return try {
            connectivityManager.allNetworks.any { network ->
                connectivityManager.getNetworkCapabilities(network)
                    ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
        } catch (e: Exception) {
            false
        }
    }
}
