package com.chow.pomegranate.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.repository.record
import com.chow.pomegranate.service.academic.affairs.model.AcademicProgressModule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AcademicProgressCardTest {
    @Test
    fun creditRingAndBarKeepMovingNearCompletion() {
        val record = AcademicProgressModule("通识课", 61.0, 59.0, emptyList()).record("general")
        for (ring in listOf(true, false)) {
            val active = mutableStateOf(true)
            ImageComposeScene(358, 80) {
                ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                    MaterialTheme {
                        if (ring) CompositionLocalProvider(LocalProgressWavesEnabled provides active.value) {
                            AcademicCreditCard(record, selected = false, onClick = null)
                        } else StudyProgress(59f / 61f)
                    }
                }
            }.use { scene ->
                fun frame(ms: Long) = scene.render(ms * 1_000_000L).use { image ->
                    checkNotNull(image.encodeToData()).use { it.bytes }
                }
                frame(0)
                frame(16)
                assertFalse(frame(1000).contentEquals(frame(1250)), "Wave is stationary (ring=$ring)")
                if (ring) {
                    active.value = false
                    frame(1300)
                    assertTrue(frame(2000).contentEquals(frame(2250)))
                    active.value = true
                    frame(2300)
                    assertFalse(frame(3000).contentEquals(frame(3250)))
                }
            }
        }
    }

    @Test
    fun compactRowsWrapAndOpenTheTappedModule() {
        val records = listOf(
            AcademicProgressModule("通识教育课程", 72.0, 18.0, emptyList()),
            AcademicProgressModule("专业核心课程 · 必修", 18.0, 18.0, emptyList()),
            AcademicProgressModule("跨学科课程", null, null, emptyList()),
            AcademicProgressModule("创新创业教育与社会实践课程 · 公共选修", 38.5, 24.5, emptyList()),
        ).mapIndexed { index, module -> module.record(index.toString()) }

        for ((width, scale) in listOf(358 to 1f, 288 to 1.5f)) {
            val heights = IntArray(records.size)
            var selected: StudyDetailRoute? = null
            ImageComposeScene(width, 900, density = Density(1f, scale)) {
                ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                    MaterialTheme {
                        Column {
                            records.forEachIndexed { index, record ->
                                Box(Modifier.onSizeChanged { heights[index] = it.height }) {
                                    StudyRecordCard(record, Icons.AutoMirrored.Rounded.TrendingUp, index) {
                                        selected = record.detail
                                    }
                                }
                            }
                        }
                    }
                }
            }.use { scene ->
                scene.render().close()
                if (scale == 1f) assertTrue(heights.take(3).all { it in 48..72 })
                else assertTrue(heights.first() > 72)
                assertTrue(heights.last() > heights.first())
                val point = Offset(width - 24f, heights[0] + heights[1] / 2f)
                scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                scene.render().close()
                assertEquals(records[1].detail, selected)
            }
        }
    }
}
