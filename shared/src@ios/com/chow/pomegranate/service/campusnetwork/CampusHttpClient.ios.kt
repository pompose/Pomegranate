package com.chow.pomegranate.service.campusnetwork

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin

internal actual fun campusHttpClient(): HttpClient? = HttpClient(Darwin) {
    configureCampusClient()
    engine {
        configureSession {
            allowsCellularAccess = false
            URLCache = null
            HTTPCookieStorage = null
            URLCredentialStorage = null
        }
    }
}
