package com.chow.pomegranate.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalClipboard
import com.chow.pomegranate.tool.clipboard.writePlainText

@Composable
internal actual fun rememberLinkSharer(): suspend (String) -> Unit {
    val clipboard = LocalClipboard.current
    return clipboard::writePlainText
}
