package com.chow.pomegranate.ui.screen.electricity

import com.chow.pomegranate.service.electricity.MeterAccount
import com.chow.pomegranate.service.electricity.MeterOptions
import com.chow.pomegranate.service.electricity.MeterRecipient
import com.chow.pomegranate.service.electricity.validMail
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class MeterMailDraftTest {
    @Test
    fun selfIsTheOnlyDefaultRecipientAndServerSelectionIsExact() {
        val initial = MeterAccount()
        for (domain in listOf("qq.com", "163.com", "126.com", "gmail.com")) {
            val account = initial.changeSender("user@" + domain.uppercase())
            val options = MeterOptions().selectAccount(account, null)
            assertEquals("smtp.$domain", account.host)
            assertEquals("465", account.port)
            assertEquals(account.sender, options.recipients.single().address)
            assertEquals(account.id, options.accountId)
            assertTrue(options.validMail())
        }
        assertEquals("", smtpHostFor("user@qq.com.example.com"))
        assertEquals("", smtpHostFor("user@school.edu.cn"))
    }

    @Test
    fun confirmationIsOnlyNeededWhenTheSenderOrTheRecipientListChanges() {
        val sender = MeterAccount(sender = "first@example.com")
        val self = MeterOptions().selectAccount(sender, null)
        val friend = MeterRecipient("friend@example.com")
        val both = self.copy(recipients = self.recipients + friend)
        assertTrue(self.needsMailConfirmation(null))
        assertTrue(self.needsMailConfirmation(self.copy(email = false)))
        assertTrue(both.needsMailConfirmation(self))
        assertTrue(self.needsMailConfirmation(both))
        assertTrue(both.copy(accountId = "second").needsMailConfirmation(both))
        assertFalse(both.copy(email = false).needsMailConfirmation(both))
        assertFalse(both.copy(refreshTime = LocalTime(9, 0), daily = true).needsMailConfirmation(both))
        val timed = friend.copy(reportTime = LocalTime(19, 0))
        assertFalse(both.copy(recipients = listOf(timed) + self.recipients).needsMailConfirmation(both))
    }

    @Test
    fun duplicateAddressesAreMergedOnlyOnConfirmationAndKeepTheFirstCustomTime() {
        val account = MeterAccount(sender = "me@example.com")
        val initial = MeterOptions().selectAccount(account, null)
        val friend = MeterRecipient("friend@example.com")
        val original = initial.copy(recipients = initial.recipients + friend)
        val draft = original.copy(recipients = original.recipients + listOf(
            MeterRecipient(" ME@EXAMPLE.COM "),
            MeterRecipient("FRIEND@example.com", LocalTime(13, 0)),
            MeterRecipient(" friend@example.com ", LocalTime(20, 15)),
        )).mailDraft(account.sender)
        val merged = draft.confirmedOptions()
        assertEquals(5, draft.options.recipients.size)
        assertEquals(initial.recipients + friend.copy(reportTime = LocalTime(13, 0)), merged.recipients)
        assertTrue(merged.validMail())
        assertFalse(merged.needsMailConfirmation(original))
        assertEquals(2, merged.channels().size)
    }

    @Test
    fun duplicateFilteringDoesNotAcceptInvalidOrMissingRecipients() {
        val account = MeterAccount(sender = "me@example.com")
        val draft = MeterOptions().selectAccount(account, null).mailDraft(account.sender).sendToSelf(false)
        assertFalse(draft.confirmedOptions().validMail())
        val invalid = draft.options.copy(recipients = listOf(MeterRecipient("bad"), MeterRecipient("BAD")))
        assertFalse(invalid.mailDraft(account.sender).confirmedOptions().validMail())
    }

    @Test
    fun changingTheSenderResetsCredentialsAndKeepsIndividualTimes() {
        val self = MeterRecipient("me@qq.com", LocalTime(12, 30))
        val friend = MeterRecipient("friend@example.com", LocalTime(20, 0))
        val previous = MeterAccount(sender = self.address, host = "smtp.qq.com", secret = "test")
        val initial = MeterOptions(accountId = previous.id, recipients = listOf(self, friend))
        val changed = previous.changeSender("new@163.com")
        assertEquals("smtp.163.com", changed.host)
        assertEquals("", changed.secret)
        val next = MeterAccount(sender = changed.sender, host = changed.host)
        val draft = initial.selectAccount(next, previous).mailDraft(next.sender)
        assertEquals(listOf(self.copy(address = next.sender), friend), draft.options.recipients)
        val others = draft.sendToSelf(false)
        assertEquals(listOf(friend), others.options.recipients)
        assertEquals(listOf(friend), others.options.selectAccount(previous, next).recipients)
        val existing = MeterAccount(sender = friend.address)
        assertEquals(listOf(friend), initial.selectAccount(existing, previous).recipients)
    }
}
