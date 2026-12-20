package com.chow.pomegranate.ui.screen.electricity

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.use
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.service.electricity.ElectricityDay
import com.chow.pomegranate.service.electricity.ElectricityUsage
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertTrue

class ElectricityUsageChartTest {
    @Test
    fun rendersDailyWeeklyMonthlyAndMissingReadings() {
        val start = LocalDate(2026, 12, 1)
        for (language in AppLanguage.entries) {
            for (length in listOf(1, 7, 30, 0)) {
                val days = List(length) { index ->
                    ElectricityDay(start.plus(index, DateTimeUnit.DAY), index.toDouble(), "42", "10:00")
                }
                val data = ElectricityUsage(start, days.lastOrNull()?.date ?: start, days)
                ImageComposeScene(320, 400) {
                    ProvideAppLanguage(language) {
                        MaterialTheme(if (length == 7) darkColorScheme() else lightColorScheme()) {
                            Column { UsageSummary(data) }
                        }
                    }
                }.use { scene ->
                    scene.render().use { image ->
                        assertTrue(checkNotNull(image.encodeToData()).use { it.bytes.isNotEmpty() })
                    }
                }
            }
        }
    }
}
