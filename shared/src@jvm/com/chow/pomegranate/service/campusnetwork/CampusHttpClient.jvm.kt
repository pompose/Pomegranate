package com.chow.pomegranate.service.campusnetwork

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.net.Proxy

internal actual fun campusHttpClient(): HttpClient? = HttpClient(OkHttp) {
    configureCampusClient()
    engine {
        config {
            proxy(Proxy.NO_PROXY)
            retryOnConnectionFailure(false)
        }
    }
}
