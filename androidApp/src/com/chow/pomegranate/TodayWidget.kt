package com.chow.pomegranate

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.AtomicFile
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import java.io.File
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.Executors

internal const val OPEN_TODAY = "com.chow.pomegranate.OPEN_TODAY"

class TodayWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            REFRESH, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED, AppWidgetManager.ACTION_APPWIDGET_UPDATE,
            AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED, AppWidgetManager.ACTION_APPWIDGET_DELETED,
            AppWidgetManager.ACTION_APPWIDGET_DISABLED -> {
                val result = goAsync()
                worker.execute {
                    try {
                        update(context, read(context))
                    } finally {
                        result.finish()
                    }
                }
            }
            else -> super.onReceive(context, intent)
        }
    }

    companion object {
        private const val REFRESH = "com.chow.pomegranate.TODAY_REFRESH"
        private val worker = Executors.newSingleThreadExecutor()
        private val zone = ZoneId.of("Asia/Shanghai")
        private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "today-v1.json"))
        private fun read(context: Context) = runCatching {
            TodaySchedule.decode(file(context).readFully().decodeToString())
        }.getOrNull()

        fun publish(context: Context, schedule: TodaySchedule) {
            worker.execute {
                val cache = file(context)
                runCatching {
                    val stream = cache.startWrite()
                    try {
                        stream.write(schedule.encode().encodeToByteArray())
                        cache.finishWrite(stream)
                    } catch (error: Exception) {
                        cache.failWrite(stream)
                        throw error
                    }
                }.onFailure {
                    cache.delete()
                    Log.w("TodayWidget", "Unable to store schedule", it)
                }
                update(context, schedule)
            }
        }

        private fun update(context: Context, data: TodaySchedule?) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, TodayWidget::class.java))
            val alarm = context.getSystemService(AlarmManager::class.java)
            val refresh = PendingIntent.getBroadcast(context, 0,
                Intent(context, TodayWidget::class.java).setAction(REFRESH), PendingIntent.FLAG_IMMUTABLE)
            val now = ZonedDateTime.now(zone)
            val day = data?.day(now.toLocalDate().toString())
            val time = now.toLocalTime().toString().take(5)
            for (id in ids) {
                val options = manager.getAppWidgetOptions(id)
                manager.updateAppWidget(id, render(context, data, day, time, options))
            }
            if (ids.isEmpty() || data?.days.isNullOrEmpty()) {
                alarm.cancel(refresh)
                return
            }
            val next = day?.lessons.orEmpty().flatMap { listOf(it.start, it.end) }.filter { it > time }.minOrNull()
            val boundary = next?.let { now.with(LocalTime.parse(it)) }
                ?: now.toLocalDate().plusDays(1).atStartOfDay(zone)
            // No exact-alarm permission. Periodic provider updates also recover from a delayed alarm.
            alarm.set(AlarmManager.RTC, boundary.toInstant().toEpochMilli(), refresh)
        }

        internal fun render(
            context: Context, data: TodaySchedule?, day: TodayDay?, time: String, options: Bundle,
        ): RemoteViews = RemoteViews(context.packageName, R.layout.today_widget).apply {
            val launch = Intent(context, MainActivity::class.java).setAction(OPEN_TODAY).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            setOnClickPendingIntent(R.id.today_root, PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_IMMUTABLE))
            val landscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val height = options.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 300)
            val width = options.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 280)
            val config = context.resources.configuration
            val night = config.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            val theme = data?.theme ?: TodayTheme.Default
            val light = theme.resolve(false)
            val dark = theme.resolve(true)

            fun RemoteViews.tint(id: Int, dayColor: Int, nightColor: Int, method: String = "setTextColor") {
                if (Build.VERSION.SDK_INT >= 31) setColorInt(id, method, dayColor, nightColor)
                else setInt(id, method, if (night) nightColor else dayColor)
            }

            fun RemoteViews.background(id: Int, dayColor: Int, nightColor: Int) {
                if (Build.VERSION.SDK_INT >= 31) {
                    setColorStateList(id, "setBackgroundTintList", ColorStateList.valueOf(dayColor), ColorStateList.valueOf(nightColor))
                } else {
                    setInt(id, "setBackgroundColor", if (night) nightColor else dayColor)
                }
            }

            background(R.id.today_root, light.surface, dark.surface)
            tint(R.id.today_title, light.text, dark.text)
            tint(R.id.today_date, light.secondary, dark.secondary)
            val scale = config.fontScale.coerceAtLeast(1f)
            removeAllViews(R.id.today_rows)
            val conflict = day?.conflict(time) == true
            val narrow = width < 235 * scale
            val available = (height - 54) / scale
            val short = available < 3 * 48
            val compact = width >= 245 * scale && (short || available < minOf(day?.lessons?.size ?: 0, 8) * 48)
            val rowHeight = when {
                compact -> 26
                narrow -> 44
                else -> 48
            }
            val limit = (available / rowHeight).toInt().coerceIn(1, if (short) 4 else 8)
            val title = when {
                conflict -> data?.conflict
                day == null || day.lessons.isEmpty() -> data?.title
                else -> day.notice ?: data?.title
            }
            setViewVisibility(R.id.today_logo, if (narrow) View.GONE else View.VISIBLE)
            setTextViewTextSize(R.id.today_title, TypedValue.COMPLEX_UNIT_DIP, (16 * scale).coerceAtMost(if (width < 205) 14f else 20f))
            setTextViewTextSize(R.id.today_date, TypedValue.COMPLEX_UNIT_DIP, (12 * scale).coerceAtMost(if (width < 205) 12f else 16f))
            setTextViewText(R.id.today_title, title ?: context.getString(R.string.today_widget))
            // Launchers may reapply these actions to yesterday's view.
            val label = when {
                day == null -> ""
                day.week.isEmpty() && width >= 285 * scale -> day.label
                width >= 285 * scale -> "${day.label} · ${day.week}"
                else -> day.date.takeLast(5).replace('-', '/')
            }
            setTextViewText(R.id.today_date, label)
            if (day == null || data == null || day.lessons.isEmpty()) {
                setViewPadding(R.id.today_rows, 0, 0, 0, 0)
                val emptyDay = day != null && data != null
                val message = if (emptyDay) data.empty else data?.unavailable ?: context.getString(R.string.today_setup)
                addView(R.id.today_rows, RemoteViews(context.packageName, R.layout.today_empty).apply {
                    tint(R.id.today_message, light.text, dark.text)
                    tint(R.id.today_hint, light.secondary, dark.secondary)
                    setTextViewText(R.id.today_message, message)
                    if (narrow && height < 150 * scale) {
                        setTextViewTextSize(R.id.today_message, TypedValue.COMPLEX_UNIT_DIP, if (width < 205) 13f else 16f)
                    }
                    setViewVisibility(R.id.today_empty_logo, if (height >= 190 * scale) View.VISIBLE else View.GONE)
                    setViewVisibility(R.id.today_hint, if (emptyDay && height >= 124 * scale) View.VISIBLE else View.GONE)
                    setTextViewText(R.id.today_hint, data?.free)
                })
                return@apply
            }

            val layout = when {
                compact -> R.layout.today_compact
                narrow -> R.layout.today_narrow
                else -> R.layout.today_lesson
            }
            val focus = day.focus(time)
            val visible = day.visibleIndices(time, limit)
            // Leave spare space below short lists instead of stretching a single highlight over the card.
            val maxRowHeight = if (compact) 34 else 70
            val spare = (available - visible.count() * maxRowHeight).coerceAtLeast(0f)
            val bottom = (spare * scale * context.resources.displayMetrics.density).toInt()
            setViewPadding(R.id.today_rows, 0, 0, 0, bottom)
            for (index in visible) {
                val course = day.lessons[index]
                val activeIndex = if (conflict) -1 else focus
                val style = light.row(index, activeIndex, course.end <= time, course.exam)
                val nightStyle = dark.row(index, activeIndex, course.end <= time, course.exam)
                addView(R.id.today_rows, RemoteViews(context.packageName, layout).apply {
                    setInt(R.id.lesson, "setBackgroundResource", if (style.active) R.drawable.today_active else R.drawable.today_card)
                    background(R.id.lesson, style.background, nightStyle.background)
                    val range = narrow && width >= 210 * scale
                    setTextViewText(R.id.lesson_start, if (range) "${course.start}–${course.end}" else course.start)
                    setTextViewText(R.id.lesson_name, course.name)
                    setTextViewText(R.id.lesson_room, course.room)
                    if (narrow && available < rowHeight) {
                        // Keep both lines visible when the launcher reserves extra space around a short widget.
                        val size = ((height - 70) / 3f).coerceIn(12f, 12f * scale)
                        setTextViewTextSize(R.id.lesson_start, TypedValue.COMPLEX_UNIT_DIP, size)
                        setTextViewTextSize(R.id.lesson_name, TypedValue.COMPLEX_UNIT_DIP, size + 1)
                        setTextViewTextSize(R.id.lesson_room, TypedValue.COMPLEX_UNIT_DIP, size)
                    }
                    tint(R.id.lesson_name, style.primary, nightStyle.primary)
                    tint(R.id.lesson_start, style.primary, nightStyle.primary)
                    tint(R.id.lesson_room, style.detail, nightStyle.detail)
                    tint(R.id.lesson_bar, style.stripe, nightStyle.stripe, "setColorFilter")
                    val showRoom = if (course.room.isBlank()) View.GONE else View.VISIBLE
                    setViewVisibility(R.id.lesson_room, showRoom)
                    if (!compact && !narrow) {
                        setViewVisibility(R.id.lesson_pin, showRoom)
                        tint(R.id.lesson_pin, style.detail, nightStyle.detail, "setColorFilter")
                        setTextViewText(R.id.lesson_end, course.end)
                        tint(R.id.lesson_end, style.detail, nightStyle.detail)
                        val status = when {
                            conflict && index == focus -> data.conflict
                            style.active -> data.status(course, time)
                            style.finished -> "✓"
                            else -> ""
                        }
                        val examTag = course.exam && style.active
                        if (examTag) tint(R.id.lesson_state, light.onExamStripe, dark.onExamStripe)
                        else tint(R.id.lesson_state, style.primary, nightStyle.primary)
                        setTextViewText(R.id.lesson_state, status)
                        setInt(R.id.lesson_state, "setBackgroundResource", if (style.active) R.drawable.today_tag else 0)
                        if (examTag) background(R.id.lesson_state, light.examStripe, dark.examStripe)
                        else if (style.active) background(R.id.lesson_state, light.surface, dark.surface)
                        setViewVisibility(R.id.lesson_state, if (status.isEmpty()) View.GONE else View.VISIBLE)
                    }
                })
            }
        }
    }
}
