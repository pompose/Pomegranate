package com.chow.pomegranate.ui.screen.main.modules

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import kotlin.test.Test
import kotlin.test.assertEquals

class ModulesLayoutTest {
    @Test
    fun sectionsContainEachModuleExactlyOnce() {
        assertEquals(Module.entries, moduleSections.flatten().sortedBy { it.ordinal })
    }

    @Test
    fun classicPreservesPunicaPositionsAndIncludesEveryModuleOnce() {
        assertEquals(Module.entries, classicModules2025.sortedBy { it.ordinal })
        assertEquals(Module.Transcript, classicModules2025[6])
        assertEquals(Module.OTP, classicModules2025[12])
        assertEquals(ModuleStyle.Classic2025, ModuleStyle.fromId("classic_2025"))
    }

    @Test
    fun classicHasTwoColumnsOnPhonesAndSixAt840Dp() {
        for (width in listOf(360, 840)) {
            val opened = mutableListOf<Module>()
            ImageComposeScene(width, 1000) {
                ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                    MaterialTheme { ModulesContent(ModuleStyle.Classic2025) { opened.add(it) } }
                }
            }.use { scene ->
                scene.render().close()
                val points = if (width == 360) {
                    listOf(Offset(64f, 260f), Offset(64f, 830f))
                } else {
                    listOf(Offset(64f, 150f), Offset(630f, 370f))
                }
                for (point in points) {
                    scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                    scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                }
                assertEquals(listOf(Module.Transcript, Module.EmptyRooms), opened, "width=$width")
            }
        }
    }

    @Test
    fun savedStylesHaveStableIdsAndFallbackToStickers() {
        assertEquals(ModuleStyle.Stickers, ModuleStyle.fromId(null))
        assertEquals(ModuleStyle.Stickers, ModuleStyle.fromId("grid"))
        for (style in ModuleStyle.entries) {
            assertEquals(style, ModuleStyle.fromId(style.id))
        }
    }

    @Test
    fun firstEntryOpensInEveryStyle() {
        for (style in ModuleStyle.entries) {
            for (width in listOf(380, 320)) {
                val narrow = width == 320
                val language = if (narrow) AppLanguage.English else AppLanguage.SimplifiedChinese
                val opened = mutableListOf<Module>()
                ImageComposeScene(width, 800) {
                    CompositionLocalProvider(LocalDensity provides Density(1f, if (narrow) 1.5f else 1f)) {
                        ProvideAppLanguage(language) {
                            MaterialTheme(colorScheme = if (narrow) darkColorScheme() else lightColorScheme()) {
                                ModulesContent(style) { opened.add(it) }
                            }
                        }
                    }
                }.use { scene ->
                    scene.render().close()
                    val point = Offset(80f, if (style == ModuleStyle.Cards) 95f else 50f)
                    scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                    scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                    val first = if (style == ModuleStyle.Classic2025) Module.EmergencyContact else Module.CareerTalks
                    assertEquals(listOf(first), opened, "$style at $width")
                }
            }
        }
    }

    @Test
    fun englishKeepsFourGridColumnsAndTwoIndexColumnsOnPhone() {
        for (style in ModuleStyle.entries) {
            val opened = mutableListOf<Module>()
            ImageComposeScene(366, 800) {
                ProvideAppLanguage(AppLanguage.English) {
                    MaterialTheme { ModulesContent(style) { opened.add(it) } }
                }
            }.use { scene ->
                scene.render().close()
                val point = Offset(310f, if (style == ModuleStyle.Cards) 85f else 50f)
                scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                val last = when (style) {
                    ModuleStyle.Index -> Module.Teachers
                    ModuleStyle.Classic2025 -> Module.AcademicNotice
                    else -> Module.EmergencyContact
                }
                assertEquals(listOf(last), opened, style.id)
            }
        }
    }

    @Test
    fun stickersKeepTheShortRowLeftAlignedAndTheLastRowWithinSixRows() {
        val opened = mutableListOf<Module>()
        ImageComposeScene(366, 800) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                MaterialTheme { ModulesContent(ModuleStyle.Stickers) { opened.add(it) } }
            }
        }.use { scene ->
            scene.render().close()
            for (point in listOf(Offset(40f, 310f), Offset(310f, 520f))) {
                scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
            }
            assertEquals(listOf(Module.AcademicAlert, Module.EmptyRooms), opened)
        }
    }

    @Test
    fun phoneAndDesktopKeepTheThreeSectionsInOrder() {
        for (width in listOf(380, 1000)) {
            val opened = mutableListOf<Module>()
            ImageComposeScene(width, 780) {
                ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                    MaterialTheme { ModulesContent(ModuleStyle.Cards) { opened.add(it) } }
                }
            }.use { scene ->
                scene.render().close()
                fun tap(x: Int, y: Int) {
                    val point = Offset(x.toFloat(), y.toFloat())
                    scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                    scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                }
                if (width == 380) {
                    tap(55, 80)
                    tap(55, 280)
                    tap(55, 480)
                    tap(145, 550)
                    assertEquals(
                        listOf(Module.CareerTalks, Module.AcademicProgram, Module.CampusCalendar, Module.Transcript),
                        opened,
                    )
                } else {
                    tap(135, 80)
                    tap(135, 204)
                    tap(135, 330)
                    assertEquals(listOf(Module.CareerTalks, Module.AcademicProgram, Module.CampusCalendar), opened)
                }
            }
        }
    }
}
