package com.chow.pomegranate.service.electricity

import androidx.compose.runtime.Composable
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.StringResource
import kotlin.io.encoding.Base64
import kotlin.uuid.Uuid

/** A TLS connection with platform certificate and host verification. */
interface MeterMailConnection {
    fun readLine(): String?
    fun writeLine(line: String): Boolean
    fun close()
}

internal interface MeterDevice {
    suspend fun isSystemDark(): Boolean
    fun schedule(delayMillis: Long?)
    suspend fun notify(id: String, title: String, message: String): Boolean
    fun connect(host: String, port: Int): MeterMailConnection?
}

internal expect fun meterDevice(): MeterDevice

internal typealias PermissionRequest = (result: (Boolean) -> Unit) -> Unit

internal class MeterAccess(
    val notificationsEnabled: Boolean?,
    val requestNotifications: PermissionRequest,
    val requestNetwork: PermissionRequest = { it(true) },
    val channelBlocked: Boolean = false,
    val shouldExplainNotifications: (() -> Boolean)? = null,
    val openNotificationSettings: (() -> Unit)? = null,
    val backgroundRefreshAvailable: Boolean = true,
    val notificationUnavailable: StringResource? = null,
    val showNotificationSettingsMenu: Boolean = false,
    // Completed foreground checks, including a return from Settings without granting access.
    val notificationCheck: Int = 0,
    val notificationSettingsRequired: () -> Boolean = { false },
)

@Composable
internal expect fun rememberMeterAccess(demo: Boolean): MeterAccess?

@Serializable
internal data class MeterAccount(
    val id: String = Uuid.random().toString(),
    val sender: String = "",
    val host: String = "",
    val port: String = "465",
    val secret: String = "",
) {
    fun validHost(allowEmptyHost: Boolean) =
        (allowEmptyHost && host.isEmpty()) || host.matches(Regex("""[A-Za-z0-9][A-Za-z0-9.-]*[.][a-zA-Z]{2,}"""))

    fun validServer(allowEmptyHost: Boolean = false) =
        validHost(allowEmptyHost) && port.toIntOrNull() in 1..65535 &&
            sender == sender.trim() && isElectricityEmailValid(sender)

    override fun toString() = "MeterAccount(redacted)"
}

internal fun MeterOptions.validMail() = !accountId.isNullOrBlank() && recipients.isNotEmpty() &&
    recipients.all { it.address == it.address.trim() && isElectricityEmailValid(it.address) } &&
    recipients.distinctBy { it.address.lowercase() }.size == recipients.size &&
    recipients.distinctBy { it.id }.size == recipients.size

// 使用隐式 TLS。确认邮件在全部地址被服务器接受后才提交正文。
internal fun sendMeterMail(
    device: MeterDevice,
    account: MeterAccount,
    recipients: List<MeterRecipient>,
    mail: MeterMail,
) {
    require(recipients.isNotEmpty() && recipients.all { isElectricityEmailValid(it.address) })
    smtpSession(device, account, recipients, mail)
}

internal fun verifyMeterAccount(device: MeterDevice, account: MeterAccount) {
    smtpSession(device, account, emptyList(), null)
}

private fun smtpSession(
    device: MeterDevice, account: MeterAccount, recipients: List<MeterRecipient>, mail: MeterMail?,
) {
    require(account.validServer() && account.secret.isNotBlank())
    val connection = checkNotNull(device.connect(account.host, account.port.toInt()))
    fun encode(text: String) = Base64.encode(text.encodeToByteArray())
    fun write(value: String) = check(connection.writeLine(value))
    fun expectReply(vararg accepted: String) {
        repeat(64) {
            val line = checkNotNull(connection.readLine())
            check(line.take(3) in accepted)
            if (line.getOrNull(3) != '-') return
        }
        error("Too many SMTP reply lines")
    }
    try {
        expectReply("220")
        write("EHLO localhost")
        expectReply("250")
        write("AUTH LOGIN")
        expectReply("334")
        write(encode(account.sender))
        expectReply("334")
        write(encode(account.secret))
        expectReply("235")
        if (mail == null) return
        write("MAIL FROM:<${account.sender}>")
        expectReply("250")
        for (recipient in recipients) {
            write("RCPT TO:<${recipient.address}>")
            expectReply("250", "251")
        }
        write("DATA")
        expectReply("354")
        write("From: ${account.sender}")
        write("To: " + (recipients.singleOrNull()?.address ?: "undisclosed-recipients:;"))
        write("Subject: =?UTF-8?B?${encode(mail.subject)}?=")
        write("MIME-Version: 1.0")
        val boundary = "pomegranate-${Uuid.random()}"
        write("Content-Type: multipart/alternative; boundary=\"$boundary\"")
        write("")
        fun part(type: String, content: String) {
            write("--$boundary")
            write("Content-Type: $type; charset=UTF-8")
            write("Content-Transfer-Encoding: base64")
            write("")
            encode(content).chunked(76).forEach(::write)
        }
        part("text/plain", mail.text)
        part("text/html", mail.html)
        write("--$boundary--")
        write(".")
        expectReply("250")
    } finally {
        try {
            // 邮件已由服务器确认。关闭连接时的失败不应触发重复投递。
            connection.writeLine("QUIT")
        } catch (_: Exception) {
            // The server may already have closed the connection.
        } finally {
            connection.close()
        }
    }
}
