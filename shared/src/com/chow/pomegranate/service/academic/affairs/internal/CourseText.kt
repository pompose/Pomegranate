package com.chow.pomegranate.service.academic.affairs.internal

import io.ktor.client.call.body
import io.ktor.client.statement.HttpResponse
import io.ktor.http.isSuccess
import kotlin.text.CharacterCodingException

/** 先验证 UTF-8。旧页面可能返回 GBK，混入个别坏字节时保留其余可读内容。 */
internal suspend fun HttpResponse.courseText(): String {
    check(status.isSuccess()) { "HTTP ${status.value}" }
    val bytes = body<ByteArray>()
    return try {
        bytes.decodeToString(throwOnInvalidSequence = true)
    } catch (_: CharacterCodingException) {
        bytes.decodeGb18030() ?: bytes.decodeToString()
    }.removePrefix("\uFEFF")
}

internal expect fun ByteArray.decodeGb18030(): String?
