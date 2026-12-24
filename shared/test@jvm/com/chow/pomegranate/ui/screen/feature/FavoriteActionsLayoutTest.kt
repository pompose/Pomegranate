package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.repository.CourseWorkspaceState
import com.chow.pomegranate.repository.FavoriteCourse
import com.chow.pomegranate.service.academic.affairs.demo.MockAcademicAffairs
import com.chow.pomegranate.service.academic.affairs.model.CourseSearchParam
import com.chow.pomegranate.service.academic.affairs.model.CourseSelectCategory
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FavoriteActionsLayoutTest {
    @Test
    fun actionsStackWhenLargeTextDoesNotFitAndShareOneRowOnWideScreens() = runTest {
        val course = MockAcademicAffairs(0, 0).courseSystem.searchCourses(CourseSearchParam.General()).items.first()
        val favorites = listOf(false, true).map { selected ->
            FavoriteCourse(
                course.copy(id = selected.toString(), isSelected = selected, isDeleted = false),
                CourseSelectCategory.General.name,
            )
        }
        val rows = CourseWorkspaceState(favorites = favorites).favoriteResults("").getValue(FavoriteFilter.All)
        assertEquals(2, rows.size)
        for (language in AppLanguage.entries) {
            for (preferences in listOf(false, true)) {
                fun height(width: Int, visible: List<FavoriteRow> = rows): Int {
                    var measured = 0
                    ImageComposeScene(width, 500, density = Density(1f, 2f)) {
                        ProvideAppLanguage(language) {
                            MaterialTheme {
                                Column(Modifier.onSizeChanged { measured = it.height }) {
                                    FavoriteListHeader(
                                        work = CourseWorkspaceState(preferenceMode = preferences),
                                        filter = FavoriteFilter.All,
                                        rows = visible,
                                        enabled = true,
                                        onSubmit = { _, _, _ -> },
                                    )
                                }
                            }
                        }
                    }.use { it.render().close() }
                    return measured
                }
                val wide = height(800)
                val narrow = height(288)
                assertEquals(0, height(288, emptyList()))
                assertEquals(wide, height(288, rows.take(1)))
                assertTrue(wide > 0 && narrow >= 2 * wide, "$language: wide=$wide, narrow=$narrow")
            }
        }
    }
}
