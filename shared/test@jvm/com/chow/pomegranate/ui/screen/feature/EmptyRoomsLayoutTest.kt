package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.repository.ClassroomReplacementRule
import com.chow.pomegranate.repository.ClassroomReplacements
import com.chow.pomegranate.repository.gdufeClassroomAliases
import com.chow.pomegranate.service.foundation.Campus
import com.chow.pomegranate.ui.component.LocalClassroomReplacements
import kotlinx.coroutines.runBlocking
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
                val cards = grid.layoutInfo.visibleItemsInfo.filter { it.index > 0 }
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
                assertEquals(rooms.size, last.index)
                assertEquals(16 + inset, layout.viewportEndOffset - last.offset.y - last.size.height)
                layout.viewportSize.height
            }
        }
        assertEquals(1, heights.distinct().size)
    }

    @Test
    fun filtersStayFixedAndButtonReturnsToFirstRoom() {
        val grid = LazyGridState()
        val rooms = List(40) { RoomSchedule(TeachingRoom(Campus.Canton, "博学楼", (301 + it).toString()), emptyList()) }
        val state = EmptyRoomsState(schedules = rooms, week = 12, loading = false)
        ImageComposeScene(412, 800) {
            MaterialTheme { RoomBrowser(state, date, query, grid, {}, {}) {} }
        }.use { scene ->
            fun frame(ms: Long) = scene.render(ms * 1_000_000L)
            fun header(ms: Long) = frame(ms).use { image ->
                val png = checkNotNull(image.encodeToData()).use { it.bytes }
                ImageIO.read(png.inputStream()).getRGB(0, 0, 412, 150, null, 0, 412)
            }
            frame(0).close()
            val initial = header(500)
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
    fun buildingChipsAndRoomCardsUseActiveLocationRules() {
        fun render(building: String, number: String, rules: List<ClassroomReplacementRule> = emptyList()): ByteArray {
            val room = TeachingRoom(Campus.Canton, building, number)
            val state = EmptyRoomsState(schedules = listOf(RoomSchedule(room, emptyList())), week = 12, loading = false)
            return ImageComposeScene(400, 700) {
                CompositionLocalProvider(LocalClassroomReplacements provides ClassroomReplacements(rules)) {
                    MaterialTheme { RoomBrowser(state, date, query, rememberLazyGridState(), {}, {}) {} }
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
    }
}
