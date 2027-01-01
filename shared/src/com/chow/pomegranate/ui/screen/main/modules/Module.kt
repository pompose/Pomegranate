package com.chow.pomegranate.ui.screen.main.modules

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.twotone.Assignment
import androidx.compose.material.icons.automirrored.twotone.MenuBook
import androidx.compose.material.icons.automirrored.twotone.TrendingUp
import androidx.compose.material.icons.twotone.Badge
import androidx.compose.material.icons.twotone.CalendarMonth
import androidx.compose.material.icons.twotone.Campaign
import androidx.compose.material.icons.twotone.ContactPage
import androidx.compose.material.icons.twotone.ContactPhone
import androidx.compose.material.icons.twotone.DateRange
import androidx.compose.material.icons.twotone.Description
import androidx.compose.material.icons.twotone.DoorFront
import androidx.compose.material.icons.twotone.ElectricMeter
import androidx.compose.material.icons.twotone.Groups
import androidx.compose.material.icons.twotone.LocalLibrary
import androidx.compose.material.icons.twotone.Map
import androidx.compose.material.icons.twotone.NotificationsActive
import androidx.compose.material.icons.twotone.RocketLaunch
import androidx.compose.material.icons.twotone.School
import androidx.compose.material.icons.twotone.Security
import androidx.compose.material.icons.twotone.Verified
import androidx.compose.material.icons.twotone.VpnLock
import androidx.compose.material.icons.twotone.Warning
import androidx.compose.material.icons.twotone.Web
import androidx.compose.material.icons.twotone.Wifi
import androidx.compose.material.icons.twotone.WorkspacePremium
import androidx.compose.ui.graphics.vector.ImageVector
import com.chow.pomegranate.Res
import com.chow.pomegranate.academic_alert
import com.chow.pomegranate.academic_notice
import com.chow.pomegranate.academic_plan
import com.chow.pomegranate.academic_program
import com.chow.pomegranate.academic_progress
import com.chow.pomegranate.campus_calendar
import com.chow.pomegranate.campus_map
import com.chow.pomegranate.campus_network
import com.chow.pomegranate.campus_vpn
import com.chow.pomegranate.career_talks
import com.chow.pomegranate.cet
import com.chow.pomegranate.course_selection
import com.chow.pomegranate.course_timetable
import com.chow.pomegranate.electricity_query
import com.chow.pomegranate.emergency_contact
import com.chow.pomegranate.empty_rooms
import com.chow.pomegranate.exam_schedule
import com.chow.pomegranate.exemption
import com.chow.pomegranate.extracurricular
import com.chow.pomegranate.graduation_audit
import com.chow.pomegranate.library
import com.chow.pomegranate.module_short_academic_alert
import com.chow.pomegranate.module_short_academic_notice
import com.chow.pomegranate.module_short_academic_plan
import com.chow.pomegranate.module_short_academic_program
import com.chow.pomegranate.module_short_academic_progress
import com.chow.pomegranate.module_short_campus_calendar
import com.chow.pomegranate.module_short_campus_map
import com.chow.pomegranate.module_short_campus_network
import com.chow.pomegranate.module_short_career_talks
import com.chow.pomegranate.module_short_course_selection
import com.chow.pomegranate.module_short_course_timetable
import com.chow.pomegranate.module_short_emergency_contact
import com.chow.pomegranate.module_short_empty_rooms
import com.chow.pomegranate.module_short_exam_schedule
import com.chow.pomegranate.module_short_exemption
import com.chow.pomegranate.module_short_extracurricular
import com.chow.pomegranate.module_short_graduation_audit
import com.chow.pomegranate.module_short_teachers
import com.chow.pomegranate.module_short_useful_websites
import com.chow.pomegranate.otp
import com.chow.pomegranate.teachers
import com.chow.pomegranate.transcript
import com.chow.pomegranate.useful_websites
import org.jetbrains.compose.resources.StringResource

/**
 * 模块。
 *
 * @param label 标签
 * @param icon 图标
 * @param experimental 是否显示实验角标
 * @param compactLabel 模块页短标题，完整名称保留给读屏和功能页
 */
enum class Module(
    val label: StringResource,
    val icon: ImageVector,
    val experimental: Boolean = false,
    val compactLabel: StringResource = label,
) {
    /** OTP */
    OTP(
        label = Res.string.otp,
        icon = Icons.TwoTone.Security,
    ),

    /** 校园通讯录 */
    EmergencyContact(
        label = Res.string.emergency_contact,
        compactLabel = Res.string.module_short_emergency_contact,
        icon = Icons.TwoTone.ContactPhone,
    ),

    /** 教学通知 */
    AcademicNotice(
        label = Res.string.academic_notice,
        compactLabel = Res.string.module_short_academic_notice,
        icon = Icons.TwoTone.NotificationsActive,
    ),

    /** 常用网站 */
    UsefulWebsites(
        label = Res.string.useful_websites,
        compactLabel = Res.string.module_short_useful_websites,
        icon = Icons.TwoTone.Web,
    ),

    /** 校园地图 */
    CampusMap(
        label = Res.string.campus_map,
        compactLabel = Res.string.module_short_campus_map,
        icon = Icons.TwoTone.Map,
    ),

    Library(
        label = Res.string.library,
        icon = Icons.TwoTone.LocalLibrary,
    ),

    // Keep the existing module ID for saved shortcuts.
    CampusCard(
        label = Res.string.electricity_query,
        icon = Icons.TwoTone.ElectricMeter,
    ),

    /** 考试安排 */
    ExamSchedule(
        label = Res.string.exam_schedule,
        compactLabel = Res.string.module_short_exam_schedule,
        icon = Icons.TwoTone.ContactPage,
    ),

    /** CET */
    CET(
        label = Res.string.cet,
        icon = Icons.TwoTone.Verified,
    ),

    /** 课程成绩 */
    Transcript(
        label = Res.string.transcript,
        icon = Icons.AutoMirrored.TwoTone.Assignment,
    ),

    /** 选课系统 */
    CourseSelection(
        label = Res.string.course_selection,
        compactLabel = Res.string.module_short_course_selection,
        icon = Icons.TwoTone.School,
    ),

    /** 第二课堂 */
    Extracurricular(
        label = Res.string.extracurricular,
        compactLabel = Res.string.module_short_extracurricular,
        icon = Icons.TwoTone.Groups,
    ),

    /** 教师信息 */
    Teachers(
        label = Res.string.teachers,
        compactLabel = Res.string.module_short_teachers,
        icon = Icons.TwoTone.Badge,
    ),

    /** 校历 */
    CampusCalendar(
        label = Res.string.campus_calendar,
        compactLabel = Res.string.module_short_campus_calendar,
        icon = Icons.TwoTone.DateRange,
    ),

    /** 全校课表 */
    CourseTimetable(
        label = Res.string.course_timetable,
        compactLabel = Res.string.module_short_course_timetable,
        icon = Icons.TwoTone.CalendarMonth,
    ),

    /** 执行计划 */
    AcademicPlan(
        label = Res.string.academic_plan,
        compactLabel = Res.string.module_short_academic_plan,
        icon = Icons.TwoTone.RocketLaunch,
    ),

    /** 学业进度 */
    AcademicProgress(
        label = Res.string.academic_progress,
        compactLabel = Res.string.module_short_academic_progress,
        icon = Icons.AutoMirrored.TwoTone.TrendingUp,
    ),

    /** 毕业审核 */
    GraduationAudit(
        label = Res.string.graduation_audit,
        compactLabel = Res.string.module_short_graduation_audit,
        icon = Icons.TwoTone.WorkspacePremium,
    ),

    /** 学业预警 */
    AcademicAlert(
        label = Res.string.academic_alert,
        compactLabel = Res.string.module_short_academic_alert,
        icon = Icons.TwoTone.Warning,
    ),

    /** 免听申请 */
    Exemption(
        label = Res.string.exemption,
        compactLabel = Res.string.module_short_exemption,
        icon = Icons.TwoTone.Description,
    ),

    /** 培养方案 */
    AcademicProgram(
        label = Res.string.academic_program,
        compactLabel = Res.string.module_short_academic_program,
        icon = Icons.AutoMirrored.TwoTone.MenuBook,
    ),

    /** 宣讲会 */
    CareerTalks(
        label = Res.string.career_talks,
        compactLabel = Res.string.module_short_career_talks,
        icon = Icons.TwoTone.Campaign,
    ),

    /** 空教室 */
    EmptyRooms(
        label = Res.string.empty_rooms,
        compactLabel = Res.string.module_short_empty_rooms,
        icon = Icons.TwoTone.DoorFront,
    ),

    CampusVpn(
        label = Res.string.campus_vpn,
        icon = Icons.TwoTone.VpnLock,
        experimental = true,
    ),

    CampusNetwork(
        label = Res.string.campus_network,
        compactLabel = Res.string.module_short_campus_network,
        icon = Icons.TwoTone.Wifi,
    ),
}
