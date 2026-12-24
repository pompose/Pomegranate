package com.chow.pomegranate.ui.screen.feature

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.use
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.repository.FavoriteCourse
import com.chow.pomegranate.repository.requestGroups
import com.chow.pomegranate.service.academic.affairs.model.SelectableCourse
import kotlin.test.Test
import kotlin.test.assertEquals

class RequestDragTest {
    @Test
    fun longPressMovesWithinCourseOnly() {
        val groups = List(5) { index ->
            FavoriteCourse(
                SelectableCourse(
                    id = "$index", courseId = if (index < 3) "A" else "B", name = "课程", credits = 1.0,
                    teacher = "教师$index", schedule = "周一", campusId = "1", capacity = 10, remaining = 5,
                    department = "", isOpenForSelection = true, isSelected = false, examMethodCode = "",
                ),
                "General",
            )
        }.requestGroups()
        val orders = mutableStateOf(mapOf("A" to listOf("0", "1", "2"), "B" to listOf("3", "4")))
        ImageComposeScene(480, 480) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    RequestOrderList(groups, orders.value, enabled = true) { code, ids ->
                        orders.value += code to requireNotNull(ids)
                    }
                }
            }
        }.use { scene ->
            fun touch(event: PointerEventType, y: Float) {
                scene.sendPointerEvent(event, Offset(60f, y), type = PointerType.Touch)
                scene.render().close()
            }
            scene.render().close()
            touch(PointerEventType.Press, 145f)
            Thread.sleep(600)
            scene.render().close()
            for (y in 150..410 step 10) touch(PointerEventType.Move, y.toFloat())
            touch(PointerEventType.Release, 410f)
            assertEquals(listOf("1", "2", "0"), orders.value["A"])
            assertEquals(listOf("3", "4"), orders.value["B"])
        }
    }
}
