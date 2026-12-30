package com.chow.pomegranate.ui.screen.feature

import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.scene.SceneStrategyScope
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.repository.FavoriteCourse
import com.chow.pomegranate.repository.FavoriteInsertion
import com.chow.pomegranate.repository.FavoriteMove
import com.chow.pomegranate.repository.CourseGroup
import com.chow.pomegranate.repository.CourseWorkspaceState
import com.chow.pomegranate.repository.resolveGroups
import com.chow.pomegranate.service.academic.affairs.model.SelectableCourse
import com.chow.pomegranate.ui.component.AnimatedStaggeredCardGrid
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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
    fun favoriteGroupAnimatesBothWaysAndCanReverseDuringCollapse() {
        val group = CourseGroup(name = "通识课", members = listOf("0", "1", "2"))
        val work = CourseWorkspaceState(favorites = favorites.take(3), groups = listOf(group))
        val rows = work.favoriteResults("").getValue(FavoriteFilter.All)
        for (width in listOf(380, 860)) {
            val expanded = mutableStateOf(false)
            val grid = LazyStaggeredGridState()
            lateinit var following: LayoutCoordinates
            ImageComposeScene(width, 620) {
                ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                    MaterialTheme(motionScheme = MotionScheme.expressive()) {
                        val expansion = updateTransition(expanded.value)
                        AnimatedStaggeredCardGrid(
                            332.dp, state = grid, verticalItemSpacing = 8.dp, expansions = listOf(expansion),
                        ) {
                            item(key = group.id, span = StaggeredGridItemSpan.FullLine) {
                                FavoriteGroupHeader(
                                    group, rows, work, enabled = true, selecting = false, expanded = expanded.value,
                                    onExpand = { expanded.value = !expanded.value }, onAdd = {}, onEdit = {}, onToggle = {},
                                )
                            }
                            favoriteGroupMembers(group.id, expansion, rows, null) { Spacer(Modifier.height(76.dp)) }
                            item(key = "following", span = StaggeredGridItemSpan.FullLine) {
                                Spacer(Modifier.height(48.dp).onGloballyPositioned { following = it })
                            }
                        }
                    }
                }
            }.use { scene ->
                var time = 0L
                fun advance(count: Int): Int {
                    repeat(count) {
                        time += 16_000_000L
                        scene.render(time).close()
                        val next = grid.layoutInfo.visibleItemsInfo.single { it.key == "following" }
                        assertEquals(next.offset.y.toFloat(), following.positionInWindow().y, 1f)
                    }
                    return grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == favorites.first().key }?.size?.height ?: 0
                }
                fun click() {
                    for (event in listOf(PointerEventType.Press, PointerEventType.Release)) {
                        scene.sendPointerEvent(event, Offset(140f, 34f), type = PointerType.Mouse, button = PointerButton.Primary)
                    }
                }
                assertEquals(0, advance(2))
                click()
                assertTrue(advance(5) in 1..83)
                assertEquals(84, advance(60))
                click()
                assertTrue(advance(5) in 1..83)
                click()
                assertEquals(84, advance(60))
                click()
                assertEquals(0, advance(60))
                assertEquals(2, grid.layoutInfo.totalItemsCount)
            }
        }
    }

    @Test
    fun draggingOutKeepsTheUngroupedTargetInPlaceUntilRelease() {
        val group = CourseGroup(name = "通识课", members = listOf("0", "1", "2"))
        val favorites = favorites.map { it.copy(course = it.course.copy(courseId = it.course.id)) }
        val work = CourseWorkspaceState(favorites = favorites, groups = listOf(group))
        val rows = work.favoriteResults("").getValue(FavoriteFilter.All)
        for (pointer in listOf(PointerType.Mouse, PointerType.Touch)) {
            val grid = LazyStaggeredGridState()
            val saving = mutableStateOf(false)
            val drag = FavoriteGroupDrag(work, work.groups) { saving.value }
            val saved = mutableListOf<FavoriteMove>()
            ImageComposeScene(860, 720) {
                ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                    MaterialTheme {
                        val expansion = updateTransition(true)
                        val gestures = if (saving.value) Modifier else drag.gestures(grid) {
                            saving.value = true
                            saved.add(it)
                        }
                        Box(Modifier.fillMaxSize().then(gestures)) {
                            AnimatedStaggeredCardGrid(
                                332.dp, state = grid, verticalItemSpacing = 8.dp, expansions = listOf(expansion),
                            ) {
                                val card: @Composable (FavoriteRow) -> Unit = { row ->
                                    SelectionCourseCard(
                                        row.record, work, enabled = true, source = row.favorite, drag = drag,
                                        group = work.groupByClass[row.favorite.course.id], selectedCourse = null,
                                        selecting = true, canSelect = true, onStartSelection = {},
                                        onToggleSelection = { error("toggle") }, onDetail = {}, onAction = {},
                                    )
                                }
                                item(key = group.id, span = StaggeredGridItemSpan.FullLine) { Spacer(Modifier.height(68.dp)) }
                                favoriteGroupMembers(group.id, expansion, rows.take(3), drag, card)
                                item(key = "ungrouped", span = StaggeredGridItemSpan.FullLine) { drag.UngroupedHeader() }
                                items(drag.rows(null), key = { it.favorite.key }, content = card)
                            }
                            drag.Preview(grid)
                        }
                    }
                }
            }.use { scene ->
                var time = 0L
                fun frame() {
                    time += 16_000_000L
                    scene.render(time).close()
                }
                fun slot(key: String) = grid.layoutInfo.visibleItemsInfo.single { it.key == key }
                fun send(type: PointerEventType, position: Offset) {
                    val button = if (pointer == PointerType.Mouse && type != PointerEventType.Move) PointerButton.Primary else null
                    scene.sendPointerEvent(type, position, type = pointer, button = button)
                    frame()
                }
                repeat(15) { frame() }
                val top = slot("ungrouped").offset.y
                val start = slot(favorites[1].key).let { Offset(it.offset.x + 24f, it.offset.y + it.size.height / 2f) }
                val end = slot(favorites[4].key).let {
                    Offset(it.offset.x + it.size.width / 2f, it.offset.y + it.size.height / 4f)
                }
                send(PointerEventType.Press, start)
                for (i in 1..32) send(PointerEventType.Move, start + (end - start) * (i / 32f))
                repeat(12) { frame() }
                assertEquals(top, slot("ungrouped").offset.y)
                assertEquals(listOf("3", "1", "4"), drag.rows(null).map { it.favorite.course.id })
                assertTrue(saved.isEmpty())
                send(PointerEventType.Release, end)
                assertEquals(FavoriteMove.OutOfGroup(group.id, "1", FavoriteInsertion(favorites[4].key, false)), saved.single())
                assertEquals(null, drag.vacancyHeight(group.id))
                // 写入较慢时也不应先排回原位。写入失败、数据未更新时才恢复。
                repeat(16) {
                    frame()
                    assertEquals(listOf("3", "1", "4"), drag.rows(null).map { it.favorite.course.id })
                    assertTrue(slot(favorites[1].key).offset.y > slot("ungrouped").offset.y)
                }
                saving.value = false
                frame()
                assertEquals(listOf("0", "1", "2"), drag.rows(group.id).map { it.favorite.course.id })
                assertEquals(listOf("3", "4"), drag.rows(null).map { it.favorite.course.id })
            }
        }
    }

    @Test
    fun droppingAnAutomaticGroupAppendsAllSectionsOnlyOnRelease() {
        val target = CourseGroup(name = "体育课", members = listOf("3", "4"))
        val auto = CourseGroup(name = "课程", members = listOf("2", "0", "1"), automatic = true)
        val work = CourseWorkspaceState(favorites = favorites, groups = listOf(target, auto))
        val drag = FavoriteGroupDrag(work, work.groups)
        assertEquals(emptyList(), drag.course(favorites[3]).additions)
        val blocked = FavoriteGroupDrag(work.copy(selectedIds = setOf("0")), work.groups)
        assertEquals(emptyList(), blocked.course(favorites[2]).additions)
        assertEquals(emptyList(), FavoriteGroupDrag(work, listOf(auto)).course(favorites[1]).additions)
        val grid = LazyStaggeredGridState()
        val saved = mutableListOf<FavoriteMove>()
        val rows = work.favoriteResults("").getValue(FavoriteFilter.All)
        ImageComposeScene(360, 360) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize().then(drag.gestures(grid) { saved.add(it) })) {
                        AnimatedStaggeredCardGrid(332.dp, state = grid) {
                            for (group in drag.groups) item(key = group.id) {
                                FavoriteGroupHeader(
                                    group, rows.filter { it.favorite.course.id in group.members }, work,
                                    enabled = true, selecting = false, expanded = false, drag = drag,
                                    onExpand = { error("expand") }, onAdd = {}, onEdit = { error("edit") },
                                    onToggle = { error("select") },
                                )
                            }
                        }
                        drag.Preview(grid)
                    }
                }
            }
        }.use { scene ->
            scene.render().close()
            val start = grid.layoutInfo.visibleItemsInfo.last().let { it.offset.y + it.size.height / 2f }
            for (pointer in listOf(PointerType.Touch, PointerType.Mouse)) {
                saved.clear()
                fun send(type: PointerEventType, y: Float, x: Float = 24f) {
                    val button = if (pointer == PointerType.Mouse && type != PointerEventType.Move) PointerButton.Primary else null
                    scene.sendPointerEvent(type, Offset(x, y), type = pointer, button = button)
                    scene.render().close()
                }
                send(PointerEventType.Press, start)
                send(PointerEventType.Move, 34f, 180f)
                assertEquals(target, drag.target)
                send(PointerEventType.Move, start)
                assertEquals(null, drag.target)
                send(PointerEventType.Release, 260f)
                send(PointerEventType.Press, start)
                send(PointerEventType.Move, 34f, 180f)
                assertEquals(emptyList(), saved)
                send(PointerEventType.Release, 34f, 180f)
                assertEquals(listOf<FavoriteMove>(FavoriteMove.IntoGroup(target.id, auto.members)), saved)
                assertEquals(null, drag.target)
                send(PointerEventType.Press, start)
                send(PointerEventType.Move, 34f)
                assertEquals(listOf(auto, target), drag.groups)
                assertEquals(null, drag.target)
                send(PointerEventType.Release, 34f)
                assertEquals(FavoriteMove.Groups(auto.id, target.id), saved.last())
            }
        }
    }

    @Test
    fun draggingFromCardScrollsBackToEmptyGroupAfterSourceLeavesViewport() {
        val target = CourseGroup(name = "体育课")
        val favorite = favorites.first()
        val work = CourseWorkspaceState(favorites = listOf(favorite), groups = listOf(target))
        val drag = FavoriteGroupDrag(work, work.groups)
        val grid = LazyStaggeredGridState()
        val saved = mutableListOf<FavoriteMove>()
        var details = 0
        ImageComposeScene(420, 320) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize().then(drag.gestures(grid) { saved.add(it) })) {
                        AnimatedStaggeredCardGrid(332.dp, state = grid) {
                            item(key = target.id) {
                                FavoriteGroupHeader(
                                    target, emptyList(), work, enabled = true, selecting = false, expanded = false,
                                    drag = drag, onExpand = {}, onAdd = { error("add") }, onEdit = {}, onToggle = {},
                                )
                            }
                            repeat(9) { item(key = it) { Spacer(Modifier.height(72.dp)) } }
                            item(key = favorite.key) {
                                SelectionCourseCard(
                                    favorite.record(work), work, enabled = true, source = favorite, drag = drag,
                                    group = null, selectedCourse = null, selecting = false, canSelect = true,
                                    onStartSelection = { error("select") }, onToggleSelection = {},
                                    onDetail = { details++ }, onAction = { error("submit") },
                                )
                            }
                        }
                        drag.Preview(grid)
                    }
                }
            }
        }.use { scene ->
            var time = 0L
            fun frame() {
                scene.render(time).close()
                time += 20_000_000L
            }
            fun touch(type: PointerEventType, point: Offset) {
                scene.sendPointerEvent(type, point, type = PointerType.Touch)
                frame()
            }
            frame()
            grid.requestScrollToItem(10)
            repeat(15) { frame() }
            val card = grid.layoutInfo.visibleItemsInfo.single { it.key == favorite.key }
            val middle = card.offset.y + card.size.height / 2f
            touch(PointerEventType.Press, Offset(70f, middle))
            touch(PointerEventType.Release, Offset(70f, middle))
            assertEquals(1, details)
            touch(PointerEventType.Press, Offset(24f, middle))
            touch(PointerEventType.Move, Offset(160f, 2f))
            repeat(90) { frame() }
            assertEquals(target.id, grid.layoutInfo.visibleItemsInfo.first().key)
            assertEquals(target, drag.target)
            assertEquals(emptyList(), saved)
            touch(PointerEventType.Release, Offset(160f, 32f))
            assertEquals(listOf<FavoriteMove>(FavoriteMove.IntoGroup(target.id, listOf("0"))), saved)
            assertEquals(1, details)
        }
    }

    @Test
    fun holdingAtEitherEdgeScrollsAndAllowsPositioningInTheSameGesture() = runTest {
        val group = CourseGroup(name = "体育课", members = listOf("0", "1"))
        val rows = favorites.take(3).map { it.copy(course = it.course.copy(courseId = it.course.id)) }
        val work = CourseWorkspaceState(favorites = rows, groups = listOf(group))
        val members = work.favoriteResults("").getValue(FavoriteFilter.All).take(2)
        val drag = FavoriteGroupDrag(work, work.groups)
        val expanded = mutableStateOf(false)
        val grid = LazyStaggeredGridState()
        val saved = mutableListOf<FavoriteMove>()
        ImageComposeScene(380, 400, coroutineContext = coroutineContext) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize().then(drag.gestures(grid) { saved.add(it) })) {
                        AnimatedStaggeredCardGrid(332.dp, state = grid, contentPadding = PaddingValues(bottom = 64.dp)) {
                            item(key = group.id) {
                                FavoriteGroupHeader(
                                    group, members, work, enabled = true, selecting = false, expanded = expanded.value,
                                    drag = drag, onExpand = { expanded.value = true }, onAdd = {}, onEdit = {}, onToggle = {},
                                )
                            }
                            for (row in rows) {
                                if (row == rows.last()) {
                                    repeat(9) { item(key = it) { Spacer(Modifier.height(72.dp)) } }
                                    item(key = "ungrouped") { drag.UngroupedHeader() }
                                } else if (!expanded.value) continue
                                item(key = row.key) {
                                    SelectionCourseCard(
                                        row.record(work), work, enabled = true, source = row, drag = drag,
                                        group = work.groupByClass[row.course.id], selectedCourse = null,
                                        selecting = false, canSelect = true, onStartSelection = {}, onToggleSelection = {},
                                        onDetail = {}, onAction = { error("submit") },
                                    )
                                }
                            }
                        }
                        drag.Preview(grid, bottomInset = 48.dp)
                    }
                }
            }
        }.use { scene ->
            var time = 0L
            fun frames(count: Int) = repeat(count) {
                scene.render(time).close()
                time += 20_000_000L
            }
            fun point(index: Int, fraction: Float) = grid.layoutInfo.visibleItemsInfo.single { it.key == rows[index].key }
                .let { Offset(24f, it.offset.y + it.size.height * fraction) }
            fun touch(type: PointerEventType, point: Offset) {
                scene.sendPointerEvent(type, point, type = PointerType.Touch)
                frames(2)
            }
            frames(1)
            grid.requestScrollToItem(11)
            frames(15)
            touch(PointerEventType.Press, point(2, 0.5f))
            touch(PointerEventType.Move, Offset(160f, 4f))
            frames(90)
            assertEquals(group, drag.target)
            delay(400)
            frames(2)
            assertEquals(false, expanded.value)
            delay(150)
            frames(15)
            assertEquals(true, expanded.value)
            val inside = point(0, 0.75f)
            touch(PointerEventType.Move, inside)
            assertEquals(emptyList(), saved)
            touch(PointerEventType.Release, inside)
            assertEquals(FavoriteMove.IntoGroup(group.id, listOf("2"), FavoriteInsertion("0", after = true)), saved.single())

            touch(PointerEventType.Press, point(0, 0.5f))
            touch(PointerEventType.Move, Offset(160f, 344f))
            frames(30)
            touch(PointerEventType.Move, Offset(160f, 200f))
            val stoppedAt = grid.layoutInfo.visibleItemsInfo.first().offset
            frames(12)
            assertEquals(stoppedAt, grid.layoutInfo.visibleItemsInfo.first().offset)
            touch(PointerEventType.Move, Offset(160f, 344f))
            frames(90)
            val outside = point(2, 0.25f)
            touch(PointerEventType.Move, outside)
            assertEquals(1, saved.size)
            touch(PointerEventType.Release, outside)
            assertEquals(
                FavoriteMove.OutOfGroup(group.id, "0", FavoriteInsertion(rows.last().key, after = false)), saved.last(),
            )
        }
    }

    @Test
    fun batchHandlesReorderAndMoveAcrossSectionsWithoutTogglingSelection() {
        val group = CourseGroup(name = "通识课", members = listOf("0", "1", "2"))
        val rows = favorites.map { it.copy(course = it.course.copy(courseId = it.course.id)) }
        val work = CourseWorkspaceState(favorites = rows, groups = listOf(group))
        val drag = FavoriteGroupDrag(work, work.groups)
        val selecting = mutableStateOf(false)
        val grid = LazyStaggeredGridState()
        val saved = mutableListOf<FavoriteMove>()
        var toggled = 0
        ImageComposeScene(380, 800) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    val activeDrag = drag.takeIf { selecting.value }
                    Box(Modifier.fillMaxSize().then(activeDrag?.gestures(grid) { saved.add(it) } ?: Modifier)) {
                        AnimatedStaggeredCardGrid(332.dp, state = grid) {
                            for (section in listOf(group.id, null)) {
                                if (section == null) item(key = "ungrouped") { activeDrag?.UngroupedHeader() }
                                val visible = activeDrag?.rows(section)?.map { it.favorite }
                                    ?: rows.filter { work.groupByClass[it.course.id]?.id == section }
                                for (row in visible) item(key = row.key) {
                                    SelectionCourseCard(
                                        row.record(work), work, enabled = true, source = row, drag = activeDrag,
                                        group = work.groupByClass[row.course.id], selectedCourse = null,
                                        selecting = selecting.value, canSelect = true, onStartSelection = {}, onToggleSelection = { toggled++ },
                                        onDetail = {}, onAction = { error("submit") },
                                    )
                                }
                            }
                        }
                        activeDrag?.Preview(grid)
                    }
                }
            }
        }.use { scene ->
            var time = 0L
            fun frame() {
                scene.render(time).close()
                time += 20_000_000L
            }
            fun point(key: String, at: Float) = grid.layoutInfo.visibleItemsInfo.single { it.key == key }
                .let { Offset(24f, it.offset.y + it.size.height * at) }
            fun move(from: String, to: String, fraction: Float = 0.5f) {
                val start = point(from, 0.5f)
                val end = point(to, fraction)
                val before = saved.size
                scene.sendPointerEvent(PointerEventType.Press, start, type = PointerType.Touch)
                scene.sendPointerEvent(PointerEventType.Move, end, type = PointerType.Touch)
                repeat(12) { frame() }
                assertEquals(before, saved.size)
                if (selecting.value && to != "ungrouped") {
                    val slot = point(from, 0.5f)
                    assertTrue(if (end.y > start.y) slot.y > start.y else slot.y < start.y)
                }
                scene.sendPointerEvent(PointerEventType.Release, end, type = PointerType.Touch)
                repeat(12) { frame() }
            }
            frame()
            move("General:0", "General:2")
            assertEquals(emptyList(), saved)
            selecting.value = true
            repeat(16) { frame() }
            val origin = point("General:0", 0.5f)
            val last = point("General:2", 0.5f)
            scene.sendPointerEvent(PointerEventType.Press, origin, type = PointerType.Touch)
            // 连续慢拖再返回，动画经过手指时不应反复交换。
            val slots = mutableListOf<Int>()
            for (i in (1..32) + (31 downTo 0)) {
                val at = origin + (last - origin) * (i / 32f)
                scene.sendPointerEvent(PointerEventType.Move, at, type = PointerType.Touch)
                frame()
                val slot = drag.rows(group.id).indexOfFirst { it.favorite.course.id == "0" }
                if (slots.lastOrNull() != slot) slots.add(slot)
            }
            assertEquals(listOf(0, 1, 2, 1, 0), slots)
            scene.sendPointerEvent(PointerEventType.Release, origin, type = PointerType.Touch)
            repeat(12) { frame() }
            assertEquals(emptyList(), saved)
            move("General:0", "General:2")
            move("General:4", "General:3")
            move("General:1", "ungrouped")
            move("General:1", "General:3", 0.25f)
            move("General:1", "General:4", 0.75f)
            move("General:3", "General:0", 0.25f)
            move("General:3", "General:2", 0.75f)
            assertEquals(0, toggled)
            val checkbox = point("General:1", 0.5f).copy(x = 346f)
            scene.sendPointerEvent(PointerEventType.Press, checkbox, type = PointerType.Touch)
            scene.sendPointerEvent(PointerEventType.Release, checkbox, type = PointerType.Touch)
            frame()
            assertEquals(1, toggled)
            selecting.value = false
            repeat(16) { frame() }
            move("General:1", "General:2")
            assertEquals(
                listOf<FavoriteMove>(
                    FavoriteMove.Members(group.id, "0", "2"),
                    FavoriteMove.Ungrouped("General:4", "General:3"),
                    FavoriteMove.OutOfGroup(group.id, "1"),
                    FavoriteMove.OutOfGroup(group.id, "1", FavoriteInsertion("General:3", after = false)),
                    FavoriteMove.OutOfGroup(group.id, "1", FavoriteInsertion("General:4", after = true)),
                    FavoriteMove.IntoGroup(group.id, listOf("3"), FavoriteInsertion("0", after = false)),
                    FavoriteMove.IntoGroup(group.id, listOf("3"), FavoriteInsertion("2", after = true)),
                ),
                saved,
            )
        }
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
            drag(24f)
            assertEquals(listOf("1", "0", "2"), draft.value.members)
            // 上一项尚在归位时立刻再次触摸，滑动从手柄旁边开始也不能拖动弹层。
            drag(60f)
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
                scene.sendPointerEvent(event, Offset(24f, y), type = PointerType.Touch)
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
