package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.use
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.scene.SceneStrategyScope
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.repository.FavoriteCourse
import com.chow.pomegranate.repository.CourseGroup
import com.chow.pomegranate.repository.CourseWorkspaceState
import com.chow.pomegranate.repository.resolveGroups
import com.chow.pomegranate.service.academic.affairs.model.SelectableCourse
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import kotlin.test.Test
import kotlin.test.assertEquals

class RequestDragTest {
    private val favorites = List(5) { index ->
        FavoriteCourse(
            SelectableCourse(
                id = "$index", courseId = if (index < 3) "A" else "B", name = "课程", credits = 1.0,
                teacher = "教师$index", schedule = "周一", campusId = "1", capacity = 10, remaining = 5,
                department = "", isOpenForSelection = true, isSelected = false, examMethodCode = "",
            ),
            "General",
        )
    }

    @Test
    fun pickerAddsWholeCoursesInTapOrderOnlyOnConfirmation() {
        val work = CourseWorkspaceState(favorites = favorites, groups = favorites.resolveGroups(emptyList()))
        val draft = mutableStateOf(CourseGroup(name = "体育课"))
        val list = LazyListState()
        ImageComposeScene(340, 420) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    Column {
                        CourseChoicePicker(work, draft.value, enabled = true, onCancel = {}, list = list) {
                            draft.value = draft.value.copy(members = it)
                        }
                    }
                }
            }
        }.use { scene ->
            var time = 0L
            fun frame() {
                scene.render(time).close()
                time += 40_000_000L
            }
            fun tap(id: String? = null) {
                repeat(14) { frame() }
                val row = list.layoutInfo.visibleItemsInfo.singleOrNull { it.key == "class:$id" }
                val point = if (id == null) Offset(220f, list.layoutInfo.viewportSize.height + 142f)
                    else Offset(48f, 108f + requireNotNull(row).offset + row.size / 2f)
                for (event in listOf(PointerEventType.Press, PointerEventType.Release)) {
                    scene.sendPointerEvent(event, point, type = PointerType.Touch)
                    frame()
                }
            }
            tap("0")
            tap("3")
            tap("0")
            tap("0")
            assertEquals(emptyList(), draft.value.members)
            tap()
            assertEquals(listOf("3", "4", "0", "1", "2"), draft.value.members)
        }
    }

    @Test
    fun groupCheckboxSelectsInPriorityOrderWithoutExpandingOrEditing() {
        val group = CourseGroup(name = "体育课", members = listOf("2", "0", "1"))
        val work = CourseWorkspaceState(favorites = favorites, groups = listOf(group))
        val rows = work.favoriteResults("").getValue(FavoriteFilter.Register)
        val grouped = rows.filter { it.favorite.course.id in group.members }
        var expanded = false
        var edits = 0
        var selected = emptyList<String>()
        ImageComposeScene(360, 90) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    Column {
                        FavoriteGroupHeader(
                            group, grouped, work, enabled = true, selecting = false, expanded = expanded,
                            onExpand = { expanded = !expanded }, onAdd = { error("Group already has courses") },
                            onEdit = { edits++ },
                            onToggle = { selected = it.map { item -> item.id } },
                        )
                    }
                }
            }
        }.use { scene ->
            scene.render().close()
            fun tap(x: Float) {
                for (event in listOf(PointerEventType.Press, PointerEventType.Release)) {
                    scene.sendPointerEvent(event, Offset(x, 34f), type = PointerType.Touch)
                    scene.render().close()
                }
            }
            tap(326f)
            assertEquals(group.members, selected)
            selected = emptyList()
            tap(110f)
            assertEquals(emptyList(), selected)
            assertEquals(true, expanded)
            assertEquals(0, edits)
            tap(27f)
            assertEquals(false, expanded)
            assertEquals(emptyList(), selected)
            assertEquals(0, edits)
            tap(278f)
            assertEquals(1, edits)
            assertEquals(false, expanded)
            assertEquals(emptyList(), selected)
        }
    }

    @Test
    fun emptyGroupHasSeparateAddAndEditActions() {
        val group = CourseGroup(name = "体育课")
        val work = CourseWorkspaceState(favorites = favorites, groups = listOf(group))
        val actions = mutableListOf<String>()
        ImageComposeScene(360, 90) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    FavoriteGroupHeader(
                        group, emptyList(), work, enabled = true, selecting = false, expanded = false,
                        onExpand = { actions.add("expand") }, onAdd = { actions.add("add") },
                        onEdit = { actions.add("edit") }, onToggle = { actions.add("toggle") },
                    )
                }
            }
        }.use { scene ->
            scene.render().close()
            for (x in listOf(254f, 326f)) {
                for (event in listOf(PointerEventType.Press, PointerEventType.Release)) {
                    scene.sendPointerEvent(event, Offset(x, 34f), type = PointerType.Touch)
                    scene.render().close()
                }
            }
            assertEquals(listOf("add", "edit"), actions)
        }
    }

    @Test
    fun headerInSelectionModeSubmitsOnlyCheckedClasses() {
        val group = CourseGroup(name = "体育课", members = listOf("2", "0", "1"))
        val work = CourseWorkspaceState(favorites = favorites, groups = listOf(group))
        val rows = work.favoriteResults("").getValue(FavoriteFilter.All)
        val checked = rows.batchCourses(false).take(3)
        var submitted = emptyList<String>()
        ImageComposeScene(360, 90) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    Column {
                        FavoriteListHeader(
                            work.copy(pendingSelect = checked), FavoriteFilter.All, rows,
                            enabled = true, selecting = true,
                        ) { items, drop, _ ->
                            assertEquals(false, drop)
                            submitted = items.map { it.id }
                        }
                    }
                }
            }
        }.use { scene ->
            scene.render().close()
            for (event in listOf(PointerEventType.Press, PointerEventType.Release)) {
                scene.sendPointerEvent(event, Offset(324f, 24f), type = PointerType.Touch)
                scene.render().close()
            }
            assertEquals(group.members, submitted)
        }
    }

    @Test
    fun draggingFirstClassToSecondKeepsTheOpenSheetInPlace() {
        val work = CourseWorkspaceState(favorites = favorites, groups = favorites.resolveGroups(emptyList()))
        val draft = mutableStateOf(work.groups.first())
        val list = LazyListState()
        val positions = mutableListOf<Float>()
        val provider = entryProvider<NavKey> {
            entry<CourseRequestOrderRoute>(metadata = BottomSheetSceneStrategy.bottomSheet()) {
                CourseChoiceEditor(
                    work, draft.value, enabled = true, onPick = {}, onExclude = {}, list = list,
                    modifier = Modifier.onGloballyPositioned { positions.add(it.positionInWindow().y) },
                ) { draft.value = it }
            }
        }
        val sheet = with(BottomSheetSceneStrategy<NavKey>()) {
            requireNotNull(SceneStrategyScope<NavKey>().calculateScene(listOf(provider(CourseRequestOrderRoute("term")))))
        }
        ImageComposeScene(360, 720) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) { MaterialTheme { sheet.content() } }
        }.use { scene ->
            var time = 0L
            fun frame() {
                scene.render(time).close()
                time += 20_000_000L
            }
            repeat(48) { frame() }
            val top = positions.last()
            positions.clear()
            val first = list.layoutInfo.visibleItemsInfo.first()
            val y = top + first.offset + first.size / 2f
            fun drag(x: Float) {
                fun touch(type: PointerEventType, offset: Float) {
                    scene.sendPointerEvent(type, Offset(x, y + offset), type = PointerType.Touch)
                    frame()
                }
                touch(PointerEventType.Press, 0f)
                for (i in 1..14) touch(PointerEventType.Move, i * 6f)
                touch(PointerEventType.Release, 84f)
            }
            drag(336f)
            assertEquals(listOf("1", "0", "2"), draft.value.members)
            // 上一项尚在归位时立刻再次触摸，滑动从手柄旁边开始也不能拖动弹层。
            drag(300f)
            repeat(36) { frame() }
            assertEquals(emptyList(), positions.filter { it != top })
        }
    }

    @Test
    fun draggingAcrossTwoRowsCommitsOnceOnRelease() {
        val work = CourseWorkspaceState(favorites = favorites, groups = favorites.resolveGroups(emptyList()))
        val draft = mutableStateOf(work.groups.first())
        var writes = 0
        val list = LazyListState()
        ImageComposeScene(480, 850) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    CourseChoiceEditor(work, draft.value, enabled = true, onPick = {}, onExclude = {}, list = list) {
                        writes++
                        draft.value = it
                    }
                }
            }
        }.use { scene ->
            fun touch(event: PointerEventType, y: Float) {
                scene.sendPointerEvent(event, Offset(454f, y), type = PointerType.Touch)
                scene.render().close()
            }
            scene.render().close()
            fun center(id: Int) = list.layoutInfo.visibleItemsInfo.single { it.key == "class:$id" }
                .let { it.offset + it.size / 2 }
            val start = center(0)
            val end = center(2) + 26
            touch(PointerEventType.Press, start.toFloat())
            scene.render().close()
            for (y in start..end step 6) {
                touch(PointerEventType.Move, y.toFloat())
            }
            assertEquals(0, writes)
            touch(PointerEventType.Release, end.toFloat())
            assertEquals(1, writes)
            assertEquals(listOf("1", "2", "0"), draft.value.members)
            assertEquals(listOf("3", "4"), work.groups.last().members)
        }
    }
}
