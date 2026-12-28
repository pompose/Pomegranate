package com.chow.pomegranate.ui.component

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.use
import com.chow.pomegranate.tool.clipboard.readPlainText
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class ShareLinkButtonTest {
    @Test
    fun desktopCopiesOnlyTheOriginalUrl() {
        val url = "https://example.edu/notice.htm?id=123#details"
        val clipboard = object : Clipboard {
            private var entry: ClipEntry? = null
            override suspend fun getClipEntry() = entry
            override suspend fun setClipEntry(clipEntry: ClipEntry?) {
                entry = clipEntry
            }
        }
        val snackbar = SnackbarHostState()
        ImageComposeScene(48, 48) {
            CompositionLocalProvider(LocalClipboard provides clipboard, LocalSnackbarHostState provides snackbar) {
                MaterialTheme { ShareLinkButton(url) }
            }
        }.use { scene ->
            scene.render().close()
            val center = Offset(24f, 24f)
            scene.sendPointerEvent(PointerEventType.Press, center, type = PointerType.Touch)
            scene.sendPointerEvent(PointerEventType.Release, center, type = PointerType.Touch)
            scene.render().close()
            assertEquals(url, runBlocking { clipboard.readPlainText() })
        }
    }
}
