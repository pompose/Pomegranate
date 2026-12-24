package com.chow.pomegranate.utils

import kotlin.time.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.TransitionHandler
import kotlinx.datetime.toInstant

/** 校历、选课和定时提醒以学校所在地为准，不随设备时区变化。 */
internal val campusZone = TimeZoneContext.System.get("Asia/Shanghai")

internal fun LocalDateTime.toCampusInstant(): Instant =
    toInstant(campusZone, TransitionHandler.USE_OFFSET_BEFORE)
