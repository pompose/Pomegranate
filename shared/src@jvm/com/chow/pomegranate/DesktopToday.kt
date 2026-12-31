package com.chow.pomegranate

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.rememberWindowState
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.ProvideAppLanguage
import com.chow.pomegranate.mcp.DesktopMcp
import com.chow.pomegranate.mcp.desktopMcpSettings
import com.chow.pomegranate.ui.screen.settings.LocalDesktopSettings
import com.chow.pomegranate.utils.campusZone
import kotlinx.coroutines.delay
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import java.awt.Dimension
import kotlin.time.Clock

class DesktopToday {
    var visible by mutableStateOf(false)
        private set
    private var schedule by mutableStateOf<TodaySchedule?>(null)
    private var dark by mutableStateOf(false)
    private val navigation = TodayNavigation()
    private var pinned by mutableStateOf(false)

    @Composable
    fun Host(onTitle: (String) -> Unit, onOpenMain: () -> Unit) {
        val state = rememberWindowState(width = 352.dp, height = 376.dp)
        val open = remember { { visible = true; state.isMinimized = false } }
        val mcp = remember { DesktopMcp() }
        CompositionLocalProvider(
            LocalOpenToday provides open,
            LocalDesktopSettings provides desktopMcpSettings(mcp, onOpenMain),
        ) {
            App(onTitleResolved = onTitle, onThemeResolved = { _, mode -> dark = mode },
                todayNavigation = navigation, onTodayChanged = { schedule = it })
        }
        if (visible) {
            val close = { visible = false; onOpenMain() }
            Window(
                onCloseRequest = close, title = schedule?.title ?: "今日课表", state = state,
                alwaysOnTop = pinned, undecorated = true, transparent = true,
                icon = painterResource(Res.drawable.ic_logo),
            ) {
                LaunchedEffect(window) { window.minimumSize = Dimension(285, 208) }
                val data = schedule
                val language = AppLanguage.entries.firstOrNull { it.tag == data?.language } ?: AppLanguage.SimplifiedChinese
                ProvideAppLanguage(language) {
                    MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                        var now by remember { mutableStateOf(Clock.System.now().toLocalDateTime(campusZone)) }
                        LaunchedEffect(Unit) {
                            while (true) {
                                now = Clock.System.now().toLocalDateTime(campusZone)
                                delay((60 - now.second) * 1000L)
                            }
                        }
                        val openToday = { navigation.open(); onOpenMain() }
                        TodayCard(data, now.date.toString(), now.time.toString().take(5), dark, openToday) {
                            WindowDraggableArea(Modifier.weight(1f)) {
                                Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Image(painterResource(Res.drawable.ic_logo), null, Modifier.size(28.dp))
                                    Text(stringResource(Res.string.today_title), fontWeight = FontWeight.Bold, fontSize = 16.sp,
                                        modifier = Modifier.padding(start = 5.dp), maxLines = 1)
                                }
                            }
                            IconButton(openToday, Modifier.size(32.dp)) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(Res.string.today_open), Modifier.size(17.dp))
                            }
                            IconToggleButton(pinned, { pinned = it }, Modifier.size(32.dp)) {
                                Icon(if (pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                                    stringResource(Res.string.today_pin), Modifier.size(17.dp))
                            }
                            IconButton({ state.isMinimized = true }, Modifier.size(32.dp)) {
                                Icon(Icons.Rounded.Remove, stringResource(Res.string.today_minimize), Modifier.size(18.dp))
                            }
                            IconButton(close, Modifier.size(32.dp)) {
                                Icon(Icons.Rounded.Close, stringResource(Res.string.close), Modifier.size(17.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TodayCard(
    data: TodaySchedule?, date: String, time: String, dark: Boolean, open: () -> Unit,
    header: @Composable RowScope.() -> Unit,
) {
    val day = data?.day(date)
    val colors = (data?.theme ?: TodayTheme.Default).resolve(dark)
    val sub = Color(colors.secondary)
    Surface(Modifier.fillMaxSize(), shape = RoundedCornerShape(20.dp),
        color = Color(colors.surface), contentColor = Color(colors.text)) {
        Column(Modifier.padding(horizontal = 13.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, content = header)
            if (day == null || day.lessons.isEmpty()) {
                Column(Modifier.weight(1f).fillMaxWidth().clickable(onClick = open),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Image(painterResource(Res.drawable.ic_logo), null, Modifier.size(60.dp))
                    Text(if (day == null) data?.unavailable ?: stringResource(Res.string.today_sync)
                        else data.empty, fontWeight = FontWeight.Bold)
                    if (day != null) Text(data.free, fontSize = 12.sp, color = sub)
                }
            } else {
                val focus = day.focus(time)
                val conflict = day.conflict(time)
                val scroll = rememberLazyListState()
                LaunchedEffect(day, focus) { scroll.scrollToItem(if (focus < 0) day.lessons.lastIndex else focus) }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = scroll) {
                    itemsIndexed(day.lessons) { index, lesson ->
                        val style = colors.row(index, if (conflict) -1 else focus, lesson.end <= time, lesson.exam)
                        val tint = Color(style.primary)
                        val detail = Color(style.detail)
                        val background = Color(style.background)
                        Row(Modifier.fillMaxWidth().height(68.dp).clip(RoundedCornerShape(12.dp))
                            .background(background).clickable(onClick = open).padding(horizontal = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(lesson.start, color = tint, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Text(lesson.end, color = detail, fontSize = 12.sp)
                            }
                            Box(Modifier.size(4.dp, 36.dp).background(Color(style.stripe), RoundedCornerShape(2.dp)))
                            Column(Modifier.weight(1f)) {
                                Text(lesson.name, color = tint, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (lesson.room.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.LocationOn, null, Modifier.size(14.dp), tint = detail)
                                    Text(lesson.room, fontSize = 13.sp, color = detail, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                                }
                            }
                            if (style.active) Text(data.status(lesson, time),
                                Modifier.background(Color(if (lesson.exam) colors.examStripe else colors.surface), RoundedCornerShape(16.dp))
                                    .padding(horizontal = 9.dp, vertical = 2.dp), fontSize = 12.sp,
                                color = if (lesson.exam) Color(colors.onExamStripe) else tint, fontWeight = FontWeight.Medium)
                            if (style.finished) Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), tint = tint)
                        }
                    }
                }
            }
            if (day != null) {
                HorizontalDivider(Modifier.padding(vertical = 6.dp), color = Color(colors.divider))
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (day.week.isEmpty()) day.label else "${day.label} · ${day.week}", fontSize = 12.sp, color = sub, maxLines = 1)
                    if (day.lessons.isNotEmpty()) {
                        val summary = if (day.conflict(time)) data.conflict else day.notice ?:
                            stringResource(Res.string.today_count, day.lessons.size, day.lessons.count { it.start > time })
                        Text(summary, color = sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
