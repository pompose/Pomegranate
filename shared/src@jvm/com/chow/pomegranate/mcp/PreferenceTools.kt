package com.chow.pomegranate.mcp

import com.chow.pomegranate.*
import com.chow.pomegranate.data.local.PreferenceKeys
import com.chow.pomegranate.i18n.AppLanguage
import com.chow.pomegranate.i18n.AppLanguageSettings
import com.chow.pomegranate.repository.*
import com.chow.pomegranate.ui.screen.main.modules.ModuleStyle
import com.chow.pomegranate.ui.theme.ThemeMode
import com.chow.pomegranate.ui.screen.login.ConnectionSettingsRoute
import com.chow.pomegranate.ui.screen.settings.AppUpdateRoute
import com.chow.pomegranate.ui.screen.settings.VersionHistoryRoute
import com.chow.pomegranate.ui.screen.main.modules.supportsVpnRecords
import com.chow.pomegranate.vpn.VPN_PREFERENCE
import com.chow.pomegranate.vpn.VpnPreference
import com.chow.pomegranate.vpn.vpnRecordPreferenceKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.*
import org.koin.core.scope.Scope

private fun vpnKey(demo: Boolean) = if (demo) "demo_$VPN_PREFERENCE" else VPN_PREFERENCE

internal fun McpTools.registerPreferenceTools(scope: Scope, demo: Boolean) {
    val preferences = scope.get<AppPreferenceRepository>()
    val weeks = scope.get<AcademicWeekRepository>()
    val languages = scope.get<AppLanguageSettings>()
    val switches = mapOf(
        "showExams" to (PreferenceKeys.TIMETABLE_SHOW_EXAMS to true),
        "showSelectionBadge" to (PreferenceKeys.TIMETABLE_SHOW_SELECTION_BADGE to true),
        "showAuditBadge" to (PreferenceKeys.TIMETABLE_SHOW_AUDIT_BADGE to true),
        "showImportedExams" to (PreferenceKeys.EXAM_SHOW_IMPORTS_WITH_OFFICIAL to false),
        "compactGrades" to (PreferenceKeys.COURSE_GRADES_COMPACT_LAYOUT to false),
        "updatePrompts" to (PreferenceKeys.STARTUP_UPDATE_PROMPTS to true),
    )
    tool(ToolGroup.Settings, "get_preferences", "Read display preferences, academic week, demo mode and VPN preferences.", approval = Res.string.settings) {
        val week = weeks.observeSelection(flowOf(currentLocalDate())).first()
        val mode = preferences.get(PreferenceKeys.THEME_MODE)?.toIntOrNull()
        buildJsonObject {
            put("theme", (ThemeMode.entries.getOrNull(mode ?: -1) ?: ThemeMode.Auto).name.lowercase())
            put("language", languages.language.first().tag)
            put("campus", if (preferences.get(PreferenceKeys.CAMPUS) == "1") "foshan" else "guangzhou")
            put("moduleStyle", ModuleStyle.fromId(preferences.get(PreferenceKeys.MODULE_STYLE)).id)
            put("primaryColor", preferences.get(PreferenceKeys.PRIMARY_COLOR)?.takeLast(6) ?: "default")
            put("week", week.week)
            put("automaticWeek", !week.manual)
            put("demoMode", demo)
            put("vpnPreference", VpnPreference.read(preferences.get(vpnKey(demo))).name)
            put("vpnRecording", preferences.get(vpnRecordPreferenceKey(demo)) == "true")
            switches.forEach { (name, value) ->
                put(name, preferences.get(value.first)?.toBooleanStrictOrNull() ?: value.second)
            }
        }
    }
    val fields = fieldsOf(
        "theme" to choices(*ThemeMode.entries.map { it.name.lowercase() }.toTypedArray()),
        "language" to choices(*AppLanguage.entries.map { it.tag }.toTypedArray()),
        "campus" to campusField,
        "moduleStyle" to choices(*ModuleStyle.entries.map { it.id }.toTypedArray()),
        "primaryColor" to textField("RRGGBB or default", 7),
        "week" to integer(0, MAX_ACADEMIC_WEEK), "automaticWeek" to booleanField,
    )
    tool(ToolGroup.Settings, "set_preference",
        "Change exactly one display preference. Set automaticWeek=true to reset week calibration.",
        JsonObject(fields + switches.mapValues { booleanField }), required = emptyList(),
        approval = Res.string.mcp_change_settings, write = true, detail = {
            if (it.size != 1) invalid()
            listOf(it)
        },
    ) { args ->
        val key = args.keys.single()
        val value = args.text(key)
        when (key) {
            "theme" -> preferences.set(PreferenceKeys.THEME_MODE, ThemeMode.entries.first { it.name.lowercase() == value }.ordinal.toString())
            "language" -> languages.set(AppLanguage.entries.first { it.tag == value })
            "campus" -> preferences.set(PreferenceKeys.CAMPUS, args.campus().ordinal.toString())
            "moduleStyle" -> preferences.set(PreferenceKeys.MODULE_STYLE, value)
            "primaryColor" -> {
                if (value != "default" && !value.matches(Regex("[a-fA-F0-9]{6}"))) invalid()
                preferences.set(PreferenceKeys.PRIMARY_COLOR, if (value == "default") null else "ff$value")
            }
            "week" -> weeks.set(args.number(key))
            "automaticWeek" -> if (args.flag(key)) weeks.reset() else invalid()
            else -> preferences.set(switches.getValue(key).first, args.flag(key).toString())
        }
        saved
    }
    val rules = scope.get<ClassroomReplacementRepository>()
    val id = "id" to textField("Rule ID from get_name_replacements", 120)
    suspend fun rule(args: JsonObject) = rules.get().firstOrNull { it.id == args.text("id") } ?: invalid()
    tool(ToolGroup.Settings, "get_name_replacements", "List course and classroom display rules.",
        approval = Res.string.name_replacements) {
        rules.get().rows {
            put("id", it.id)
            put("target", it.target.name)
            put("source", it.source)
            put("replacement", it.replacement)
            put("enabled", it.enabled)
            put("builtin", it.isBuiltin)
        }
    }
    tool(ToolGroup.Settings, "save_name_replacement", "Create or edit a custom course or classroom display rule.",
        fieldsOf(id, "source" to textField("Original"), "replacement" to textField("Display name"),
            "target" to choices("Course", "Classroom")), listOf("source", "replacement", "target"),
        approval = Res.string.edit_replacement_rule, write = true, detail = { args ->
            if ("id" !in args) listOf(args) else {
                val current = rule(args)
                if (current.isBuiltin) invalid()
                val before = buildJsonObject {
                    put("source", current.source)
                    put("replacement", current.replacement)
                    put("target", current.target.name)
                }
                listOf(before, JsonObject(args - "id"))
            }
        }) {
        rules.save(it["id"]?.jsonPrimitive?.content, it.text("source"), it.text("replacement"),
            NameReplacementTarget.valueOf(it.text("target")))
        saved
    }
    for (delete in listOf(false, true)) {
        tool(ToolGroup.Settings, if (delete) "delete_name_replacement" else "toggle_name_replacement",
            if (delete) "Remove a custom display rule." else "Enable or disable one display rule.",
            if (delete) fieldsOf(id) else fieldsOf(id, "enabled" to booleanField),
            approval = if (delete) Res.string.delete_selected_rules else Res.string.mcp_toggle_rule,
            write = true, detail = {
                val item = rule(it)
                if (delete && item.isBuiltin) invalid()
                listOf(buildJsonObject {
                    put("source", item.source)
                    put("replacement", item.replacement)
                    put("target", item.target.name)
                    if (!delete) put("enabled", it.flag("enabled"))
                })
            }) {
            if (delete) rules.delete(it.text("id")) else rules.enabled(it.text("id"), it.flag("enabled"))
            saved
        }
    }
}

internal const val DEMO_MODE = "set_demo_mode"

internal fun McpTools.registerDesktopPreferences(scope: Scope, demo: Boolean) {
    val preferences = scope.get<AppPreferenceRepository>()
    tool(ToolGroup.Settings, "open_connection_settings", "Open connection settings. Network changes are made in the app.",
        approval = Res.string.connection_method, write = true) { openPage(ConnectionSettingsRoute) }
    tool(ToolGroup.Settings, "open_update_check", "Open the update screen. Does not install updates.",
        approval = Res.string.check_for_updates, write = true, online = true) { openPage(AppUpdateRoute()) }
    tool(ToolGroup.Settings, "open_version_history", "Open version history in Pomegranate.",
        approval = Res.string.version_history, write = true, online = true) { openPage(VersionHistoryRoute) }
    tool(ToolGroup.Settings, "set_vpn_preference", "Change the app's VPN connection preference for the current mode.",
        fieldsOf("policy" to choices(*VpnPreference.entries.map { it.name }.toTypedArray())),
        approval = Res.string.vpn_connection_policy, write = true) {
        preferences.set(vpnKey(demo), it.text("policy"))
        saved
    }
    tool(ToolGroup.Settings, "set_vpn_recording", "Change VPN diagnostic recording where supported. Does not return logs.",
        fieldsOf("enabled" to booleanField), approval = Res.string.vpn_records_debug, write = true) {
        if (!demo && !supportsVpnRecords) throw QueryError("Recording unavailable.")
        preferences.set(vpnRecordPreferenceKey(demo), it.flag("enabled").toString())
        saved
    }
    tool(ToolGroup.Settings, DEMO_MODE, "Change demo mode for the whole app. This may switch between real and demo accounts.",
        fieldsOf("enabled" to booleanField), approval = Res.string.demo_mode, write = true, changesAccount = true) {
        scope.get<DemoModeRepository>().setEnabled(it.flag("enabled"))
        saved
    }
}
