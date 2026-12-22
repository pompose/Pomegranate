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
import kotlin.test.Test
import kotlin.test.assertTrue

class FavoriteActionsLayoutTest {
    @Test
    fun actionsStackWhenLargeTextDoesNotFitAndShareOneRowOnWideScreens() {
        for (language in AppLanguage.entries) {
            for (preferences in listOf(false, true)) {
                fun height(width: Int): Int {
                    var measured = 0
                    ImageComposeScene(width, 500, density = Density(1f, 2f)) {
                        ProvideAppLanguage(language) {
                            MaterialTheme {
                                Column(Modifier.onSizeChanged { measured = it.height }) {
                                    FavoriteListHeader(
                                        work = CourseWorkspaceState(preferenceMode = preferences),
                                        filter = FavoriteFilter.All,
                                        rows = emptyList(),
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
                assertTrue(wide > 0 && narrow >= 2 * wide, "$language: wide=$wide, narrow=$narrow")
            }
        }
    }
}
