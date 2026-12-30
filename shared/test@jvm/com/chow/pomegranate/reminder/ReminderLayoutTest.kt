package com.chow.pomegranate.reminder

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.service.electricity.MeterAccess
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.utils.toCampusInstant
import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class ReminderLayoutTest {
    @Test
    fun permissionsFollowOnlyTheRequestedSwitchAndNeverEnableAnAlarmOnDenial() {
        for (ios in listOf(false, true)) {
            var notifications by mutableStateOf(false)
            var authorized by mutableStateOf(false)
            var canRequestAlarm by mutableStateOf(ios)
            var settings by mutableStateOf(ReminderSettings())
            var owner by mutableStateOf(LocalAccount("one"))
            var checks by mutableStateOf(0)
            var requiresSettings = false
            var open = 0
            var requested = 0
            var alarms = 0
            var writes = 0
            ImageComposeScene(390, 740, density = Density(1f)) {
                ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                    val access = ReminderAccess(
                        MeterAccess(notifications, {
                            requested++
                            notifications = requested > 1 && !ios
                            it(notifications)
                        }, openNotificationSettings = { open++ }, notificationCheck = checks,
                            notificationSettingsRequired = { requiresSettings }),
                        exactSettings = if (!ios && !authorized) ({ alarms++ }) else null,
                        requestAlarm = if (canRequestAlarm && !authorized) ({
                            alarms++; canRequestAlarm = false; it(false)
                        }) else null,
                        alarmSettings = if (ios && !authorized) ({ alarms++ }) else null,
                    )
                    ReminderContent(
                        ReminderPlan(owner, settings), access, false, false,
                        onEnabled = { error("class switch changed") }, onMinutes = {}, onExamMinutes = {}, onBack = {},
                        onExams = { writes++; settings = settings.copy(exams = it) },
                        onAlarm = { error("class alarm changed") },
                        onExamAlarm = { writes++; settings = settings.copy(examAlarm = it) },
                    )
                }
            }.use { scene ->
                var time = 0L
                fun render() {
                    repeat(4) {
                        scene.render(time).close()
                        time += 100_000_000L
                    }
                }
                fun tap(x: Float, y: Float) {
                    scene.sendPointerEvent(PointerEventType.Press, Offset(x, y), type = PointerType.Touch)
                    scene.sendPointerEvent(PointerEventType.Release, Offset(x, y), type = PointerType.Touch)
                    render()
                }
                render()
                assertEquals(ReminderSettings(), settings)
                assertEquals(false, settings.active)
                assertEquals(false, settings.wantsAlarm)
                assertEquals(0, requested)
                assertEquals(0, alarms)
                notifications = true
                checks++
                render()
                assertEquals(0, writes)
                notifications = false
                render()
                tap(190f, 188f)
                assertEquals(1, requested)
                assertEquals(0, writes)
                requiresSettings = true
                tap(190f, 188f)
                assertEquals(1, open)
                assertEquals(1, requested)
                checks++
                render()
                // Returning without granting access ends this attempt.
                notifications = true
                checks++
                render()
                assertEquals(0, writes)
                notifications = false
                requiresSettings = ios
                render()
                tap(190f, 188f)
                if (ios) {
                    assertEquals(2, open)
                    notifications = true
                    checks++
                }
                render()
                assertEquals(ReminderSettings(exams = true), settings)
                assertEquals(0, alarms)
                // The requested reminder opens after authorization, with no second tap on its header.
                render()
                tap(155f, 245f)
                assertEquals(1, alarms)
                assertEquals(false, settings.examAlarm)
                assertEquals(1, writes)
                if (ios) tap(155f, 245f)
                authorized = true
                checks++
                render()
                assertEquals(ReminderSettings(exams = true, examAlarm = true), settings)
                assertEquals(2, writes)
                tap(60f, 245f)
                assertEquals(false, settings.examAlarm)
                authorized = false
                render()
                tap(155f, 245f)
                assertEquals(if (ios) 3 else 2, alarms)
                owner = LocalAccount("two")
                authorized = true
                render()
                assertEquals(false, settings.examAlarm)
                assertEquals(3, writes)

                if (!ios) {
                    // The card restores system permissions without changing the enabled exam's mode.
                    authorized = false
                    notifications = false
                    render()
                    tap(310f, 272f)
                    assertEquals(2, open)
                    assertEquals(2, alarms)
                    notifications = true
                    checks++
                    render()
                    tap(310f, 272f)
                    assertEquals(3, alarms)
                    authorized = true
                    checks++
                    render()
                    assertEquals(ReminderSettings(exams = true), settings)
                    assertEquals(3, writes)
                }
            }
        }
    }

    @Test
    fun turningOnTheSwitchOpensOnlyThatReminderWhenPermissionIsAlreadyGranted() {
        val initial = ReminderSettings(exams = true)
        var settings by mutableStateOf(initial)
        ImageComposeScene(390, 740, density = Density(1f)) {
            ProvideAppLanguage(AppLanguage.SimplifiedChinese) {
                ReminderContent(
                    ReminderPlan(LocalAccount("one"), settings),
                    ReminderAccess(MeterAccess(true, { error("Already granted") })), false, false,
                    onEnabled = { settings = settings.copy(enabled = it) },
                    onMinutes = { settings = settings.copy(minutes = it) },
                    onBack = {}, onExams = { settings = settings.copy(exams = it) },
                    onAlarm = {}, onExamAlarm = {}, onExamMinutes = { error("Exam details should be closed") },
                )
            }
        }.use { scene ->
            var time = 0L
            fun settle() {
                repeat(12) {
                    scene.render(time).close()
                    time += 80_000_000L
                }
            }
            fun tap(x: Float, y: Float) {
                val point = Offset(x, y)
                scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                settle()
            }
            settle()
            tap(332f, 112f)
            tap(58f, 248f)
            assertEquals(initial.copy(enabled = true, minutes = 10), settings)
            tap(332f, 112f)
            assertEquals(initial.copy(minutes = 10), settings)
            tap(332f, 112f)
            tap(200f, 248f)
            assertEquals(initial.copy(enabled = true, minutes = 30), settings)
        }
    }

    @Test
    fun reminderSwitchAndBackWorkOnPhoneAndWideScreens() {
        for ((width, lang) in listOf(
            390 to AppLanguage.SimplifiedChinese,
            400 to AppLanguage.SimplifiedChinese,
            322 to AppLanguage.English,
            320 to AppLanguage.English,
            360 to AppLanguage.TraditionalChinese,
            402 to AppLanguage.SimplifiedChinese,
            780 to AppLanguage.English,
            960 to AppLanguage.English,
            1050 to AppLanguage.TraditionalChinese,
        )) {
            var enabled: Boolean? = null
            var exams: Boolean? = null
            var back = 0
            var openedSettings = false
            var alarm: Boolean? = null
            var examAlarm: Boolean? = null
            var minutes: Int? = null
            var examMinutes: Int? = null
            val start = LocalDateTime(2099, 10, 12, 8, 0).toCampusInstant().toEpochMilliseconds()
            val alert = ClassAlert(start, start - 900_000, "08:00  数据结构与算法分析", "博学楼 302")
            val demo = width == 390
            val settings = ReminderSettings(
                true, minutes = if (width == 320) 1440 else 15, alarm = width == 360 || width == 402,
                exams = demo || width == 320 || width == 400 || width == 1050, examAlarm = demo, examMinutes = 30,
            )
            val plan = ReminderPlan(LocalAccount("test", isDemo = demo), settings, listOf(alert))
            val access = ReminderAccess(
                MeterAccess(width != 320 && width != 960, {}, openNotificationSettings = { openedSettings = true }),
                exactSettings = if (width in listOf(322, 360, 400, 780)) ({ openedSettings = true }) else null,
                alarmSettings = if (width == 402) ({ openedSettings = true }) else null,
            )
            val height = if (width == 780) 360 else 740
            ImageComposeScene(width, height, density = Density(1f, if (width <= 360) 1.4f else 1f)) {
                ProvideAppLanguage(lang) {
                    MaterialTheme(colorScheme = if (width > 720) darkColorScheme() else lightColorScheme()) {
                        ReminderContent(
                            plan, access, false, false, { enabled = it }, { minutes = it }, { back++ },
                            onExamMinutes = { examMinutes = it },
                            onExams = { exams = it }, onAlarm = if (width >= 960) null else ({ alarm = it }),
                            onExamAlarm = if (width >= 960) null else ({ examAlarm = it }),
                        )
                    }
                }
            }.use { scene ->
                var time = 0L
                fun advance(frames: Int, name: String? = null) {
                    repeat(frames) { index ->
                        time += 16_000_000L
                        scene.render(time).use { image ->
                            if (index == frames - 1 && name != null) {
                                System.getenv("POM_REMINDER_SCREENSHOTS")?.let { directory ->
                                    java.io.File(directory, "pom-reminder-$width-$name.png")
                                        .writeBytes(checkNotNull(image.encodeToData()).use { it.bytes })
                                }
                            }
                        }
                    }
                }
                fun tap(point: Offset) {
                    scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Touch)
                    scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Touch)
                }
                advance(3, "initial")
                if (width == 400 || width == 780) {
                    // Both reminders start collapsed even when they are already enabled.
                    tap(if (width == 400) Offset(320f, 280f) else Offset(650f, 266f))
                    assertEquals(true, openedSettings, "settings visible before expansion $width")
                    openedSettings = false
                }
                tap(Offset(140f, 118f))
                advance(5, "opening")
                advance(55, "class")
                if (demo || width == 400) {
                    tap(Offset(152f, 328f))
                    advance(60, "both")
                }
                if (width == 360 || width == 400 || width == 780) {
                    if (width == 780) {
                        tap(Offset(160f, 110f))
                        advance(60)
                    }
                    tap(when (width) {
                        360 -> Offset(268f, 466f)
                        400 -> Offset(320f, 544f)
                        else -> Offset(650f, 266f)
                    })
                    assertEquals(true, openedSettings, "exact alarm settings $width")
                    assertEquals(null, enabled)
                    assertEquals(null, exams)
                    assertEquals(null, alarm)
                    assertEquals(null, examAlarm)
                }
                if (demo) {
                    tap(Offset(58f, 248f))
                    assertEquals(10, minutes)
                    assertEquals(null, examMinutes)
                    tap(Offset(133f, 464f))
                    assertEquals(15, examMinutes)
                    assertEquals(10, minutes)
                    tap(Offset(155f, 169f))
                    assertEquals(true, alarm)
                    assertEquals(null, examAlarm)
                    tap(Offset(60f, 384f))
                    assertEquals(false, examAlarm)
                    tap(Offset(152f, 328f))
                    advance(60)
                    tap(Offset(152f, 111f))
                    advance(5, "closing")
                    tap(Offset(152f, 111f))
                    advance(60)
                    tap(Offset(200f, 248f))
                    assertEquals(30, minutes)
                    tap(Offset(152f, 111f))
                    advance(60, "collapsed")
                    assertEquals(null, exams)
                    assertEquals(null, enabled)
                    tap(Offset(333f, 207f))
                    assertEquals(false, exams)
                }
                val switchY = if (width <= 322) 161f else 118f
                tap(Offset(width / 2f + minOf(width, 720) / 2f - 58f, switchY))
                assertEquals(false, enabled, "switch $width")
                tap(Offset(26f, 32f))
                assertEquals(1, back, "back $width")
            }
        }
    }
}
