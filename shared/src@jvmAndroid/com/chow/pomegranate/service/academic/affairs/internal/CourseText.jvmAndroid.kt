package com.chow.pomegranate.service.academic.affairs.internal

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

internal actual fun ByteArray.decodeGb18030(): String? = try {
    Charset.forName("GB18030").newDecoder().decode(ByteBuffer.wrap(this)).toString()
} catch (_: CharacterCodingException) {
    null
}
