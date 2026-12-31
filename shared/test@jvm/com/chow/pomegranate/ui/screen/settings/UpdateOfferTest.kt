package com.chow.pomegranate.ui.screen.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.use
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.service.update.AppRelease
import com.chow.pomegranate.service.update.AppUpdate
import com.chow.pomegranate.service.update.UpdatePackage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UpdateOfferTest {
    @Test
    fun actionsRemainReachableWithAnyReleaseBody() {
        val asset = UpdatePackage("example.apk", "https://example.org/example.apk", 1536L, "")
        val bodies = listOf(
            "" to AppLanguage.SimplifiedChinese,
            "A single change with no heading." to AppLanguage.English,
            (1..60).joinToString("\n") { "- 第 $it 項" } to AppLanguage.TraditionalChinese,
        )
        for ((notes, language) in bodies) {
            for (automatic in listOf(false, true)) {
                val release = AppRelease("v1.5.0", notes, null, false)
                val packages = if (notes.isEmpty()) emptyList() else listOf(asset)
                val actions = mutableListOf<Any>()
                var height = 0
                ImageComposeScene(380, 760) {
                    ProvideAppLanguage(language) {
                        CompositionLocalProvider(LocalInspectionMode provides true) {
                            MaterialTheme {
                                UpdateOffer(
                                    update = AppUpdate(release, packages),
                                    automatic = automatic,
                                    onPostpone = { actions.add(it) },
                                    onOpenRelease = { actions.add(it) },
                                    onDownload = { actions.add(it) },
                                    modifier = Modifier.onSizeChanged { height = it.height },
                                )
                            }
                        }
                    }
                }.use { scene ->
                    scene.render(0L).close()
                    assertTrue(height in 150..608, "Unexpected offer height: $height")
                    fun tap(x: Float, fromBottom: Int) {
                        for (type in listOf(PointerEventType.Press, PointerEventType.Release)) {
                            scene.sendPointerEvent(type, Offset(x, (height - fromBottom).toFloat()), type = PointerType.Touch)
                        }
                    }
                    tap(190f, if (automatic) 78 else 42)
                    assertEquals<Any>(packages.firstOrNull() ?: release.page, actions.single())
                    if (automatic) {
                        tap(100f, 28)
                        tap(280f, 28)
                        assertEquals(listOf<Any>(true, false), actions.drop(1))
                    }
                }
            }
        }
    }
}
