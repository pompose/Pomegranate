package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.repository.ClassroomReplacementRule
import com.chow.pomegranate.repository.ClassroomReplacements
import com.chow.pomegranate.repository.gdufeClassroomAliases
import com.chow.pomegranate.service.academic.affairs.model.TimetableCourse
import com.chow.pomegranate.service.academic.affairs.model.parseCompleteWeekRanges
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.ui.component.LocalClassroomReplacements
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import com.chow.pomegranate.ui.navigation.rememberStackEntries
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EmptyRoomsLayoutTest {
    private val date = LocalDate(2026, 12, 2)
    private val query = RoomQuery(Campus.Canton, 12, date.dayOfWeek, 5, 6, true)

    @Test
    fun pullAndButtonRefreshKeepResultsAndPreventRepeatedRequests() {
        val rooms = List(30) { RoomSchedule(TeachingRoom(Campus.Canton, "博学楼", (301 + it).toString()), emptyList()) }
        for (data in listOf(rooms, emptyList())) {
            val grid = LazyGridState()
            val initial = EmptyRoomsState(schedules = data, savedAt = 1234L, week = 12, loading = false)
            val state = mutableStateOf(initial)
            var requests = 0
            ImageComposeScene(390, 800) {
                MaterialTheme {
                    RoomBrowser(state.value, date, query, grid, {}, {
                        requests++
                        state.value = initial.copy(loading = true, refreshing = true)
                    }) {}
                }
            }.use { scene ->
                var time = 0L
                fun frame() {
                    scene.render(time).close()
                    time += 25_000_000L
                }
                fun touch(type: PointerEventType, x: Float, y: Float) {
                    scene.sendPointerEvent(type, Offset(x, y), type = PointerType.Touch)
                    frame()
                }
                fun pull() {
                    touch(PointerEventType.Press, 190f, 265f)
                    for (step in 1..12) touch(PointerEventType.Move, 190f, 265f + step * 30f)
                    touch(PointerEventType.Release, 190f, 625f)
                    repeat(24) { frame() }
                }
                fun button() {
                    touch(PointerEventType.Press, 362f, 32f)
                    touch(PointerEventType.Release, 362f, 32f)
                    repeat(8) { frame() }
                }
                repeat(20) { frame() }
                pull()
                assertEquals(1, requests, "pull with ${data.size} rooms")
                button()
                pull()
                assertEquals(1, requests)
                state.value = initial
                repeat(24) { frame() }
                if (data.isNotEmpty()) {
                    runBlocking { grid.scroll { scrollBy(1000f) } }
                    repeat(5) { frame() }
                    assertTrue(grid.firstVisibleItemIndex > 0)
                }
                val index = grid.firstVisibleItemIndex
                button()
                assertEquals(2, requests)
                assertEquals(index, grid.firstVisibleItemIndex)
                if (data.isNotEmpty()) assertEquals(rooms.size, grid.layoutInfo.totalItemsCount)
            }
        }
    }

    @Test
    fun periodSheetAppliesShortcutsAndManualRangesOnlyOnConfirmation() {
        val lesson = TimetableCourse("English", null, "1-16周", null, date.dayOfWeek, setOf(3, 4, 7, 8))
        val rooms = List(15) { index ->
            val room = TeachingRoom(Campus.Canton, listOf("博学楼", "笃行楼", "尚学楼")[index / 5], (301 + index).toString())
            val meeting = RoomMeeting(
                lesson.copy(sections = setOf(2, 3, 7 + index % 5)),
                parseCompleteWeekRanges(lesson.weeksString),
                ambiguousRoom = index == 1,
            )
            RoomSchedule(room, listOf(meeting))
        }
        val state = EmptyRoomsState(
            week = 12, loading = false, schedules = rooms,
            personal = RoomPersonalSchedule(listOf(lesson), emptyList()),
        )
        for ((width, height) in listOf(390 to 800, 1060 to 710, 320 to 650)) {
            for (sheet in listOf(false, true)) {
                val grid = LazyGridState()
                var applied: RoomQuery? = null
                ImageComposeScene(width, height, density = Density(1f, if (width == 320) 1.4f else 1f)) {
                    ProvideAppLanguage(if (width == 320) AppLanguage.English else AppLanguage.SimplifiedChinese) {
                        MaterialTheme(colorScheme = if (width == 1060) darkColorScheme() else lightColorScheme()) {
                            Surface {
                                if (sheet) RoomFilters(query, state, date) { applied = it }
                                else RoomBrowser(state, date, query, grid, { applied = it }, {}) {}
                            }
                        }
                    }
                }.use { scene ->
                    scene.render(0).close()
                    scene.render(500_000_000L).close()
                    if (!sheet) assertEquals(rooms.size, grid.layoutInfo.totalItemsCount)
                    if (sheet && width == 390) {
                        var time = 500_000_000L
                        fun tap(x: Float, y: Float) {
                            val point = Offset(x, y)
                            scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                            time += 20_000_000L
                            scene.render(time).close()
                            scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                            time += 100_000_000L
                            scene.render(time).close()
                        }
                        tap(260f, 86f)
                        assertEquals(null, applied)
                        tap(195f, 386f)
                        assertEquals(query.copy(start = 9, end = 12), applied)
                        tap(323f, 218f)
                        tap(153f, 218f)
                        tap(80f, 322f)
                        assertEquals(query.copy(start = 9, end = 12), applied)
                        tap(195f, 386f)
                        assertEquals(query.copy(start = 6, end = 8, onlyFree = false), applied)
                    }
                }
            }
        }
    }

    @Test
    fun roomGridAdaptsToPhoneLandscapeAndTabletInEveryLanguage() {
        val room = TeachingRoom(Campus.Canton, "博学楼", "409")
        val state = EmptyRoomsState(savedAt = 1798100000000L, week = 12, loading = false)
        for (language in AppLanguage.entries) {
            for ((width, height, columns) in listOf(Triple(320, 700, 1), Triple(740, 360, 2), Triple(1060, 710, 3))) {
                val grid = LazyGridState()
                fun render(count: Int) = ImageComposeScene(width, height) {
                    ProvideAppLanguage(language) {
                        MaterialTheme {
                            Surface {
                                val rooms = List(count) { RoomSchedule(room.copy(number = (409 + it).toString()), emptyList()) }
                                RoomBrowser(state.copy(schedules = rooms), date, query, grid, {}, {}) {}
                            }
                        }
                    }
                }.use { scene ->
                    scene.render().use { image -> checkNotNull(image.encodeToData()).use { it.bytes } }
                }
                val result = render(6)
                val cards = grid.layoutInfo.visibleItemsInfo
                assertEquals(columns, cards.map { it.column }.distinct().size, "$language at ${width}dp")
                assertFalse(result.contentEquals(render(0)))
            }
        }
    }

    @Test
    fun filtersRemainUsableWithLargeTextOnShortScreens() {
        for (language in AppLanguage.entries) {
            var applied: RoomQuery? = null
            ImageComposeScene(360, 300, density = Density(1f, 1.4f)) {
                ProvideAppLanguage(language) {
                    MaterialTheme { RoomFilters(query) { applied = it } }
                }
            }.use { scene ->
                scene.render(0).close()
                val button = Offset(180f, 260f)
                scene.sendPointerEvent(PointerEventType.Press, button, type = PointerType.Touch)
                scene.render(20_000_000L).close()
                scene.sendPointerEvent(PointerEventType.Release, button, type = PointerType.Touch)
                scene.render(100_000_000L).close()
                assertEquals(query, applied, language.tag)
            }
        }
    }

    @Test
    fun navigationBarOnlyAddsSpaceAfterTheLastRoom() {
        val rooms = List(30) { RoomSchedule(TeachingRoom(Campus.Canton, "博学楼", (301 + it).toString()), emptyList()) }
        val state = EmptyRoomsState(schedules = rooms, week = 12, loading = false)
        val heights = listOf(0, 24, 48).map { inset ->
            val grid = LazyGridState()
            ImageComposeScene(412, 800) {
                MaterialTheme { RoomBrowser(state, date, query, grid, {}, {}, WindowInsets(bottom = inset)) {} }
            }.use { scene ->
                scene.render(0).close()
                runBlocking { grid.scroll { scrollBy(10000f) } }
                scene.render(500_000_000L).close()
                val layout = grid.layoutInfo
                val last = layout.visibleItemsInfo.last()
                assertEquals(rooms.lastIndex, last.index)
                assertEquals(16 + inset, layout.viewportEndOffset - last.offset.y - last.size.height)
                layout.viewportSize.height
            }
        }
        assertEquals(1, heights.distinct().size)
    }

    @Test
    fun filtersAndSummaryStayFixedWhileScrollingAndButtonReturnsToFirstRoom() {
        val grid = LazyGridState()
        val rooms = List(40) { RoomSchedule(TeachingRoom(Campus.Canton, "博学楼", (301 + it).toString()), emptyList()) }
        val lesson = TimetableCourse("English", null, "1-16周", null, date.dayOfWeek, setOf(3, 4, 7, 8))
        val state = EmptyRoomsState(
            schedules = rooms, week = 12, loading = false, personal = RoomPersonalSchedule(listOf(lesson), emptyList()),
        )
        ImageComposeScene(412, 800) {
            MaterialTheme { RoomBrowser(state, date, query, grid, {}, {}) {} }
        }.use { scene ->
            fun frame(ms: Long) = scene.render(ms * 1_000_000L)
            fun header(ms: Long) = frame(ms).use { image ->
                val png = checkNotNull(image.encodeToData()).use { it.bytes }
                ImageIO.read(png.inputStream()).getRGB(0, 0, 412, 800 - grid.layoutInfo.viewportSize.height, null, 0, 412)
            }
            frame(0).close()
            val initial = header(500)
            assertTrue(800 - grid.layoutInfo.viewportSize.height in 182..205)
            runBlocking { grid.scroll { scrollBy(1200f) } }
            frame(600).close()
            runBlocking { grid.scroll { scrollBy(-70f) } }
            for (time in 700L..1400L step 50L) frame(time).close()
            assertTrue(grid.firstVisibleItemIndex > 0 && grid.lastScrolledBackward)
            assertContentEquals(initial, header(1500))
            val button = Offset(376f, 764f)
            scene.sendPointerEvent(PointerEventType.Press, button, type = PointerType.Touch)
            frame(1520).close()
            scene.sendPointerEvent(PointerEventType.Release, button, type = PointerType.Touch)
            for (time in 1540L..3800L step 40L) frame(time).close()
            assertFalse(grid.canScrollBackward)
        }
    }

    @Test
    fun buildingTagsPutUnconfirmedAccessLastAndStillAllowSelection() {
        val rooms = listOf("厚德楼", "拓新楼", "笃行楼").map {
            RoomSchedule(TeachingRoom(Campus.Foshan, it, "101"), emptyList())
        }
        val state = EmptyRoomsState(schedules = rooms, week = 12, loading = false)
        val original = query.atCampus(Campus.Foshan)
        val current = mutableStateOf(original)
        val grid = LazyGridState()
        ImageComposeScene(390, 800) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    RoomBrowser(state, date, current.value, grid, { current.value = it }, {}) {
                        error("Building selection opened $it")
                    }
                }
            }
        }.use { scene ->
            var time = 0L
            fun frame() {
                scene.render(time).close()
                time += 50_000_000L
            }
            fun tap(x: Float) {
                val position = Offset(x, 136f)
                scene.sendPointerEvent(PointerEventType.Press, position, type = PointerType.Touch)
                frame()
                scene.sendPointerEvent(PointerEventType.Release, position, type = PointerType.Touch)
                repeat(8) { frame() }
            }
            repeat(8) { frame() }
            tap(120f)
            assertEquals(original.copy(building = "笃行楼"), current.value)
            tap(196f)
            assertEquals(original.copy(building = "厚德楼"), current.value)
            assertEquals(1, grid.layoutInfo.totalItemsCount)
            tap(42f)
            assertEquals(original, current.value)
            assertEquals(3, grid.layoutInfo.totalItemsCount)
        }
    }

    @Test
    fun quickFiltersOpenTheCorrectRouteWithoutScrollingAtLargeFontScale() {
        val schedule = RoomSchedule(TeachingRoom(Campus.Canton, "实验楼", "315"), emptyList())
        val state = EmptyRoomsState(schedules = listOf(schedule), week = 12, loading = false)
        for (language in AppLanguage.entries) {
            val opened = mutableListOf<RoomOverlay>()
            ImageComposeScene(320, 660, density = Density(1f, 1.4f)) {
                ProvideAppLanguage(language) {
                    MaterialTheme {
                        RoomBrowser(state, date, query, rememberLazyGridState(), {}, {}) { opened.add(it) }
                    }
                }
            }.use { scene ->
                scene.render(0).close()
                var time = 500_000_000L
                for (x in listOf(60f, 160f, 270f)) {
                    val point = Offset(x, 88f)
                    scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                    scene.render(time).close()
                    scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                    time += 100_000_000L
                    scene.render(time).close()
                }
            }
            assertEquals(
                listOf<RoomOverlay>(
                    RoomPickerRoute(RoomPicker.Campus, query),
                    RoomPickerRoute(RoomPicker.Date, query), RoomFiltersRoute(query),
                ),
                opened, language.tag,
            )
        }
    }

    @Test
    fun dropdownReopensDuringExitAndReleasesNestedMenus() {
        val stack = NavBackStack<NavKey>(EmptyRoomsRoute)
        val anchor = RoomMenuAnchor()
        val rooms = listOf(RoomSchedule(TeachingRoom(Campus.Canton, "实验楼", "315"), emptyList()))
        val state = EmptyRoomsState(schedules = rooms, week = 12, loading = false)
        val visible = mutableListOf<RoomPicker>()
        ImageComposeScene(390, 780) {
            CompositionLocalProvider(LocalBackStack provides stack, LocalRoomMenuAnchor provides anchor) {
                MaterialTheme {
                    val entries = rememberStackEntries(stack, listOf(rememberSaveableStateHolderNavEntryDecorator())) { route ->
                        if (route is RoomPickerRoute) NavEntry<NavKey>(route, metadata = RoomMenuSceneStrategy.menu(route)) {
                            DisposableEffect(Unit) {
                                visible.add(route.picker)
                                onDispose { visible.remove(route.picker) }
                            }
                            RoomPickerMenu(route, date, 0, customDate = { error("no calendar") }, chooseWeek = {
                                stack.add(RoomPickerRoute(RoomPicker.Week, query))
                            }) { stack.popDestination() }
                        } else NavEntry(route) {
                            RoomBrowser(state, date, query, rememberLazyGridState(), {}, {}) { stack.add(it) }
                        }
                    }
                    NavDisplay(entries, sceneStrategies = listOf(RoomMenuSceneStrategy), onBack = { stack.popDestination() })
                }
            }
        }.use { scene ->
            var time = 0L
            fun frames(count: Int) = repeat(count) {
                scene.render(time).close()
                time += 50_000_000L
            }
            frames(6)
            val picker = RoomPickerRoute(RoomPicker.Date, query)
            stack.add(picker)
            frames(12)
            assertEquals(listOf(RoomPicker.Date), visible)
            stack.popDestination()
            frames(2)
            stack.add(picker)
            frames(16)
            assertEquals(listOf(RoomPicker.Date), visible)
            stack.add(RoomPickerRoute(RoomPicker.Week, query))
            frames(12)
            assertEquals(listOf(RoomPicker.Date, RoomPicker.Week), visible)
            stack.popDestination()
            frames(16)
            assertEquals(listOf(RoomPicker.Date), visible)
            stack.popDestination()
            frames(16)
            assertTrue(visible.isEmpty())
            assertEquals(EmptyRoomsRoute, stack.single())
        }
    }

    @Test
    fun dateMenuStartsWithTodayCrossesWeeksAndOffersCalendar() {
        val sunday = LocalDate(2026, 12, 6)
        val selected = query.copy(day = DayOfWeek.SUNDAY, building = "实验楼")
        val dates = mutableListOf<RoomQuery>()
        var calendar = false
        ImageComposeScene(390, 780) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    Column {
                        RoomPickerMenu(
                            RoomPickerRoute(RoomPicker.Date, selected), sunday, 12,
                            customDate = { calendar = true }, chooseWeek = { error("unexpected week selector") },
                        ) { dates.add(it) }
                    }
                }
            }
        }.use { scene ->
            var time = 0L
            fun tap(y: Float) {
                val point = Offset(48f, y)
                scene.render(time).close()
                scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                time += 50_000_000L
                scene.render(time).close()
                scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                time += 50_000_000L
                scene.render(time).close()
            }
            tap(24f)
            tap(72f)
            assertEquals(listOf(selected, selected.copy(week = 13, day = DayOfWeek.MONDAY)), dates)
            tap(120f)
            assertEquals(selected.copy(week = 13, day = DayOfWeek.TUESDAY), dates.last())
            tap(168f)
            assertTrue(calendar)
            assertEquals(3, dates.size)
        }
    }

    @Test
    fun pickersAndDetailsFitCompactAndWideWindowsInEveryLanguage() {
        val schedule = RoomSchedule(TeachingRoom(Campus.Canton, "实验楼", "315"), emptyList())
        for (language in AppLanguage.entries) {
            for ((width, height) in listOf(320 to 620, 680 to 320, 1060 to 710)) {
                for (picker in listOf<RoomPicker?>(null) + RoomPicker.entries) {
                    ImageComposeScene(width, height, density = Density(1f, if (width == 320) 1.4f else 1f)) {
                        ProvideAppLanguage(language) {
                            MaterialTheme(colorScheme = if (width > 700) darkColorScheme() else lightColorScheme()) {
                                if (picker == null) RoomWeekDialog(schedule, query) {}
                                else Column {
                                    RoomPickerMenu(RoomPickerRoute(picker, query), date, 12, customDate = {}, chooseWeek = {}) {}
                                }
                            }
                        }
                    }.use { scene ->
                        scene.render(0).close()
                        scene.render(500_000_000L).close()
                    }
                }
            }
        }
    }

    @Test
    fun buildingFilterAndRoomCardsUseActiveLocationRules() {
        fun render(
            building: String,
            number: String,
            rules: List<ClassroomReplacementRule> = emptyList(),
            campus: Campus = Campus.Canton,
        ): ByteArray {
            val room = TeachingRoom(campus, building, number)
            val state = EmptyRoomsState(schedules = listOf(RoomSchedule(room, emptyList())), week = 12, loading = false)
            return ImageComposeScene(400, 700) {
                CompositionLocalProvider(LocalClassroomReplacements provides ClassroomReplacements(rules)) {
                    MaterialTheme { RoomBrowser(state, date, query.copy(campus = campus, building = building), rememberLazyGridState(), {}, {}) {} }
                }
            }.use { scene ->
                scene.render().use { image -> checkNotNull(image.encodeToData()).use { it.bytes } }
            }
        }

        val builtin = gdufeClassroomAliases.single { it.source == "博学楼" }
        val custom = ClassroomReplacementRule("room", "博学楼409", "一教小厅")
        assertContentEquals(render("一教", "409"), render("博学楼", "409", listOf(builtin)))
        assertContentEquals(render("一教", "小厅"), render("博学楼", "409", listOf(builtin, custom)))
        assertContentEquals(render("博学楼", "409"), render("博学楼", "409", listOf(builtin.copy(enabled = false))))
        assertContentEquals(
            render("拓新楼", "103", campus = Campus.Foshan),
            render("拓新楼", "103", gdufeClassroomAliases, Campus.Foshan),
        )
    }
}
