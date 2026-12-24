package com.chow.pomegranate.service.electricity

import androidx.room3.Room
import com.chow.pomegranate.data.local.AppDatabase
import com.chow.pomegranate.data.local.UserEntity
import com.chow.pomegranate.repository.AcademicSnapshotRepository
import com.chow.pomegranate.repository.CampusCalendarPrefix
import com.chow.pomegranate.repository.CampusCalendarRepository
import com.chow.pomegranate.repository.MeterCalendarRepository
import com.chow.pomegranate.service.foundation.Semester
import com.chow.pomegranate.session.LocalAccount
import com.chow.pomegranate.data.local.openDatabase
import com.chow.pomegranate.repository.AppPreferenceRepository
import com.chow.pomegranate.repository.MeterAlertRepository
import com.chow.pomegranate.utils.toCampusInstant
import kotlinx.coroutines.flow.first
import com.chow.pomegranate.session.SecureStore
import com.chow.pomegranate.ui.theme.ThemeMode
import java.nio.file.Files
import kotlin.io.encoding.Base64
import kotlin.io.path.deleteIfExists
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.atTime
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus
import com.chow.pomegranate.data.local.PreferenceKeys

class MeterAlertsTest {
    private val account = MeterAccount(sender = "sender@example.com", host = "smtp.example.com", secret = "test-secret")
    private val options = MeterOptions(
        room = "14607", system = true, email = true, daily = true, weekly = true, monthly = true,
        accountId = account.id, recipients = listOf(MeterRecipient("room@example.com")),
    )

    private val day = LocalDate(2026, 5, 13)
    private fun at(hour: Int, minute: Int = 0) = day.atTime(hour, minute).toCampusInstant()

    private fun records(end: LocalDate = LocalDate(2026, 5, 12)) = List(65) { offset ->
        ElectricityRecord(end.minus(offset, DateTimeUnit.DAY), "16.32", (400.0 - offset * 2.60).toString(), "500", "10:00")
    }

    @Test
    fun reportsCoverPreviousCalendarPeriods() {
        val dates = reportPeriods(options, LocalDate(2024, 3, 1))
        assertEquals(listOf("2024-02-29", "2024-02-19", "2024-02-01"), dates.map { it.start.toString() })
        assertEquals(listOf("2024-02-29", "2024-02-25", "2024-02-29"), dates.map { it.end.toString() })
        val january = reportPeriods(options, LocalDate(2024, 1, 1))
        assertEquals("2023-12-25", january[1].start.toString())
        assertEquals("2023-12-01", january[2].start.toString())
        val reports = reportPeriods(options, LocalDate(2026, 5, 13))
        val rows = records()
        val daily = checkNotNull(reports.first().message(rows))
        assertEquals("昨天用电 2.60 度。", daily.notificationText)
        assertEquals("2026-05-12 用电 2.60 度。", daily.text)
        assertNull(reports.first().message(rows.drop(1)))
        assertTrue(reports[1].message(rows)!!.notificationText.contains("7 天"))
    }

    @Test
    fun confirmationAndCombinedMailContainPlainTextAndHtmlAlternatives() = runTest {
        withAlerts { alerts, fake ->
            fun alternatives(subject: String): List<String> {
                val encoded = fake.lines.single { it.startsWith("Subject: ") }
                    .removePrefix("Subject: =?UTF-8?B?").removeSuffix("?=")
                assertEquals(subject, Base64.decode(encoded).decodeToString())
                val header = fake.lines.single { it.startsWith("Content-Type: multipart/alternative;") }
                val boundary = "--" + header.substringAfter('"').substringBefore('"')
                val starts = fake.lines.indices.filter { fake.lines[it] == boundary }
                assertEquals(2, starts.size)
                val end = fake.lines.indexOf("$boundary--")
                assertEquals(".", fake.lines[end + 1])
                return (starts + end).zipWithNext().mapIndexed { index, (start, stop) ->
                    val type = if (index == 0) "plain" else "html"
                    assertEquals("Content-Type: text/$type; charset=UTF-8", fake.lines[start + 1])
                    assertEquals("Content-Transfer-Encoding: base64", fake.lines[start + 2])
                    assertEquals("", fake.lines[start + 3])
                    val lines = fake.lines.subList(start + 4, stop)
                    assertTrue(lines.all { it.length in 1..76 })
                    Base64.decode(lines.joinToString("")).decodeToString()
                }
            }
            fake.systemDark = true
            fake.preferences.set(PreferenceKeys.THEME_MODE, ThemeMode.Light.ordinal.toString())
            fake.preferences.set(PreferenceKeys.PRIMARY_COLOR, "ff007650")
            alerts.save(options)
            val (plain, html) = alternatives("宿舍（14-607）用电订阅确认")
            val light = MeterMailColors("007650", dark = false)
            assertTrue(html.contains("color:${light.primary}"))
            assertTrue(html.contains("bgcolor=\"${light.card}\""))
            assertTrue(plain.contains(options.roomLabel))
            assertTrue(html.contains("用电提醒已开启"))
            assertTrue(html.contains("日报、周报、月报"))
            assertTrue(html.contains("低于 20 度"))
            fake.lines.clear()
            fake.preferences.set(PreferenceKeys.THEME_MODE, ThemeMode.Auto.ordinal.toString())
            fake.preferences.set(PreferenceKeys.PRIMARY_COLOR, "ffae305c")
            alerts.refresh(at(12))
            val (summary, cards) = alternatives("宿舍（14-607）用电提醒")
            val dark = MeterMailColors("#ae305c", dark = true)
            assertTrue(cards.contains("color:${dark.primary}"))
            assertTrue(cards.contains("bgcolor=\"${dark.card}\""))
            assertTrue(cards.contains("bgcolor=\"${dark.errorContainer}\""))
            assertFalse(cards.contains(light.primary))
            for (content in listOf(summary, cards)) {
                assertTrue(content.contains(options.roomLabel))
                assertTrue(content.contains("16.32"))
                assertTrue(content.indexOf("宿舍电量不足") in 0 until content.indexOf("宿舍用电日报"))
                assertTrue(content.contains("宿舍用电周报"))
                assertTrue(content.contains("宿舍用电月报"))
                assertFalse(content.contains(account.secret))
            }
            assertTrue(cards.contains("每日用电"))
        }
    }

    @Test
    fun standaloneWarningEscapesReadingsAndKeepsItsSubject() {
        val latest = records().first().copy(time = "10:00 <img> & \"x\"")
        val colors = MeterMailColors(null, dark = false)
        val mail = options.reminderMail(listOf(MeterLowBalance(latest, "20")), colors)
        assertEquals("宿舍（14-607）电量不足", mail.subject)
        assertTrue(mail.html.contains("bgcolor=\"${colors.errorContainer}\""))
        assertTrue(mail.html.contains("color:${colors.onErrorContainer}"))
        assertTrue(mail.html.contains("color:${colors.error}\">已低于"))
        assertTrue(mail.html.contains("10:00 &lt;img&gt; &amp; &quot;x&quot;"))
        assertFalse(mail.html.contains("<img>"))
        assertTrue(mail.text.contains(latest.readingAt))
    }

    @Test
    fun reportSubjectsKeepTheRoomNumberAndColorsOnlyAffectHtml() {
        val dorm = options.copy(room = "29504")
        val first = MeterMailColors(null, dark = false)
        val green = MeterMailColors("ff007650", dark = false)
        val fallback = MeterMailColors("invalid", dark = false)
        assertEquals(first.primary, fallback.primary)
        assertTrue(first.primary != green.primary)
        assertEquals("宿舍（6-005）用电订阅确认", options.copy(room = "06005").confirmationMail(first).subject)
        for (period in reportPeriods(dorm, day)) {
            val messages = listOf(checkNotNull(period.message(records())))
            val original = dorm.reminderMail(messages, first)
            val updated = dorm.reminderMail(messages, green)
            assertEquals("宿舍（29-504）用电${period.name}", updated.subject)
            assertEquals(original.text, updated.text)
            assertTrue(updated.html.contains("color:${green.primary}"))
            assertTrue(updated.html.contains(dorm.roomLabel))
            if (period.id != "day") assertTrue(updated.html.contains("background:${green.primary}"))
        }
    }

    @Test
    fun invalidOrUnsafeSettingsNeverSend() {
        assertFalse(options.copy(threshold = "-1").valid())
        assertFalse(options.copy(recipients = listOf(MeterRecipient("other@example.com\r\nDATA"))).valid())
        assertFalse(account.copy(port = "0").validServer())
        assertFalse(options.copy(room = "9101").valid())
        assertFalse(options.copy(low = false, daily = false, weekly = false, monthly = false).valid())
        assertTrue(options.copy(email = false, accountId = null).valid())
        assertFalse(account.toString().contains(account.secret))
        assertFalse(options.copy(accountId = null).valid())
    }

    @Test
    fun confirmationIsSentOnceAndFailedChangesDoNotReplaceTheSavedSettings() = runTest {
        withAlerts { alerts, fake ->
            assertTrue(alerts.save(options))
            assertEquals(1, fake.mailCount)
            assertEquals(options, alerts.load().subscriptions.getValue(options.room))
            assertFalse(alerts.save(options.copy(weekly = false, threshold = "7")))
            assertEquals(1, fake.mailCount)
            fake.fail = true
            val changed = options.copy(recipients = listOf(MeterRecipient("changed@example.com")))
            assertFailsWith<MeterConfirmationFailed> { alerts.save(changed) }
            assertEquals(options.recipients, alerts.load().subscriptions.getValue(options.room).recipients)
            fake.fail = false
            assertTrue(alerts.save(changed))
            assertEquals(2, fake.mailCount)
            alerts.save(options.copy(email = false))
            assertTrue(alerts.load().accounts.single().secret.isEmpty())
            assertNull(alerts.load().subscriptions.getValue(options.room).accountId)
            alerts.save(MeterOptions(room = options.room))
            assertFalse(fake.scheduled)
            assertTrue(alerts.load().subscriptions.isEmpty())
        }
    }

    @Test
    fun failedEmailRetriesIndependentlyAndLowBalanceRearmsAfterRecovery() = runTest {
        withAlerts { alerts, fake ->
            val rows = records()
            val due = reportPeriods(options, LocalDate(2026, 5, 13)).take(1)
            val sent = mutableMapOf<String, String>()
            suspend fun deliver(balance: String) = alerts.deliver(
                options, listOf(rows.first().copy(remaining = balance), rows[1]), due, LocalTime(12, 0), sent, account,
            )
            fake.fail = true
            assertEquals(MeterOutcome.MailFailed, deliver("9").outcome)
            assertEquals(listOf("day", "low"), fake.notifications)
            fake.fail = false
            deliver("7")
            deliver("6")
            assertEquals(2, fake.notifications.size)
            assertEquals(1, fake.mailCount)
            deliver("20")
            deliver("0")
            assertEquals(listOf("day", "low", "low"), fake.notifications)
            assertEquals(2, fake.mailCount)
        }
    }

    @Test
    fun refreshDeliversOnlyOncePerChannelAndSkipsDemoAndInactiveRooms() = runTest {
        withAlerts { alerts, fake ->
            alerts.refresh(at(12))
            assertEquals(0, fake.queries)
            alerts.save(options)
            fake.preferences.set(PreferenceKeys.DEMO_MODE, "true")
            alerts.refresh(at(12))
            assertEquals(0, fake.queries)
            assertFailsWith<IllegalStateException> { alerts.save(options.copy(room = "14608")) }
            fake.preferences.set(PreferenceKeys.DEMO_MODE, "false")
            alerts.refresh(at(12))
            alerts.refresh(at(12))
            assertEquals(listOf("day", "week", "month", "low"), fake.notifications)
            assertEquals(2, fake.mailCount)
            assertTrue(fake.lines.contains("RCPT TO:<room@example.com>"))
            assertTrue(fake.lines.contains("MAIL FROM:<sender@example.com>"))
            alerts.save(options.copy(system = false, recipients = listOf(MeterRecipient("new@example.com"))))
            alerts.refresh(at(12))
            assertEquals(4, fake.mailCount)
            assertEquals(4, fake.notifications.size)
            alerts.save(MeterOptions(room = options.room))
            alerts.refresh(at(12))
            assertEquals(2, fake.queries)
        }
    }

    @Test
    fun aSystemOnlySubscriptionDoesNotConnectToMail() = runTest {
        withAlerts { alerts, fake ->
            alerts.save(options.copy(email = false, threshold = "16", daily = false, monthly = false))
            alerts.refresh(at(12))
            assertEquals(listOf("week"), fake.notifications)
            assertEquals(0, fake.mailCount)
            assertTrue(fake.lines.isEmpty())
        }
    }

    @Test
    fun reportsReuseReadingsAndDoNotDelayLowBalance() = runTest {
        withAlerts { alerts, fake ->
            val config = options.copy(reportTime = LocalTime(18, 30))
            assertTrue(alerts.save(config))
            assertEquals(config, alerts.load().subscriptions.getValue(options.room))
            assertEquals(1, fake.mailCount)
            alerts.refresh(at(10, 4), background = true)
            assertEquals(1.minutes.inWholeMilliseconds, fake.delay)
            assertEquals(0, fake.queries)

            alerts.refresh(at(10, 5), background = true)
            assertEquals((8.hours + 25.minutes).inWholeMilliseconds, fake.delay)
            assertEquals(listOf("low"), fake.notifications)
            assertEquals(2, fake.mailCount)
            fake.offline = true
            assertFalse(alerts.save(config.copy(reportTime = LocalTime(19, 0))))
            alerts.refresh(at(18, 30))
            assertEquals(2, fake.mailCount)
            alerts.refresh(at(19))
            alerts.refresh(at(20))
            assertEquals(listOf("low", "day", "week", "month"), fake.notifications)
            assertEquals(3, fake.mailCount)
            assertEquals(1, fake.queries)
            assertFalse(alerts.save(config.copy(reportTime = LocalTime(19, 10))))
            assertEquals(3, fake.mailCount)
        }
    }

    @Test
    fun retryWaitsAnHourAndUsesTheCacheWhenOnlyMailFailed() = runTest {
        withAlerts { alerts, fake ->
            alerts.save(options.copy(reportTime = LocalTime(9, 0)))
            fake.offline = true
            assertEquals(1.hours.inWholeMilliseconds, alerts.refresh(at(13)))
            alerts.refresh(at(13, 59))
            assertEquals(1, fake.queries)
            fake.offline = false
            fake.fail = true
            alerts.refresh(at(14))
            assertEquals(2, fake.queries)
            assertEquals(listOf("day", "week", "month", "low"), fake.notifications)
            fake.fail = false
            fake.offline = true
            alerts.refresh(at(15))
            assertEquals(2, fake.queries)
            assertEquals(2, fake.mailCount)
            assertEquals(4, fake.notifications.size)
        }
    }

    @Test
    fun aLateReadingMustNotTriggerLowAlertsOrReportsForYesterday() = runTest {
        withAlerts { alerts, fake ->
            alerts.save(options.copy(reportTime = LocalTime(9, 0)))
            fake.stale = true
            assertEquals(10.minutes.inWholeMilliseconds, alerts.refresh(at(10, 5)))
            assertEquals(15.minutes.inWholeMilliseconds, alerts.refresh(at(10, 15)))
            assertEquals(2, fake.queries)
            assertTrue(fake.notifications.isEmpty())
            assertEquals(1, fake.mailCount)
            fake.stale = false
            alerts.refresh(at(10, 30))
            assertEquals(3, fake.queries)
            assertEquals(listOf("day", "week", "month", "low"), fake.notifications)
            assertEquals(2, fake.mailCount)
        }
    }

    @Test
    fun retriesStopOnceTodaysReadingArrives() = runTest {
        withAlerts { alerts, fake ->
            alerts.save(options.copy(reportTime = LocalTime(10, 10)))
            fake.stale = true
            assertEquals(10.minutes.inWholeMilliseconds, alerts.refresh(at(10, 5)))
            fake.stale = false
            alerts.refresh(at(10, 10))
            assertTrue(fake.notifications.isEmpty())
            alerts.refresh(at(10, 15))
            alerts.refresh(at(10, 30))
            assertEquals(2, fake.queries)
            assertEquals(listOf("day", "week", "month", "low"), fake.notifications)
        }
    }

    @Test
    fun automaticRefreshTimesAreBasedOnCampusTime() {
        assertEquals(at(10, 5), nextMeterRefresh(at(9)))
        assertEquals(at(10, 15), nextMeterRefresh(at(10, 5), missingReading = true))
        assertEquals(at(10, 30), nextMeterRefresh(at(10, 23), missingReading = true))
        assertEquals(at(10, 5) + 24.hours, nextMeterRefresh(at(10, 5)))
        assertEquals(at(11, 5), nextMeterRefresh(at(10, 30), missingReading = true))
        assertEquals(at(10, 5) + 24.hours, nextMeterRefresh(at(11, 5), missingReading = true))
        val late = LocalTime(23, 45)
        assertEquals(at(23, 55), nextMeterRefresh(at(23, 45), late, missingReading = true))
        assertEquals(at(23, 45) + 24.hours, nextMeterRefresh(at(23, 55), late, missingReading = true))
    }

    @Test
    fun eachRoomUsesItsOwnCheckTimeAndRetriesBeforeSendingOverdueReports() = runTest {
        withAlerts { alerts, fake ->
            val first = options.copy(refreshTime = LocalTime(8, 20), reportTime = LocalTime(8, 0))
            val second = options.copy(room = "14608", refreshTime = LocalTime(11, 0))
            alerts.save(first)
            alerts.save(second)
            fake.stale = true
            assertEquals(20.minutes.inWholeMilliseconds, alerts.refresh(at(8)))
            assertTrue(fake.queried.isEmpty())
            assertEquals(10.minutes.inWholeMilliseconds, alerts.refresh(at(8, 20)))
            assertEquals(15.minutes.inWholeMilliseconds, alerts.refresh(at(8, 30)))
            assertEquals(35.minutes.inWholeMilliseconds, alerts.refresh(at(8, 45)))
            assertEquals(2, fake.mailCount)
            assertTrue(fake.notifications.isEmpty())
            fake.stale = false
            assertEquals(100.minutes.inWholeMilliseconds, alerts.refresh(at(9, 20)))
            assertEquals(List(4) { first.room }, fake.queried)
            assertEquals(3, fake.mailCount)
            assertEquals(4, fake.notifications.size)
            alerts.save(second.copy(refreshTime = LocalTime(12, 10)))
            assertEquals(70.minutes.inWholeMilliseconds, alerts.refresh(at(11)))
            assertEquals(4, fake.queries)
            alerts.refresh(at(12, 10))
            assertEquals(second.room, fake.queried.last())
            assertEquals(4, fake.mailCount)
            assertEquals(8, fake.notifications.size)
        }
    }

    @Test
    fun oneMailboxCanReceiveItsOwnConfirmationAndAlerts() = runTest {
        withAlerts { alerts, fake ->
            val config = options.copy(recipients = listOf(MeterRecipient(account.sender)))
            assertTrue(alerts.save(config))
            assertEquals(1, fake.mailCount)
            alerts.refresh(at(12))
            assertEquals(2, fake.mailCount)
            assertEquals(2, fake.lines.count { it == "RCPT TO:<sender@example.com>" })
            assertEquals(2, fake.lines.count { it == "MAIL FROM:<sender@example.com>" })
        }
    }

    @Test
    fun eachRecipientHasASeparateTimeButReceivesLowAlertsImmediately() = runTest {
        withAlerts { alerts, fake ->
            val friend = MeterRecipient("friend@example.com", reportTime = LocalTime(20, 45))
            val config = options.copy(recipients = options.recipients + friend, reportTime = LocalTime(13, 0))
            assertFalse(config.copy(recipients = emptyList()).valid())
            assertFalse(config.copy(recipients = config.recipients + MeterRecipient("FRIEND@example.com")).valid())
            assertTrue(alerts.save(config))
            assertEquals(config, alerts.load().subscriptions.getValue(options.room))
            assertTrue("To: undisclosed-recipients:;" in fake.lines)
            assertEquals(1, fake.mailCount)
            fake.lines.clear()
            assertEquals(2.hours.inWholeMilliseconds, alerts.refresh(at(11)))
            assertEquals(listOf("low"), fake.notifications)
            assertEquals(listOf("To: room@example.com", "To: friend@example.com"), fake.lines.filter { it.startsWith("To: ") })
            assertEquals(3, fake.mailCount)
            fake.offline = true
            assertEquals((7.hours + 45.minutes).inWholeMilliseconds, alerts.refresh(at(13)))
            assertEquals(4, fake.mailCount)
            assertEquals("To: room@example.com", fake.lines.last { it.startsWith("To: ") })
            alerts.refresh(at(20, 44))
            assertEquals(4, fake.mailCount)
            alerts.refresh(at(20, 45))
            assertEquals("To: friend@example.com", fake.lines.last { it.startsWith("To: ") })
            assertEquals(5, fake.mailCount)
            assertEquals(1, fake.queries)
            assertEquals(4, fake.notifications.size)
        }
    }

    @Test
    fun addingAndRetryingARecipientDoesNotResendToEveryone() = runTest {
        withAlerts { alerts, fake ->
            alerts.save(options)
            alerts.refresh(at(11))
            fake.lines.clear()
            val friend = MeterRecipient("friend@example.com")
            val expanded = options.copy(recipients = options.recipients + friend)
            assertTrue(alerts.save(expanded))
            assertEquals(listOf("RCPT TO:<friend@example.com>"), fake.lines.filter { it.startsWith("RCPT TO:") })
            fake.reject = friend.address
            alerts.refresh(at(12))
            assertEquals(3, fake.mailCount)
            fake.reject = null
            alerts.refresh(at(13))
            assertEquals(4, fake.mailCount)
            assertFalse(fake.lines.any { it.contains("room@example.com") })
            assertFalse(alerts.save(expanded.copy(recipients = listOf(friend.copy(reportTime = LocalTime(15, 20))))))
            assertEquals(4, fake.mailCount)
        }
    }

    @Test
    fun oneSenderServesTwoRoomsWithIndependentSchedulesAndProgress() = runTest {
        withAlerts { alerts, fake ->
            val first = options.copy(monthly = false, weekly = false, reportTime = LocalTime(12, 0))
            val second = first.copy(room = "14608", threshold = "10", reportTime = LocalTime(18, 0))
            assertTrue(alerts.save(first))
            assertTrue(alerts.save(second))
            assertEquals(2, alerts.load().roomsUsing(account.id).size)
            assertEquals(2, fake.mailCount)
            assertEquals(1.hours.inWholeMilliseconds, alerts.refresh(at(11)))
            assertEquals(listOf("14607.low"), fake.notificationIds)
            assertEquals(3, fake.mailCount)
            assertEquals(6.hours.inWholeMilliseconds, alerts.refresh(at(12)))
            assertEquals(4, fake.mailCount)
            assertFailsWith<MeterAccountInUse> { alerts.removeAccount(account.id) }
            alerts.save(MeterOptions(room = first.room))
            assertTrue(fake.scheduled)
            assertEquals(mapOf(second.room to second), alerts.load().subscriptions)
            assertNull(fake.preferences.get(meterStatusKey(first.room)))
            assertTrue(fake.preferences.get(meterStatusKey(second.room)) != null)
            alerts.refresh(at(18))
            alerts.refresh(at(18))
            assertEquals(listOf("14607.low", "14607.day", "14608.day"), fake.notificationIds)
            assertEquals(5, fake.mailCount)
            assertEquals(listOf(first.room, second.room), fake.queried)
            alerts.save(MeterOptions(room = second.room))
            assertFalse(fake.scheduled)
            alerts.removeAccount(account.id)
            assertEquals(MeterConfig(), alerts.load())
        }
    }

    @Test
    fun accountChangesAreVerifiedAndDoNotAlterUnrelatedSubscriptions() = runTest {
        withAlerts { alerts, fake ->
            val second = MeterAccount(sender = "other@example.com", host = account.host, secret = "other-secret")
            alerts.saveAccount(second)
            assertFailsWith<MeterAccountDuplicate> { alerts.saveAccount(second.copy(sender = account.sender.uppercase())) }
            assertTrue(fake.lines.none { it.startsWith("MAIL FROM") })
            alerts.save(options)
            assertFailsWith<MeterAccountInUse> { alerts.saveAccount(account.copy(sender = "edited@example.com")) }
            fake.fail = true
            assertFailsWith<MeterLoginFailed> { alerts.saveAccount(account.copy(host = "new.example.com")) }
            assertEquals(account.copy(secret = ""), alerts.load().account(account.id))
            fake.fail = false
            val otherRoom = options.copy(room = "14608")
            alerts.save(otherRoom)
            assertTrue(alerts.save(options.copy(accountId = second.id)))
            assertEquals(listOf(otherRoom), alerts.load().roomsUsing(account.id))
            assertEquals("MAIL FROM:<other@example.com>", fake.lines.last { it.startsWith("MAIL FROM") })
            assertFailsWith<IllegalStateException> { alerts.save(options.copy(accountId = "missing")) }
            fake.brokenRoom = options.room
            alerts.refresh(at(11))
            assertEquals(listOf("14608.day", "14608.week", "14608.month", "14608.low"), fake.notificationIds)
            assertEquals("MAIL FROM:<sender@example.com>", fake.lines.last { it.startsWith("MAIL FROM") })
            fake.brokenRoom = null
            alerts.refresh(at(12))
            assertEquals(8, fake.notificationIds.size)
            assertEquals("MAIL FROM:<other@example.com>", fake.lines.last { it.startsWith("MAIL FROM") })
        }
    }

    @Test
    fun demoAccountsAreIsolatedAndSecretsNeverReachAccountPickers() = runTest {
        withAlerts { alerts, fake ->
            alerts.save(options)
            val repository = MeterAlertRepository(fake.preferences, fake.store, fake.calendar)
            val demo = repository.observe(demo = true).first()
            assertEquals(2, demo.accounts.size)
            assertTrue(demo.accounts.none { it.sender == account.sender })
            assertTrue(demo.subscriptions.isEmpty())
            val real = repository.observe(demo = false).first()
            assertEquals(listOf(account.copy(secret = "")), real.accounts)
            assertEquals(mapOf(options.room to options), real.subscriptions)
            fake.preferences.set(PreferenceKeys.DEMO_MODE, "true")
            assertFailsWith<IllegalStateException> { alerts.saveAccount(account) }
            assertFailsWith<IllegalStateException> { alerts.removeAccount(account.id) }
            assertEquals(real, alerts.load())
        }
    }

    @Test
    fun demoChangesSurviveReopeningWithoutSchedulingTasksOrSendingMessages() = runTest {
        withAlerts { alerts, fake ->
            fake.preferences.set(PreferenceKeys.DEMO_MODE, "true")
            fun repository() = MeterAlertRepository(fake.preferences, fake.store, fake.calendar)
            suspend fun saved() = repository().observe(demo = true).first()
            val custom = account.copy(host = "mail.example.com", port = "8465")
            repository().saveAccount(custom, demo = true)
            assertEquals(custom.copy(secret = ""), saved().account(account.id))
            val addressOnly = account.copy(sender = "new@example.com", host = "", secret = "")
            assertFalse(addressOnly.validServer())
            repository().saveAccount(addressOnly, demo = true)
            assertEquals(addressOnly, saved().account(account.id))
            assertFailsWith<IllegalArgumentException> {
                repository().saveAccount(addressOnly.copy(port = "0"), demo = true)
            }
            repository().saveAccount(account, demo = true)
            assertFailsWith<MeterAccountDuplicate> {
                repository().saveAccount(account.copy(id = "second"), demo = true)
            }
            val subscription = options.copy(refreshTime = LocalTime(11, 32))
            assertFalse(repository().save(subscription, demo = true))
            assertEquals(subscription, saved().subscriptions[options.room])
            assertFailsWith<MeterAccountInUse> { repository().removeAccount(account.id, demo = true) }
            repository().save(MeterOptions(room = options.room), demo = true)
            repository().removeAccount(account.id, demo = true)
            assertNull(saved().account(account.id))
            assertTrue(saved().subscriptions.isEmpty())
            assertFalse(fake.scheduled)
            assertTrue(fake.lines.isEmpty())
            assertNull(fake.preferences.get(METER_ACTIVE))
            assertTrue(alerts.load().subscriptions.isEmpty())
            assertEquals(1, alerts.load().accounts.size)
        }
    }

    @Test
    fun winterBreakSwitchAppliesToEveryRoomAndLeavesTermHolidaysAndWeekendsActive() = runTest {
        withAlerts { alerts, fake ->
            val repository = MeterAlertRepository(fake.preferences, fake.store, fake.calendar)
            val winterBreak = LocalDate(2027, 1, 25)
            val autumn = Semester.at(LocalDate(2026, 10, 1))
            fake.database.userDao().save(UserEntity("one", isActive = true))
            fake.saveCalendar(autumn, LocalDate(2026, 9, 1), LocalDate(2027, 1, 15))
            fake.saveCalendar(autumn.next(), LocalDate(2027, 2, 22), LocalDate(2027, 7, 11))
            val now = winterBreak.atTime(12, 0).toCampusInstant()
            assertTrue(repository.holidayUpdates(demo = false).first())
            assertFalse(fake.calendar.paused(winterBreak))
            alerts.save(options.copy(email = false))
            alerts.save(options.copy(room = "14608", email = false, refreshTime = LocalTime(9, 0)))
            alerts.setHolidayUpdates(false)
            assertTrue(repository.holidayUpdates(demo = true).first())
            assertFalse(repository.holidayUpdates(demo = false).first())
            assertTrue(fake.calendar.paused(winterBreak))
            assertTrue(fake.calendar.paused(LocalDate(2027, 1, 16)))
            assertFalse(fake.calendar.paused(LocalDate(2026, 10, 1)))
            assertFalse(fake.calendar.paused(LocalDate(2026, 10, 10)))
            assertFalse(fake.calendar.paused(LocalDate(2026, 10, 11)))
            assertEquals(21.hours.inWholeMilliseconds, alerts.refresh(now, background = true))
            assertEquals(21.hours.inWholeMilliseconds, fake.delay)
            assertTrue(fake.queried.isEmpty())
            assertTrue(fake.notificationIds.isEmpty())
            alerts.setHolidayUpdates(true)
            alerts.refresh(now)
            assertEquals(listOf("14607", "14608"), fake.queried)
            assertTrue(fake.notificationIds.isNotEmpty())
        }
    }

    @Test
    fun campusBreakRequiresAdjacentSavedTermsFromTheActiveAccount() = runTest {
        withAlerts { alerts, fake ->
            alerts.setHolidayUpdates(false)
            fake.database.userDao().save(UserEntity("one", isActive = true))
            val breakDay = LocalDate(2026, 8, 4)
            val nextTerm = Semester.at(breakDay)
            val start = LocalDate(2026, 9, 1)
            val end = LocalDate(2026, 7, 12)
            fake.saveCalendar(nextTerm, start, LocalDate(2027, 1, 15))
            assertFalse(fake.calendar.paused(breakDay))
            fake.saveCalendar(nextTerm.previous(), LocalDate(2026, 3, 1), end)
            assertTrue(fake.calendar.paused(breakDay))
            assertTrue(fake.calendar.paused(LocalDate(2026, 7, 15)))
            assertFalse(fake.calendar.paused(start))
            assertFalse(fake.calendar.paused(end))
            fake.database.userDao().save(UserEntity("two"))
            fake.database.userDao().setActive("two")
            assertFalse(fake.calendar.paused(breakDay))
        }
    }

    private suspend fun FakeDevice.saveCalendar(term: Semester, from: LocalDate, to: LocalDate) {
        AcademicSnapshotRepository(database.academicSnapshotDao()).save(
            LocalAccount("one"), "$CampusCalendarPrefix$term", CampusCalendarRepository.Dates.serializer(),
            CampusCalendarRepository.Dates(from, to),
        )
    }

    private suspend fun withAlerts(block: suspend (MeterAlerts, FakeDevice) -> Unit) {
        val file = Files.createTempFile("meter-test", ".db")
        val database = Room.databaseBuilder<AppDatabase>(file.toString()).openDatabase()
        val secure = object : SecureStore {
            val values = mutableMapOf<String, String>()
            override fun get(key: String) = values[key]
            override fun put(key: String, value: String) { values[key] = value }
            override fun remove(key: String) { values.remove(key) }
        }
        try {
            val device = FakeDevice(database, secure)
            val alerts = MeterAlerts(device.preferences, secure, device, device.calendar) { room, from, to ->
                device.queried += room.code
                device.queries++
                check(!device.offline && room.code != device.brokenRoom)
                records(if (device.stale) to.minus(1, DateTimeUnit.DAY) else to).filter { it.date >= from }.reversed()
            }
            alerts.saveAccount(account)
            assertFalse(device.lines.any { it.startsWith("MAIL FROM") || it == "DATA" })
            device.lines.clear()
            block(alerts, device)
        } finally {
            database.close()
            file.deleteIfExists()
        }
    }

    private class FakeDevice(val database: AppDatabase, val store: SecureStore) : MeterDevice {
        val preferences = AppPreferenceRepository(database)
        val calendar = MeterCalendarRepository(database)
        var systemDark = false
        override suspend fun isSystemDark() = systemDark
        var queries = 0
        val lines = mutableListOf<String>()
        var mailCount = 0
        var reject: String? = null
        var fail = false
        var scheduled = false
        var brokenRoom: String? = null
        val queried = mutableListOf<String>()
        val notificationIds = mutableListOf<String>()
        val notifications get() = notificationIds.map { it.substringAfter('.') }
        var delay: Long? = null
        var offline = false
        var stale = false
        override fun schedule(delayMillis: Long?) {
            scheduled = delayMillis != null
            delay = delayMillis
        }

        override suspend fun notify(id: String, title: String, message: String): Boolean {
            notificationIds += id
            return true
        }

        override fun connect(host: String, port: Int): MeterMailConnection {
            val replies = ArrayDeque(listOf("220 hi", "250-AUTH LOGIN", "250 ok", "334 user", "334 pass",
                if (fail) "535 denied" else "235 ok", "250 ok"))
            return object : MeterMailConnection {
                override fun readLine() = replies.removeFirst()
                override fun writeLine(line: String): Boolean {
                    lines += line
                    when {
                        line.startsWith("RCPT TO:") -> replies.addLast(
                            if (line == "RCPT TO:<$reject>") "550 rejected" else "250 ok"
                        )
                        line == "DATA" -> replies.addLast("354 data")
                        line == "." -> {
                            mailCount++
                            replies.addLast("250 queued")
                        }
                    }
                    return true
                }
                override fun close() = Unit
            }
        }
    }
}
