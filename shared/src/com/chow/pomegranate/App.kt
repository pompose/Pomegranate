package com.chow.pomegranate

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.MutableWindowInsets
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.runtime.result.rememberResultEventBusNavEntryDecorator
import androidx.navigation3.scene.DialogSceneStrategy
import androidx.navigation3.scene.NavigationBackHandler
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.rememberNavigationEventState
import androidx.navigation3.scene.rememberSceneState
import androidx.navigation3.ui.NavDisplay
import androidx.savedstate.serialization.SavedStateConfiguration
import com.chow.pomegranate.app_name
import com.chow.pomegranate.di.AppModule
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.AppLanguageSettings
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.repository.ClassroomReplacementRepository
import com.chow.pomegranate.repository.ClassroomReplacements
import com.chow.pomegranate.repository.DemoModeRepository
import com.chow.pomegranate.repository.NameReplacementTarget
import com.chow.pomegranate.repository.TimetableRepository
import com.chow.pomegranate.service.update.rememberUpdateInstaller
import com.chow.pomegranate.session.SessionManager
import com.chow.pomegranate.session.SessionState
import com.chow.pomegranate.ui.component.AdaptiveStudyDetailRoute
import com.chow.pomegranate.ui.component.AppSnackbarHost
import com.chow.pomegranate.ui.component.DemoModeBadge
import com.chow.pomegranate.ui.component.LocalAppCoroutineScope
import com.chow.pomegranate.ui.component.LocalClassroomReplacements
import com.chow.pomegranate.ui.component.LocalCourseNameReplacements
import com.chow.pomegranate.ui.component.LocalSnackbarHostState
import com.chow.pomegranate.ui.component.StudyDetailRoute
import com.chow.pomegranate.ui.navigation.AlertDialogSceneStrategy
import com.chow.pomegranate.ui.navigation.BottomSheetSceneStrategy
import com.chow.pomegranate.ui.navigation.DialogListDetailSceneStrategy
import com.chow.pomegranate.ui.navigation.FullWidthOverviewSceneStrategy
import com.chow.pomegranate.ui.navigation.LocalBackStack
import com.chow.pomegranate.ui.navigation.popDestination
import com.chow.pomegranate.ui.navigation.rememberStackEntries
import com.chow.pomegranate.ui.screen.account.AccountBatchDeleteRoute
import com.chow.pomegranate.ui.screen.account.AccountConfirmRoute
import com.chow.pomegranate.ui.screen.account.AccountNicknameRoute
import com.chow.pomegranate.ui.screen.account.AccountRoute
import com.chow.pomegranate.ui.screen.account.accountEntry
import com.chow.pomegranate.ui.screen.campusmap.CampusMapPanelRoute
import com.chow.pomegranate.ui.screen.campuscard.CampusCardRoute
import com.chow.pomegranate.ui.screen.campuscard.campusCardEntry
import com.chow.pomegranate.ui.screen.campusnetwork.CampusAccountRoute
import com.chow.pomegranate.ui.screen.campusnetwork.CampusNetworkInfoRoute
import com.chow.pomegranate.ui.screen.campusnetwork.CampusNetworkRoute
import com.chow.pomegranate.ui.screen.campusnetwork.ForgetCampusAccountRoute
import com.chow.pomegranate.ui.screen.campusnetwork.campusNetworkEntry
import com.chow.pomegranate.ui.screen.electricity.ElectricityInfoRoute
import com.chow.pomegranate.ui.screen.electricity.ElectricityOverlay
import com.chow.pomegranate.ui.screen.electricity.ElectricityRangeRoute
import com.chow.pomegranate.ui.screen.electricity.ElectricityRoomsRoute
import com.chow.pomegranate.ui.screen.electricity.ElectricityAddRoomRoute
import com.chow.pomegranate.ui.screen.electricity.ElectricityRemoveRoomRoute
import com.chow.pomegranate.ui.screen.electricity.MeterLimitRoute
import com.chow.pomegranate.ui.screen.electricity.MeterTimeRoute
import com.chow.pomegranate.ui.screen.electricity.MeterMailRoute
import com.chow.pomegranate.ui.screen.electricity.MeterConfirmMailRoute
import com.chow.pomegranate.ui.screen.electricity.ElectricityRoute
import com.chow.pomegranate.ui.screen.electricity.MeterPolling
import com.chow.pomegranate.ui.screen.electricity.MeterSubscriptionsRoute
import com.chow.pomegranate.ui.screen.electricity.MeterAccountsRoute
import com.chow.pomegranate.ui.screen.electricity.MeterAccountRoute
import com.chow.pomegranate.ui.screen.electricity.MeterRemoveAccountRoute
import com.chow.pomegranate.ui.screen.electricity.MeterSettingsRoute
import com.chow.pomegranate.ui.screen.electricity.MeterNotificationRoute
import com.chow.pomegranate.ui.screen.electricity.electricityEntry
import com.chow.pomegranate.ui.screen.campusmap.CampusMapRoute
import com.chow.pomegranate.ui.screen.campusmap.campusMapEntry
import com.chow.pomegranate.ui.screen.career.CareerTalkDetailRoute
import com.chow.pomegranate.ui.screen.career.CareerTalkImageRoute
import com.chow.pomegranate.ui.screen.career.CareerTalkRoute
import com.chow.pomegranate.ui.screen.career.careerTalkEntries
import com.chow.pomegranate.ui.screen.cet.CetNoteRoute
import com.chow.pomegranate.ui.screen.cet.CetRoute
import com.chow.pomegranate.ui.screen.cet.cetEntry
import com.chow.pomegranate.ui.screen.contact.ContactRoute
import com.chow.pomegranate.ui.screen.contact.contactEntry
import com.chow.pomegranate.ui.screen.exam.ExamDetailRoute
import com.chow.pomegranate.ui.screen.exam.ExamTimeRoute
import com.chow.pomegranate.ui.screen.exam.ExamDateRoute
import com.chow.pomegranate.ui.screen.exam.ExamManualListRoute
import com.chow.pomegranate.ui.screen.exam.ExamEditRoute
import com.chow.pomegranate.ui.screen.exam.ExamRemoveRoute
import com.chow.pomegranate.ui.screen.exam.ExamDataRoute
import com.chow.pomegranate.ui.screen.exam.ExamChoicesRoute
import com.chow.pomegranate.ui.screen.exam.ExamClassesRoute
import com.chow.pomegranate.ui.screen.exam.ExamDeleteRoute
import com.chow.pomegranate.ui.screen.exam.ExamOverlay
import com.chow.pomegranate.ui.screen.exam.ExamRoute
import com.chow.pomegranate.ui.screen.exam.examEntry
import com.chow.pomegranate.ui.screen.feature.AcademicAlertRoute
import com.chow.pomegranate.ui.screen.feature.AcademicPlanRoute
import com.chow.pomegranate.ui.screen.feature.AcademicProgramRoute
import com.chow.pomegranate.ui.screen.feature.AcademicProgramSearchRoute
import com.chow.pomegranate.ui.screen.feature.AcademicProgressRoute
import com.chow.pomegranate.ui.screen.feature.CampusCalendarRoute
import com.chow.pomegranate.ui.screen.feature.CourseBasketRoute
import com.chow.pomegranate.ui.screen.feature.CourseFiltersRoute
import com.chow.pomegranate.ui.screen.feature.CourseInstructionsRoute
import com.chow.pomegranate.ui.screen.feature.CourseGroupPickerRoute
import com.chow.pomegranate.ui.screen.feature.CourseGroupExcludeRoute
import com.chow.pomegranate.ui.screen.feature.CourseGroupRemoveRoute
import com.chow.pomegranate.ui.screen.feature.CourseRequestOrderRoute
import com.chow.pomegranate.ui.screen.feature.CourseOperationRoute
import com.chow.pomegranate.ui.screen.feature.CourseSelectionRoute
import com.chow.pomegranate.ui.screen.feature.CourseTimetableRoute
import com.chow.pomegranate.ui.screen.feature.EmptyRoomsRoute
import com.chow.pomegranate.ui.screen.feature.RoomDateRoute
import com.chow.pomegranate.ui.screen.feature.RoomFiltersRoute
import com.chow.pomegranate.ui.screen.feature.RoomImportRoute
import com.chow.pomegranate.ui.screen.feature.LocalRoomMenuAnchor
import com.chow.pomegranate.ui.screen.feature.RoomMenuAnchor
import com.chow.pomegranate.ui.screen.feature.RoomMenuSceneStrategy
import com.chow.pomegranate.ui.screen.feature.RoomOverlay
import com.chow.pomegranate.ui.screen.feature.RoomPickerRoute
import com.chow.pomegranate.ui.screen.feature.RoomSourceRoute
import com.chow.pomegranate.ui.screen.feature.RoomWeekRoute
import com.chow.pomegranate.ui.screen.feature.emptyRoomsEntries
import com.chow.pomegranate.ui.screen.feature.ExemptionDeleteRoute
import com.chow.pomegranate.ui.screen.feature.ExemptionRoute
import com.chow.pomegranate.ui.screen.feature.ExtracurricularRoute
import com.chow.pomegranate.ui.screen.feature.FeatureDetailRoute
import com.chow.pomegranate.ui.screen.feature.GraduationAuditRoute
import com.chow.pomegranate.ui.screen.feature.GraduationReportRoute
import com.chow.pomegranate.ui.screen.feature.MyEventsRoute
import com.chow.pomegranate.ui.screen.feature.SchoolSemesterRoute
import com.chow.pomegranate.ui.screen.feature.SchoolTimetableDataRoute
import com.chow.pomegranate.ui.screen.feature.AuditBatchRoute
import com.chow.pomegranate.ui.screen.feature.SchoolTimetableDeleteRoute
import com.chow.pomegranate.ui.screen.feature.SchoolTimetableFiltersRoute
import com.chow.pomegranate.ui.screen.feature.TeacherSearchRoute
import com.chow.pomegranate.ui.screen.feature.TeachersRoute
import com.chow.pomegranate.ui.screen.feature.academicFeatureEntries
import com.chow.pomegranate.ui.screen.feature.academicProgramEntry
import com.chow.pomegranate.ui.screen.login.ConnectionSettingsRoute
import com.chow.pomegranate.ui.screen.login.LoginErrorRoute
import com.chow.pomegranate.ui.screen.login.LoginRoute
import com.chow.pomegranate.ui.screen.login.PasswordUpdateRoute
import com.chow.pomegranate.ui.screen.login.ProfileLoginRoute
import com.chow.pomegranate.ui.screen.login.WebVpnLoginRoute
import com.chow.pomegranate.ui.screen.login.SecondClassLoginRoute
import com.chow.pomegranate.ui.screen.login.WebVpnOtpPickerRoute
import com.chow.pomegranate.ui.screen.login.loginEntry
import com.chow.pomegranate.ui.screen.main.MainRoute
import com.chow.pomegranate.ui.screen.main.modules.LocalModuleStyle
import com.chow.pomegranate.ui.screen.main.modules.ModuleStyleViewModel
import com.chow.pomegranate.ui.screen.main.mainEntry
import com.chow.pomegranate.ui.screen.main.me.AvatarActionsRoute
import com.chow.pomegranate.ui.screen.main.me.ThemeColorRoute
import com.chow.pomegranate.ui.screen.main.me.meDialogEntries
import com.chow.pomegranate.ui.screen.main.timetable.AuditCourseRemoveRoute
import com.chow.pomegranate.ui.screen.main.timetable.PersonalTimetableDeleteRoute
import com.chow.pomegranate.ui.screen.main.timetable.PersonalTimetableSemestersRoute
import com.chow.pomegranate.ui.screen.main.timetable.TimetableCourseRoute
import com.chow.pomegranate.ui.screen.main.timetable.TimetableDateRoute
import com.chow.pomegranate.ui.screen.main.timetable.TimetableEditRoute
import com.chow.pomegranate.ui.screen.main.timetable.TimetableImageRoute
import com.chow.pomegranate.ui.screen.main.timetable.TimetableNotesRoute
import com.chow.pomegranate.ui.screen.main.timetable.TimetableOptionsRoute
import com.chow.pomegranate.ui.screen.main.timetable.TimetableViewModel
import com.chow.pomegranate.ui.screen.main.timetable.LocalTimetableViewModel
import com.chow.pomegranate.ui.screen.main.timetable.TimetableWeekRoute
import com.chow.pomegranate.ui.screen.main.timetable.rememberTimetableCourseSceneStrategy
import com.chow.pomegranate.ui.screen.notice.NoticeDetailRoute
import com.chow.pomegranate.ui.screen.notice.NoticeRoute
import com.chow.pomegranate.ui.screen.notice.noticeDetailEntry
import com.chow.pomegranate.ui.screen.library.LibraryDetailRoute
import com.chow.pomegranate.ui.screen.library.LibraryRoute
import com.chow.pomegranate.ui.screen.library.libraryEntries
import com.chow.pomegranate.ui.screen.notice.noticeEntry
import com.chow.pomegranate.ui.screen.otp.OtpDeleteRoute
import com.chow.pomegranate.ui.screen.otp.OtpEditorRoute
import com.chow.pomegranate.ui.screen.main.modules.CampusVpnRoute
import com.chow.pomegranate.ui.screen.main.modules.CampusVpnRecordsHelpRoute
import com.chow.pomegranate.ui.screen.main.modules.CampusVpnRecordsRoute
import com.chow.pomegranate.ui.screen.main.modules.CampusRecoveryHost
import com.chow.pomegranate.ui.screen.main.modules.VpnFeedbackEffect
import com.chow.pomegranate.vpn.VpnState
import com.chow.pomegranate.vpn.VpnConnectionState
import com.chow.pomegranate.ui.screen.main.modules.CampusVpnAccountRoute
import com.chow.pomegranate.ui.screen.main.modules.campusVpnEntry
import com.chow.pomegranate.service.campusnetwork.DemoCampusNetworkSession
import com.chow.pomegranate.vpn.DemoVpnSession
import com.chow.pomegranate.ui.screen.otp.OtpRoute
import com.chow.pomegranate.ui.screen.otp.OtpScanRoute
import com.chow.pomegranate.ui.screen.otp.otpEntry
import com.chow.pomegranate.ui.screen.settings.AppUpdateRoute
import com.chow.pomegranate.ui.screen.settings.AppUpdateViewModel
import com.chow.pomegranate.ui.screen.settings.ClassroomBuiltinRulesRoute
import com.chow.pomegranate.ui.screen.settings.ClassroomRuleDeleteRoute
import com.chow.pomegranate.ui.screen.settings.ClassroomRuleEditorRoute
import com.chow.pomegranate.ui.screen.settings.ClassroomRulesRoute
import com.chow.pomegranate.ui.screen.settings.LocalAppUpdateViewModel
import com.chow.pomegranate.ui.screen.settings.LocalDesktopSettings
import com.chow.pomegranate.ui.screen.settings.McpVerificationRoute
import com.chow.pomegranate.ui.screen.settings.McpDialogRoute
import com.chow.pomegranate.ui.screen.settings.McpPermissionsRoute
import com.chow.pomegranate.ui.screen.settings.SettingsRoute
import com.chow.pomegranate.ui.screen.settings.UpdateDownloadIndicator
import com.chow.pomegranate.ui.screen.settings.VersionDetailsRoute
import com.chow.pomegranate.ui.screen.settings.VersionHistoryRoute
import com.chow.pomegranate.ui.screen.settings.WeekSettingRoute
import com.chow.pomegranate.reminder.ClassReminderRoute
import com.chow.pomegranate.reminder.ScheduleClassReminders
import com.chow.pomegranate.ui.screen.settings.settingsEntry
import com.chow.pomegranate.ui.screen.transcript.TranscriptDetailRoute
import com.chow.pomegranate.ui.screen.transcript.TranscriptGpaRoute
import com.chow.pomegranate.ui.screen.transcript.TranscriptGpaRulesRoute
import com.chow.pomegranate.ui.screen.transcript.TranscriptOverviewRoute
import com.chow.pomegranate.ui.screen.transcript.TranscriptRoute
import com.chow.pomegranate.ui.screen.transcript.transcriptEntry
import com.chow.pomegranate.ui.screen.websites.WebsitesRoute
import com.chow.pomegranate.ui.screen.websites.websitesEntry
import com.chow.pomegranate.ui.theme.PomegranateExpressiveTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.KoinApplication
import org.koin.compose.currentKoinScope
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.dsl.KoinAppDeclaration
import org.koin.dsl.koinConfiguration
import org.koin.plugin.module.dsl.modules

/** 序列化配置 */
internal val savedStateConfiguration by lazy(::createSavedStateConfiguration)

private fun createSavedStateConfiguration() = SavedStateConfiguration {
    serializersModule = SerializersModule {
        polymorphic(NavKey::class) {
            subclass(ThemeColorRoute::class)
            subclass(AvatarActionsRoute::class)
            subclass(MainRoute::class)
            subclass(SettingsRoute::class)
            subclass(McpDialogRoute::class)
            subclass(McpVerificationRoute::class)
            subclass(McpPermissionsRoute::class)
            subclass(ClassReminderRoute::class)
            subclass(AppUpdateRoute::class)
            subclass(VersionHistoryRoute::class)
            subclass(VersionDetailsRoute::class)
            subclass(WeekSettingRoute::class)
            subclass(ClassroomRulesRoute::class)
            subclass(ClassroomRuleEditorRoute::class)
            subclass(ClassroomRuleDeleteRoute::class)
            subclass(ClassroomBuiltinRulesRoute::class)
            subclass(SchoolSemesterRoute::class)
            subclass(SchoolTimetableDataRoute::class)
            subclass(SchoolTimetableDeleteRoute::class)
            subclass(PersonalTimetableSemestersRoute::class)
            subclass(PersonalTimetableDeleteRoute::class)
            subclass(AuditBatchRoute::class)
            subclass(AuditCourseRemoveRoute::class)
            subclass(TimetableImageRoute::class)
            subclass(TimetableNotesRoute::class)
            subclass(TimetableOptionsRoute::class)
            subclass(TimetableCourseRoute::class)
            subclass(TimetableEditRoute::class)
            subclass(TimetableWeekRoute::class)
            subclass(TimetableDateRoute::class)
            subclass(CourseFiltersRoute::class)
            subclass(SchoolTimetableFiltersRoute::class)
            subclass(TeacherSearchRoute::class)
            subclass(LoginRoute::class)
            subclass(ProfileLoginRoute::class)
            subclass(PasswordUpdateRoute::class)
            subclass(WebVpnLoginRoute::class)
            subclass(ConnectionSettingsRoute::class)
            subclass(LoginErrorRoute::class)
            subclass(SecondClassLoginRoute::class)
            subclass(WebVpnOtpPickerRoute::class)
            subclass(OtpRoute::class)
            subclass(CampusVpnRoute::class)
            subclass(CampusVpnRecordsRoute::class)
            subclass(CampusVpnRecordsHelpRoute::class)
            subclass(CampusVpnAccountRoute::class)
            subclass(ContactRoute::class)
            subclass(NoticeRoute::class)
            subclass(LibraryRoute::class)
            subclass(CampusCardRoute::class)
            subclass(ElectricityRoute::class)
            subclass(MeterSubscriptionsRoute::class)
            subclass(MeterAccountsRoute::class)
            subclass(MeterAccountRoute::class)
            subclass(MeterRemoveAccountRoute::class)
            subclass(MeterSettingsRoute::class)
            subclass(MeterNotificationRoute::class)
            subclass(ElectricityRoomsRoute::class)
            subclass(ElectricityInfoRoute::class)
            subclass(ElectricityAddRoomRoute::class)
            subclass(ElectricityRemoveRoomRoute::class)
            subclass(ElectricityRangeRoute::class)
            subclass(MeterLimitRoute::class)
            subclass(MeterTimeRoute::class)
            subclass(MeterMailRoute::class)
            subclass(MeterConfirmMailRoute::class)
            subclass(LibraryDetailRoute::class)
            subclass(CareerTalkRoute::class)
            subclass(CareerTalkDetailRoute::class)
            subclass(CareerTalkImageRoute::class)
            subclass(WebsitesRoute::class)
            subclass(CampusNetworkRoute::class)
            subclass(CampusNetworkInfoRoute::class)
            subclass(CampusAccountRoute::class)
            subclass(ForgetCampusAccountRoute::class)
            subclass(CampusMapRoute::class)
            subclass(CampusMapPanelRoute::class)
            subclass(ExamRoute::class)
            subclass(ExamDetailRoute::class)
            subclass(ExamTimeRoute::class)
            subclass(ExamDateRoute::class)
            subclass(ExamManualListRoute::class)
            subclass(ExamEditRoute::class)
            subclass(ExamRemoveRoute::class)
            subclass(ExamDataRoute::class)
            subclass(ExamChoicesRoute::class)
            subclass(ExamClassesRoute::class)
            subclass(ExamDeleteRoute::class)
            subclass(CetRoute::class)
            subclass(CetNoteRoute::class)
            subclass(TranscriptRoute::class)
            subclass(TranscriptDetailRoute::class)
            subclass(TranscriptGpaRoute::class)
            subclass(TranscriptGpaRulesRoute::class)
            subclass(TranscriptOverviewRoute::class)
            subclass(CourseSelectionRoute::class)
            subclass(CourseOperationRoute::class)
            subclass(CourseBasketRoute::class)
            subclass(CourseRequestOrderRoute::class)
            subclass(CourseGroupPickerRoute::class)
            subclass(CourseGroupExcludeRoute::class)
            subclass(CourseGroupRemoveRoute::class)
            subclass(CourseInstructionsRoute::class)
            subclass(ExtracurricularRoute::class)
            subclass(TeachersRoute::class)
            subclass(CourseTimetableRoute::class)
            subclass(EmptyRoomsRoute::class)
            subclass(RoomImportRoute::class)
            subclass(RoomSourceRoute::class)
            subclass(RoomFiltersRoute::class)
            subclass(RoomDateRoute::class)
            subclass(RoomPickerRoute::class)
            subclass(RoomWeekRoute::class)
            subclass(AcademicPlanRoute::class)
            subclass(AcademicProgressRoute::class)
            subclass(ExemptionRoute::class)
            subclass(ExemptionDeleteRoute::class)
            subclass(AcademicAlertRoute::class)
            subclass(GraduationAuditRoute::class)
            subclass(GraduationReportRoute::class)
            subclass(MyEventsRoute::class)
            subclass(CampusCalendarRoute::class)
            subclass(AcademicProgramRoute::class)
            subclass(AcademicProgramSearchRoute::class)
            subclass(StudyDetailRoute::class)
            subclass(AdaptiveStudyDetailRoute::class)
            subclass(FeatureDetailRoute::class)
            subclass(OtpDeleteRoute::class)
            subclass(OtpEditorRoute::class)
            subclass(OtpScanRoute::class)
            subclass(AccountBatchDeleteRoute::class)
            subclass(AccountConfirmRoute::class)
            subclass(AccountRoute::class)
            subclass(AccountNicknameRoute::class)
            subclass(NoticeDetailRoute::class)
        }
    }
}

internal val LocalVpnTray = staticCompositionLocalOf<@Composable (VpnConnectionState) -> Unit> { {} }

@OptIn(InternalSerializationApi::class, ExperimentalMaterial3AdaptiveApi::class, ExperimentalLayoutApi::class)
@Composable
@Preview
fun App(
    platformKoinConfiguration: KoinAppDeclaration? = null,
    onThemeResolved: ((background: Color, isDark: Boolean) -> Unit)? = null,
    onTitleResolved: ((String) -> Unit)? = null,
    onTodayChanged: ((TodaySchedule) -> Unit)? = null,
    todayNavigation: TodayNavigation? = null,
    onStartupReady: () -> Unit = {},
) {
    KoinApplication(
        configuration = koinConfiguration {
            platformKoinConfiguration?.invoke(this)
            modules(AppModule::class)
        },
    ) {
        LocalizedAppTheme(onThemeResolved, onTitleResolved, onStartupReady) {
            val moduleStyle = koinViewModel<ModuleStyleViewModel>().style.collectAsState().value
            val demoModeRepository = koinInject<DemoModeRepository>()
            val classroomRepository = koinInject<ClassroomReplacementRepository>()
            val classroomRules by classroomRepository.rules.collectAsState(initial = emptyList())
            val classrooms = remember(classroomRules) { ClassroomReplacements(classroomRules) }
            val courseNames = remember(classroomRules) {
                ClassroomReplacements(
                    classroomRules,
                    NameReplacementTarget.Course
                )
            }
            val demoEnabled by demoModeRepository.enabled.collectAsState()
            val scope = currentKoinScope()
            // 只等待决定首屏的本地偏好。课表依赖和路由在后台准备，不另设等待页。
            LaunchedEffect(scope) {
                withContext(Dispatchers.Default) {
                    demoModeRepository.isEnabled()
                    scope.get<TimetableRepository>()
                    savedStateConfiguration
                }
            }
            if (demoEnabled == null || moduleStyle == null) return@LocalizedAppTheme
            SideEffect(onStartupReady)

            val updateViewModel = koinViewModel<AppUpdateViewModel>()
            val updateInstaller = rememberUpdateInstaller()
            val isPreview = LocalInspectionMode.current
            LaunchedEffect(isPreview, updateInstaller) {
                if (!isPreview) updateViewModel.checkAtStartup(updateInstaller)
            }
            val snackbarHostState = remember { SnackbarHostState() }
            val mainNavigationInsets = remember { MutableWindowInsets() }
            val feedbackScope = rememberCoroutineScope()
            if (!isPreview) ScheduleClassReminders()
            if (!isPreview && demoEnabled == false) MeterPolling()
            if (!isPreview && onTodayChanged != null) PublishTodaySchedule(onTodayChanged)

            // 模式切换保留所在页面、滚动位置与主页选中项。
            val backStack = rememberNavBackStack(configuration = savedStateConfiguration, MainRoute)
            LaunchedEffect(todayNavigation?.pending) {
                if (todayNavigation?.pending == true) {
                    while (backStack.size > 1) backStack.removeLastOrNull()
                }
            }
            val imagePreviewActive = backStack.lastOrNull() is CareerTalkImageRoute
            val saveableEntryDecorator = rememberSaveableStateHolderNavEntryDecorator<NavKey>()

            // 切换数据作用域时保留 NavDisplay，避免重复注册页面的保存状态。
            val modeViewModels =
                rememberViewModelStoreProvider(key = "pomegranate-mode:$demoEnabled")
            // 课表和选项弹层共享同一份状态，按演示模式隔离，避免打开弹层时再次加载课表。
            val timetableOwner = rememberViewModelStoreOwner("main-timetable", modeViewModels, savedStateRegistryOwner = null)
            val demoVpn = if (demoEnabled == true) {
                val owner = rememberViewModelStoreOwner("demo-vpn", modeViewModels, savedStateRegistryOwner = null)
                viewModel(viewModelStoreOwner = owner) { DemoVpnSession() }
            } else null
            val demoCampusNetwork = if (demoEnabled == true) {
                val owner = rememberViewModelStoreOwner("demo-campus-network", modeViewModels, savedStateRegistryOwner = null)
                viewModel(viewModelStoreOwner = owner) { DemoCampusNetworkSession(demoModeRepository.demoDataOwner) }
            } else null
            LocalVpnTray.current(demoVpn?.connection ?: VpnState)
            val viewModelEntryDecorator =
                rememberViewModelStoreNavEntryDecorator<NavKey>(modeViewModels)
            // 弹窗场景必须排在非覆盖场景之前
            val timetableSceneStrategy = rememberTimetableCourseSceneStrategy()
            val dialogSceneStrategy = remember { DialogSceneStrategy<NavKey>() }
            val alertDialogSceneStrategy = remember { AlertDialogSceneStrategy<NavKey>() }
            // 列表-详情自适应：宽屏并排，窄屏单栏
            val listDetailSceneStrategy = rememberListDetailSceneStrategy<NavKey>()
            val bottomSheetSceneStrategy =
                remember(listDetailSceneStrategy) { BottomSheetSceneStrategy(listDetailSceneStrategy) }
            val dialogListDetailSceneStrategy = remember(listDetailSceneStrategy) {
                DialogListDetailSceneStrategy(listDetailSceneStrategy)
            }
            val overviewSceneStrategy = remember { FullWidthOverviewSceneStrategy<NavKey>() }

            // 会话管理器
            val sessionManager = koinInject<SessionManager>()
            val sessionState by sessionManager.state.collectAsState()

            // 登录过期提示
            val sessionExpiredMessage = stringResource(Res.string.session_expired)

            // 启动只恢复本地账号，在线功能按需登录
            LaunchedEffect(demoEnabled) {
                sessionManager.autoLogin()
            }

            // 离线页面继续显示已保存记录，登录入口由页面在需要时提供。
            LaunchedEffect(sessionState, demoEnabled) {
                val handlesLoginLocally = when (val destination = backStack.lastOrNull()) {
                    CourseSelectionRoute, is CourseRequestOrderRoute, is CourseGroupPickerRoute,
                    is CourseGroupExcludeRoute, is CourseGroupRemoveRoute -> true
                    MainRoute, ClassReminderRoute, AcademicAlertRoute, ExamRoute, is ExamDetailRoute, is ExamOverlay, TranscriptRoute,
                    ElectricityRoute, MeterSubscriptionsRoute, is MeterSettingsRoute, is ElectricityOverlay,
                    is TranscriptDetailRoute, is TranscriptGpaRoute, TranscriptGpaRulesRoute, is AdaptiveStudyDetailRoute,
                    AcademicProgramRoute, AcademicProgramSearchRoute, CampusCalendarRoute,
                    CourseTimetableRoute, EmptyRoomsRoute, is RoomOverlay, AcademicPlanRoute, AcademicProgressRoute, ExtracurricularRoute,
                    GraduationAuditRoute, ExemptionRoute, is ExemptionDeleteRoute,
                    SchoolTimetableDataRoute, is SchoolSemesterRoute,
                    is SchoolTimetableDeleteRoute, is PersonalTimetableSemestersRoute, is PersonalTimetableDeleteRoute,
                    is AuditBatchRoute, is AuditCourseRemoveRoute, is TimetableCourseRoute, is TimetableNotesRoute,
                    is TimetableOptionsRoute, is TimetableImageRoute, is TimetableWeekRoute, is TimetableDateRoute -> true
                    is StudyDetailRoute -> destination.schoolTimetable != null
                    else -> false
                }
                if (demoEnabled != true && sessionState is SessionState.Expired && !handlesLoginLocally &&
                    SettingsRoute !in backStack && backStack.none {
                        it is McpVerificationRoute || it is LoginRoute || it is ProfileLoginRoute ||
                            it is CampusNetworkRoute || it is CampusAccountRoute ||
                            it is PasswordUpdateRoute || it is SecondClassLoginRoute || it is WebVpnLoginRoute
                    }
                ) {
                    backStack.add(LoginRoute)

                    snackbarHostState.showSnackbar(
                        message = sessionExpiredMessage,
                    )
                }
            }

            val startupPromptPending by updateViewModel.startupPromptPending
                .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
            LaunchedEffect(startupPromptPending) {
                if (startupPromptPending && updateViewModel.takeStartupPrompt() &&
                    backStack.none { it is AppUpdateRoute }
                ) {
                    backStack.add(AppUpdateRoute(automatic = true))
                }
            }

            val installPromptPending by updateViewModel.installPromptPending
                .collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
            LaunchedEffect(installPromptPending) {
                if (installPromptPending && updateViewModel.takeInstallPrompt() && backStack.none { it is AppUpdateRoute }) {
                    backStack.add(AppUpdateRoute())
                }
            }

            CompositionLocalProvider(
                LocalAppCoroutineScope provides feedbackScope,
                LocalBackStack provides backStack,
                LocalRoomMenuAnchor provides remember { RoomMenuAnchor() },
                LocalTodayNavigation provides todayNavigation,
                LocalSnackbarHostState provides snackbarHostState,
                LocalModuleStyle provides moduleStyle,
                LocalClassroomReplacements provides classrooms,
                LocalCourseNameReplacements provides courseNames,
                LocalAppUpdateViewModel provides updateViewModel,
                LocalTimetableViewModel provides koinViewModel<TimetableViewModel>(viewModelStoreOwner = timetableOwner),
            ) {
                LocalDesktopSettings.current?.host?.invoke()
                // 根布局自己铺主题背景色：NavDisplay 转场时两侧场景可能都还没画上，
                // 不铺的话会直接露出窗口背景（深色模式下就是那一闪的白）
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    val endDirection = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
                    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
                    fun pageSlide(
                        stiffnessMultiplier: Float,
                        threshold: IntOffset,
                        dampingMultiplier: Float = 1f,
                    ) = if (spatialSpec is SpringSpec) {
                        SpringSpec(
                            dampingRatio = spatialSpec.dampingRatio * dampingMultiplier,
                            stiffness = spatialSpec.stiffness * stiffnessMultiplier,
                            visibilityThreshold = threshold,
                        )
                    } else {
                        spatialSpec
                    }
                    // 进页放缓可见位移，同时让末尾回弹更早停稳，便于接续返回手势。
                    val forwardSlide = pageSlide(
                        stiffnessMultiplier = 2.5f,
                        threshold = IntOffset(4, 4),
                        dampingMultiplier = 1.1f,
                    )
                    val backSlide = pageSlide(stiffnessMultiplier = 2.5f, threshold = IntOffset(2, 2))
                    val gestureSlide = tween<IntOffset>(durationMillis = 205, easing = LinearEasing)
                    val entries = rememberStackEntries(
                        backStack = backStack,
                        entryDecorators = listOf(
                            saveableEntryDecorator,
                            viewModelEntryDecorator,
                            rememberResultEventBusNavEntryDecorator(),
                        ),
                        entryProvider = entryProvider {
                            // 主页
                            mainEntry { height ->
                                mainNavigationInsets.insets = WindowInsets(bottom = height)
                            }
                            meDialogEntries()
                            // 设置页
                            settingsEntry(updateInstaller)
                            // 登录页
                            loginEntry(demoVpn)
                            // OTP 页
                            otpEntry()
                            campusVpnEntry(modeViewModels, demoVpn)
                            // 校园通讯录页
                            contactEntry()
                            // 教学通知页
                            noticeEntry()
                            // 教学通知详情页
                            noticeDetailEntry()
                            libraryEntries()
                            campusCardEntry()
                            electricityEntry(modeViewModels)
                            // 宣讲会及详情
                            careerTalkEntries()
                            // 常用网站页
                            websitesEntry()
                            campusNetworkEntry(demoCampusNetwork)
                            // 校园地图页
                            campusMapEntry()
                            // 考试安排页
                            examEntry(modeViewModels)
                            // CET 页
                            cetEntry()
                            // 课程成绩页
                            transcriptEntry()
                            // 账号管理弹窗
                            accountEntry()
                            // 学业功能页和详情弹窗
                            academicFeatureEntries()
                            emptyRoomsEntries(modeViewModels)
                            // 培养方案页
                            academicProgramEntry()
                        },
                    )
                    val onBack: () -> Unit = { backStack.popDestination() }
                    val sceneState = rememberSceneState(
                        entries = entries,
                        sceneStrategies = listOf(
                            timetableSceneStrategy,
                            RoomMenuSceneStrategy,
                            bottomSheetSceneStrategy,
                            alertDialogSceneStrategy,
                            dialogListDetailSceneStrategy,
                            dialogSceneStrategy,
                            overviewSceneStrategy,
                            listDetailSceneStrategy,
                        ),
                        onBack = onBack,
                    )
                    val animatedBack = rememberNavigationEventState(sceneState)
                    val deferredBack = rememberNavigationEventState(sceneState)
                    // 预览覆盖场景可能提前创建弹窗窗口，导致系统取消正在进行的手势。
                    val backHandlerState = if (sceneState.previousScenes.lastOrNull() is OverlayScene<*>) {
                        deferredBack
                    } else animatedBack
                    NavigationBackHandler(sceneState, backHandlerState, onBackCompleted = onBack)
                    NavDisplay(
                        sceneState = sceneState,
                        navigationEventState = animatedBack,
                        transitionSpec = {
                            slideInHorizontally(forwardSlide) { endDirection * it } togetherWith
                                slideOutHorizontally(forwardSlide) { -endDirection * it / 4 }
                        },
                        popTransitionSpec = {
                            slideInHorizontally(backSlide) { -endDirection * it / 4 } togetherWith
                                slideOutHorizontally(backSlide) { endDirection * it }
                        },
                        predictivePopTransitionSpec = {
                            // 两侧手势都沿进入页面的反方向返回。
                            slideInHorizontally(gestureSlide) { -endDirection * it / 4 } togetherWith
                                slideOutHorizontally(gestureSlide) { endDirection * it }
                        },
                    )

                    if (!imagePreviewActive && backStack.none { it is AppUpdateRoute }) {
                        UpdateDownloadIndicator(
                            updateViewModel,
                            Modifier.align(Alignment.TopCenter)
                                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
                        ) {
                            if (backStack.none { it is AppUpdateRoute }) backStack.add(
                                AppUpdateRoute()
                            )
                        }
                    }

                    // 只在根布局绘制一次，所有页面沿用原来的导航与内容布局。
                    if (demoEnabled == true && !imagePreviewActive) {
                        DemoModeBadge(
                            Modifier.align(Alignment.TopEnd)
                                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End))
                                .padding(top = 4.dp, end = 4.dp),
                        )
                    }

                    if (!imagePreviewActive && backStack.lastOrNull() !is AppUpdateRoute) {
                        // 主页导航占用的高度已包含系统导航栏，与提示自身的安全区取较大值。
                        val snackbarAlignment = Modifier.align(Alignment.BottomCenter)
                        if (!isPreview && demoEnabled == false) {
                            CampusRecoveryHost(sessionManager, snackbarHostState)
                        }
                        if (!isPreview) VpnFeedbackEffect(demoVpn?.connection ?: VpnState, snackbarHostState)
                        val top = backStack.lastOrNull()
                        if (top !is CampusVpnAccountRoute && top !is CampusAccountRoute) AppSnackbarHost(
                            hostState = snackbarHostState,
                            modifier = if (top == MainRoute) {
                                snackbarAlignment.windowInsetsPadding(mainNavigationInsets)
                            } else snackbarAlignment,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalizedAppTheme(
    onThemeResolved: ((Color, Boolean) -> Unit)?,
    onTitleResolved: ((String) -> Unit)?,
    onStartupReady: () -> Unit,
    content: @Composable () -> Unit,
) {
    DatabaseStartup(onFailureShown = onStartupReady) {
        val language by koinInject<AppLanguageSettings>().language.collectAsState(AppLanguage.SimplifiedChinese)
        ProvideAppLanguage(language) {
            if (onTitleResolved != null) {
                val title = stringResource(Res.string.app_name)
                SideEffect { onTitleResolved(title) }
            }
            PomegranateExpressiveTheme(onThemeResolved = onThemeResolved, content = content)
        }
    }
}
