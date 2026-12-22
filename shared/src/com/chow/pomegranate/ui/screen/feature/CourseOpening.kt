package com.chow.pomegranate.ui.screen.feature

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.chow.pomegranate.Res
import com.chow.pomegranate.course_opening_checking
import com.chow.pomegranate.course_opening_closed
import com.chow.pomegranate.course_opening_countdown
import com.chow.pomegranate.course_opening_hint
import com.chow.pomegranate.course_opening_retry
import com.chow.pomegranate.course_opening_time
import com.chow.pomegranate.course_opening_unknown
import com.chow.pomegranate.service.academic.affairs.model.CourseSystemEntrance
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import kotlin.time.Instant

// 距开放越近检查越密集，倒计时显示仍以正式开放时间为准。
private val earlyChecksMillis = listOf(5000L, 2500L, 1000L, 500L)

// 每次按绝对时间校准，避免切后台或掉帧导致倒计时延后。
internal suspend fun awaitCourseOpening(
    target: Instant,
    now: () -> Instant = { Clock.System.now() },
    onEarlyCheck: (suspend () -> Unit)? = null,
    onTick: (Long) -> Unit,
) {
    val checks = if (onEarlyCheck != null) earlyChecksMillis else emptyList()
    var index = 0
    while (true) {
        val remaining = target.toEpochMilliseconds() - now().toEpochMilliseconds()
        if (remaining <= 0) {
            onTick(0)
            return
        }
        onTick((remaining + 999) / 1000)
        if (index < checks.size && remaining <= checks[index]) {
            // 恢复前台或掉帧时只检查一次，跳过已经错过的时点。
            while (index < checks.size && remaining <= checks[index]) index++
            onEarlyCheck?.invoke()
            continue
        }
        val untilTick = (remaining - 1) % 1000 + 1
        delay(minOf(untilTick, remaining - checks.getOrElse(index) { 0L }))
    }
}

@Composable
internal fun CourseOpening(
    state: CourseSelectionUiState.Waiting,
    visible: Boolean,
    padding: PaddingValues,
    onCheck: suspend (CourseSelectionUiState.Waiting, Boolean) -> Unit,
) {
    val owner = LocalLifecycleOwner.current
    var seconds by remember(state) {
        mutableLongStateOf(((state.retryAt - Clock.System.now()).inWholeMilliseconds + 999) / 1000)
    }
    LaunchedEffect(owner, visible, state) {
        if (!visible) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            awaitCourseOpening(
                state.retryAt,
                onEarlyCheck = if (state.nextRound == null) null else suspend { onCheck(state, true) },
            ) { seconds = it }
            onCheck(state, false)
        }
    }
    CourseOpeningContent(state.nextRound, seconds, padding, state.retryNumber)
}

private fun Long.twoDigits() = toString().padStart(2, '0')

@Composable
private fun CourseOpeningContent(round: CourseSystemEntrance?, seconds: Long, padding: PaddingValues, retryNumber: Int) {
    Column(
        Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
            Icon(Icons.Rounded.Schedule, null, Modifier.padding(16.dp).size(32.dp))
        }
        Spacer(Modifier.height(20.dp))
        if (seconds <= 0) {
            Text(stringResource(Res.string.course_opening_checking), textAlign = TextAlign.Center)
            return@Column
        }
        if (retryNumber > 0) {
            Text(
                stringResource(Res.string.course_opening_retry, seconds.toInt(), retryNumber),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium,
            )
            return@Column
        }
        Text(
            stringResource(if (round == null) Res.string.course_opening_closed else Res.string.course_opening_countdown),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        if (round != null) {
            Text(
                listOf(seconds / 3600, seconds / 60 % 60, seconds % 60).joinToString(":") { it.twoDigits() },
                Modifier.padding(vertical = 12.dp),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(16.sp, 56.sp),
            )
            if (round.name.isNotBlank()) Text(round.name, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text(
                stringResource(Res.string.course_opening_time, round.startTime.toString().replace('T', ' ')),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(
            stringResource(if (round == null) Res.string.course_opening_unknown else Res.string.course_opening_hint),
            Modifier.widthIn(max = 400.dp).padding(top = 12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
