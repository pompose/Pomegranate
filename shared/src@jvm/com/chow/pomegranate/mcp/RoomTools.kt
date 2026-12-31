package com.chow.pomegranate.mcp

import com.chow.pomegranate.*
import com.chow.pomegranate.repository.ElectricityRoomRepository
import com.chow.pomegranate.repository.MeterAlertRepository
import com.chow.pomegranate.service.electricity.MeterOptions
import com.chow.pomegranate.service.electricity.electricityRoomFor
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.koin.core.scope.Scope

internal fun McpTools.registerRoomTools(scope: Scope, demo: Boolean) {
    val rooms = scope.get<ElectricityRoomRepository>()
    val field = "room" to textField("Five digit room code", 5)
    suspend fun savedRoom(args: JsonObject) =
        rooms.observe(demo).first().firstOrNull { it.code == args.text("room") } ?: invalid()

    tool(ToolGroup.Electricity, "get_electricity_rooms", "List saved rooms, selected room first.",
        approval = Res.string.mcp_rooms) {
        rooms.observe(demo).first().rows { put("room", it.code) }
    }
    tool(ToolGroup.Electricity, "add_electricity_room", "Add a room and select it for electricity queries.",
        fieldsOf(field), approval = Res.string.electricity_add_room, write = true) {
        val code = it.text("room")
        if (!code.matches(Regex("[0-9]{5}"))) invalid()
        rooms.save(demo, electricityRoomFor(null, code) ?: invalid(), select = true)
        saved
    }
    tool(ToolGroup.Electricity, "select_electricity_room", "Select an existing room for electricity queries.",
        fieldsOf(field), approval = Res.string.campus_card_select_room, write = true) {
        rooms.save(demo, savedRoom(it), select = true)
        saved
    }
    tool(ToolGroup.Electricity, "remove_electricity_room", "Remove a saved room without changing subscriptions.",
        fieldsOf(field), approval = Res.string.electricity_remove_room, write = true) {
        rooms.remove(demo, savedRoom(it).code)
        saved
    }
    tool(ToolGroup.Electricity, "set_low_balance_alert", "Set low electricity system notifications for a saved room. No email.",
        fieldsOf(field, "enabled" to booleanField, "threshold" to integer(1, 999)), listOf("room", "enabled"),
        approval = Res.string.meter_low, write = true) { args ->
        val room = savedRoom(args).code
        val alerts = scope.get<MeterAlertRepository>()
        val prior = alerts.observe(demo).first().subscriptions[room] ?: MeterOptions(room = room)
        if (prior.email) throw QueryError("Manage this subscription in Pomegranate.")
        val enabled = args.flag("enabled")
        val next = prior.copy(low = enabled, system = enabled || prior.daily || prior.weekly || prior.monthly,
            threshold = args["threshold"]?.jsonPrimitive?.content ?: prior.threshold)
        checkAccess()
        alerts.save(next, demo, expected = prior)
        saved
    }
}
