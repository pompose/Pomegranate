package com.chow.pomegranate.ui.screen.electricity

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.service.electricity.ElectricityDay
import com.chow.pomegranate.service.electricity.MeterOutcome
import com.chow.pomegranate.service.electricity.MeterStatus
import com.chow.pomegranate.service.electricity.electricityRoomFor
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ElectricityLayoutTest {
    private val rooms = listOf("06105", "14607", "29601").map { checkNotNull(electricityRoomFor(null, it)) }

    @Test
    fun pickerRendersEmptyAndSelectedRoomsAtDifferentWindowSizes() {
        for (language in AppLanguage.entries) {
            for ((width, height) in listOf(320 to 600, 720 to 300, 1280 to 820)) {
                fun render(empty: Boolean, selected: String?) = ImageComposeScene(width, height) {
                    ProvideAppLanguage(language) {
                        CompositionLocalProvider(LocalDensity provides Density(1f, if (width == 320) 1.5f else 1f)) {
                            MaterialTheme {
                                Box(Modifier.widthIn(max = 560.dp)) {
                                    RoomPicker(if (empty) emptyList() else rooms, selected, false, {}, {}, {})
                                }
                            }
                        }
                    }
                }.use { scene ->
                    scene.render().use { image -> checkNotNull(image.encodeToData()).use { it.bytes } }
                }
                val query = render(false, null)
                assertFalse(query.contentEquals(render(true, null)))
                assertFalse(query.contentEquals(render(false, "14607")))
            }
        }
    }

    @Test
    fun roomAndStatusUseCurrentLanguageIncludingAfterAnUpdate() {
        for ((language, label) in mapOf(
            AppLanguage.SimplifiedChinese to "6栋 · 105",
            AppLanguage.TraditionalChinese to "6棟 · 105",
            AppLanguage.English to "Building 6 · 105",
        )) {
            val status = MeterStatus("10:30", MeterOutcome.Updated, "16.32")
            ImageComposeScene(320, 600) {
                ProvideAppLanguage(language) {
                    MaterialTheme {
                        assertEquals(label, rooms.first().label())
                        assertTrue(status.label().contains("16.32"))
                        for (outcome in MeterOutcome.entries) {
                            val text = status.copy(outcome = outcome).label()
                            assertTrue(text.contains("10:30"))
                            assertFalse(text.contains('%'))
                            if (language == AppLanguage.English) assertFalse(text.any { it in '一'..'龥' })
                        }
                        Column {
                            ElectricityRoomRow(rooms.first()) {}
                            val day = ElectricityDay(LocalDate(2026, 12, 1), 2.86, "16.32", "10:00")
                            UsageDayRow(day, 4.0, compact = true)
                            UsageDayRow(day.copy(usage = null), 4.0, compact = false)
                        }
                    }
                }
            }.use { it.render().close() }
        }
    }
}
