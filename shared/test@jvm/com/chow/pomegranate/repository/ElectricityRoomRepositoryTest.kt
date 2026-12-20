package com.chow.pomegranate.repository

import androidx.room3.Room
import com.chow.pomegranate.data.local.AppDatabase
import com.chow.pomegranate.data.local.openDatabase
import com.chow.pomegranate.service.electricity.electricityRoomFor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.io.path.deleteIfExists
import kotlin.test.Test
import kotlin.test.assertEquals

class ElectricityRoomRepositoryTest {
    @Test
    fun selectionSurvivesReopeningAndKeepsDemoRoomsSeparate() = runTest {
        val file = Files.createTempFile("electricity-rooms", ".db")
        val db = Room.databaseBuilder<AppDatabase>(file.toString()).openDatabase()
        try {
            val preferences = AppPreferenceRepository(db)
            val rooms = ElectricityRoomRepository(preferences)
            suspend fun saved(demo: Boolean = false) =
                ElectricityRoomRepository(preferences).observe(demo).first().map { it.code }

            assertEquals(emptyList(), saved())
            rooms.save(false, checkNotNull(electricityRoomFor(null, "14607")), select = true)
            val room = checkNotNull(electricityRoomFor(null, "15607"))
            rooms.save(false, room, select = false)
            assertEquals(listOf("14607", "15607"), saved())
            repeat(2) { rooms.save(false, room, select = true) }
            assertEquals(listOf("15607", "14607"), saved())
            assertEquals(listOf("14607"), saved(demo = true))
            rooms.remove(false, "15607")
            assertEquals(listOf("14607"), saved())
            rooms.remove(false, "14607")
            assertEquals(emptyList(), saved())
        } finally {
            db.close()
            file.deleteIfExists()
        }
    }
}
