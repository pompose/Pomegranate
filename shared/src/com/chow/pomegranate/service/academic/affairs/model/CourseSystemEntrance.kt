package com.chow.pomegranate.service.academic.affairs.model

import com.chow.pomegranate.i18n.AcademicStateException
import com.chow.pomegranate.service.foundation.Semester
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import org.jetbrains.compose.resources.StringResource

/**
 * 选课系统入口。
 *
 * @property id 系统 id，只有开放时间、尚无入口时为空
 * @property userId 用户
 * @property semester 学期
 * @property name 选课名称
 * @property startTime 开始时间
 * @property endTime 结束时间
 */
@Serializable
data class CourseSystemEntrance(
    val id: String,
    val userId: String,
    val semester: Semester,
    val name: String,
    val startTime: LocalDateTime,
    val endTime: LocalDateTime,
    // 入口可能带本次会话的额外参数，只在首次进入使用，不写入轮次缓存。
    @Transient val entryLink: String? = null,
)

/** 只有服务端明确拒绝批次时才回退到入口列表。 */
internal class CourseRoundUnavailable(
    resource: StringResource,
    message: String? = null,
    val nextRound: CourseSystemEntrance? = null,
) : AcademicStateException(resource, message)
