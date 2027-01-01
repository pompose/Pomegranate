package com.chow.pomegranate.service.campusnetwork

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import org.koin.mp.KoinPlatform
import java.net.Proxy

// Wi-Fi 等待门户认证时，系统默认网络可能仍是移动数据。只绑定本次请求。
@Suppress("DEPRECATION")
internal actual fun campusHttpClient(): HttpClient? {
    val context = KoinPlatform.getKoin().get<Context>()
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val network = (listOfNotNull(manager.activeNetwork) + manager.allNetworks).firstOrNull {
        val caps = manager.getNetworkCapabilities(it) ?: return@firstOrNull false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
            (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
    } ?: return null
    return HttpClient(OkHttp) {
        configureCampusClient()
        engine {
            config {
                socketFactory(network.socketFactory)
                proxy(Proxy.NO_PROXY)
                retryOnConnectionFailure(false)
            }
        }
    }
}
