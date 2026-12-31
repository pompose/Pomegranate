package com.chow.pomegranate.ui.screen.login

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import org.jetbrains.skia.Bitmap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LoginButtonTest {
    @Test
    fun captchaStaysStableDuringExpansionAndCollapse() {
        var expanded by mutableStateOf(false)
        var preview by mutableStateOf<LoginCaptcha>(LoginCaptcha.Idle)
        val image = LoginCaptcha.Image(byteArrayOf(1))
        var displayed: LoginCaptcha? = null
        ImageComposeScene(320, 120) {
            MaterialTheme {
                LoginExtraFields(expanded, 6.dp) { transition ->
                    displayed = transition.displayedCaptcha(preview)
                    Spacer(Modifier.size(64.dp))
                }
            }
        }.use { scene ->
            fun frame(n: Int) = scene.render(n * 16_000_000L).close()
            frame(0)
            expanded = true
            preview = LoginCaptcha.Loading
            frame(1)
            preview = image
            for (n in 2..5) {
                frame(n)
                assertEquals(LoginCaptcha.Idle, displayed)
            }
            for (n in 6..60) frame(n)
            assertEquals(image, displayed)
            expanded = false
            preview = LoginCaptcha.Idle
            for (n in 61..68) {
                frame(n)
                assertEquals(image, displayed)
            }
        }
    }

    @Test
    fun flowStaysInsideTheCollapsedCircleAndFailureRestoresTheButton() {
        var busy by mutableStateOf(false)
        val success = mutableStateOf(0f)
        ImageComposeScene(320, 54) {
            MaterialTheme {
                LoginButton("Login", busy, false, success, !busy) {}
            }
        }.use { scene ->
            fun sample(ms: Long) = scene.render(ms * 1_000_000).use { image ->
                Bitmap.makeFromImage(image).use { bitmap ->
                    listOf(40, 132, 139, 181, 188, 280).map { bitmap.getColor(it, 27) }
                }
            }
            val idle = sample(0)
            assertEquals(idle.first(), idle.last())
            busy = true
            val frames = (1L..48L).map { sample(it * 16) }
            val first = frames[25]
            val second = frames.last()
            for (i in listOf(0, 1, 4, 5)) {
                assertEquals(0, first[i] ushr 24)
                assertEquals(first[i], second[i])
            }
            for (i in listOf(2, 3)) {
                assertEquals(255, first[i] ushr 24)
                assertTrue(first[i] != second[i])
            }
            busy = false
            repeat(20) { sample(800L + it * 16L) }
            assertEquals(idle, sample(1200))
        }
    }

    @Test
    fun restoringLongLabelAfterFailureKeepsFormHeightStable() {
        var busy by mutableStateOf(false)
        var height = 0
        val success = mutableStateOf(0f)
        ImageComposeScene(320, 480) {
            MaterialTheme {
                Column(Modifier.onSizeChanged { height = it.height }) {
                    LoginButton(
                        text = if (busy) "Connecting" else "Connect to campus VPN",
                        busy = busy,
                        signedIn = false,
                        success = success,
                        enabled = !busy,
                        onClick = {},
                    )
                }
            }
        }.use { scene ->
            scene.render(0L).close()
            val initial = height
            assertTrue(initial in 1 until 480)
            for (frame in 1..36) {
                busy = frame <= 18
                scene.render(frame * 16_000_000L).close()
                assertEquals(initial, height, "frame $frame")
            }
        }
    }
}
