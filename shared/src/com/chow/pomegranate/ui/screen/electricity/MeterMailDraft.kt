package com.chow.pomegranate.ui.screen.electricity

import com.chow.pomegranate.service.electricity.MeterAccount
import com.chow.pomegranate.service.electricity.MeterOptions
import com.chow.pomegranate.service.electricity.MeterRecipient

internal fun smtpHostFor(address: String): String = when (address.substringAfterLast('@', "").lowercase()) {
    "qq.com" -> "smtp.qq.com"
    "163.com" -> "smtp.163.com"
    "126.com" -> "smtp.126.com"
    "gmail.com" -> "smtp.gmail.com"
    else -> ""
}

internal fun MeterAccount.changeSender(input: String): MeterAccount {
    val address = input.trim()
    if (address == sender) return this
    return copy(sender = address, host = smtpHostFor(address), port = "465", secret = "")
}

internal fun MeterOptions.needsMailConfirmation(previous: MeterOptions?): Boolean {
    if (!email) return false
    if (previous?.email != true || accountId != previous.accountId) return true
    return recipients.map { it.address.lowercase() }.toSet() !=
        previous.recipients.map { it.address.lowercase() }.toSet()
}

// 仅替换“发给自己”的地址。新账号已在收件人中时沿用该收件人的时间。
internal fun MeterOptions.selectAccount(account: MeterAccount, previous: MeterAccount?): MeterOptions {
    val self = recipients.firstOrNull { it.address.equals(previous?.sender, ignoreCase = true) }
    val updated = when {
        recipients.isEmpty() -> listOf(MeterRecipient(account.sender))
        self == null || accountId == account.id -> recipients
        recipients.any { it.address.equals(account.sender, ignoreCase = true) } -> recipients - self
        else -> recipients.map { if (it == self) it.copy(address = account.sender) else it }
    }
    return copy(email = true, accountId = account.id, recipients = updated)
}

internal data class MeterMailDraft(
    val options: MeterOptions,
    val sender: String,
    val selfId: String?,
) {
    // 在确认时合并重复地址，保留首行的投递标识和首个自定义发送时间。
    fun confirmedOptions(): MeterOptions {
        val recipients = options.recipients.groupBy { it.address.trim().lowercase() }.values.map { group ->
            val first = group.firstOrNull { it.id == selfId } ?: group.first()
            first.copy(
                address = first.address.trim(),
                reportTime = first.reportTime ?: group.firstNotNullOfOrNull { it.reportTime },
            )
        }
        return options.copy(email = true, recipients = recipients)
    }

    fun sendToSelf(enabled: Boolean): MeterMailDraft {
        if (enabled == (selfId != null)) return this
        val others = options.recipients.filterNot { it.id == selfId }
        if (!enabled) return copy(options = options.copy(recipients = others), selfId = null)
        val self = others.firstOrNull { it.address.equals(sender, ignoreCase = true) }
            ?: MeterRecipient(sender)
        return copy(options = options.copy(recipients = listOf(self) + (others - self)), selfId = self.id)
    }
}

internal fun MeterOptions.mailDraft(sender: String): MeterMailDraft {
    val self = recipients.firstOrNull { it.address.equals(sender, ignoreCase = true) }
    val draft = MeterMailDraft(this, sender, self?.id)
    return if (recipients.isEmpty()) draft.sendToSelf(true) else draft
}
