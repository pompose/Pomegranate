package com.chow.pomegranate.ui.component

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewOutcomeReceiver
import androidx.webkit.WebViewStartUpConfig
import androidx.webkit.WebViewStartUpResult
import androidx.webkit.WebViewStartupException
import com.multiplatform.webview.web.NativeWebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.roundToInt

@Composable
internal actual fun rememberDocumentEngine(): Result<Unit>? {
    val context = LocalContext.current.applicationContext
    return produceState<Result<Unit>?>(null, context) {
        value = suspendCancellableCoroutine { continuation ->
            val config = WebViewStartUpConfig.Builder(Dispatchers.IO.asExecutor()).build()
            WebViewCompat.startUpWebView(
                context, config,
                object : WebViewOutcomeReceiver<WebViewStartUpResult, WebViewStartupException> {
                    override fun onResult(result: WebViewStartUpResult) = continuation.resume(Result.success(Unit))
                    override fun onError(error: WebViewStartupException) = continuation.resume(Result.failure(error))
                },
            )
        }
    }.value
}

internal actual fun NativeWebView.scrollDocumentTo(offset: Int) {
    scrollTo(scrollX, (offset * resources.displayMetrics.density).roundToInt())
}

internal actual fun NativeWebView.configureDocumentViewport() {
    isVerticalScrollBarEnabled = false
    settings.apply {
        setSupportZoom(true)
        builtInZoomControls = true
        displayZoomControls = false
    }
}

internal actual fun NativeWebView.setDocumentViewVisible(visible: Boolean) {
    visibility = if (visible) View.VISIBLE else View.INVISIBLE
}

internal actual suspend fun NativeWebView.observeDocumentScroll(onScroll: (Int) -> Unit) {
    val density = resources.displayMetrics.density
    setOnScrollChangeListener { _, _, y, _, oldY -> if (y != oldY) onScroll((y / density).toInt()) }
    try {
        awaitCancellation()
    } finally {
        setOnScrollChangeListener(null)
    }
}
