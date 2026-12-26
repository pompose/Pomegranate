package com.chow.pomegranate.ui.screen.transcript

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.service.foundation.Semester
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SemesterTrendTest {
    private val terms = generateSequence(Semester(2025, Semester.Term.First)) { it.next() }
        .take(8).map { it.toString() }.toList()

    private fun render(language: AppLanguage, width: Int, fontScale: Float, count: Int): List<String> {
        val semesters = terms.take(count)
        val grades = semesters.associateWith { TranscriptGpa(3.4, 3.0, 1, 0) }
        var labels = emptyList<String>()
        ImageComposeScene(width, 230, density = Density(1f, fontScale)) {
            ProvideAppLanguage(language) {
                MaterialTheme {
                    labels = semesterAxisLabels(
                        semesters, trendScale(listOf(3.4)), (width - 32).dp, MaterialTheme.typography.labelSmall,
                    ).labels
                    SemesterTrend(semesters, grades, semesters[1]) {}
                }
            }
        }.use { it.render().close() }
        return labels
    }

    @Test
    fun everySemesterHasALabelInChronologicalOrder() {
        for (language in AppLanguage.entries) {
            assertEquals(terms.take(3), render(language, 608, 1f, 3))
            val labels = render(language, 248, 1.6f, 3)
            val expected = if (language == AppLanguage.English) listOf("S1", "S2", "S1") else listOf("上", "下", "上")
            assertEquals(expected, labels.map { it.substringAfterLast(' ') })
            assertEquals(3, labels.distinct().size)
        }
    }

    @Test
    fun denseChartKeepsAllEightSemesterLabels() {
        for (language in AppLanguage.entries) {
            val labels = render(language, 288, 1.3f, 8)
            assertEquals(8, labels.distinct().size)
            assertTrue(labels.zip(terms).all { (label, term) -> label.startsWith(term.substring(2, 4)) })
        }
    }
}
