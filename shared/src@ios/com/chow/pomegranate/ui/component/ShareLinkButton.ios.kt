package com.chow.pomegranate.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.uikit.LocalUIViewController
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.popoverPresentationController

@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun rememberLinkSharer(): suspend (String) -> Unit {
    val presenter = LocalUIViewController.current
    return { url ->
        val controller = UIActivityViewController(listOf(checkNotNull(NSURL.URLWithString(url))), null)
        controller.popoverPresentationController?.apply {
            sourceView = presenter.view
            sourceRect = presenter.view.bounds
            permittedArrowDirections = 0uL
        }
        presenter.presentViewController(controller, animated = true, completion = null)
    }
}
