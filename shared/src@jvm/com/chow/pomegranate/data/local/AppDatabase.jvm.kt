package com.chow.pomegranate.data.local

import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.io.File

internal actual fun platformSQLiteDriver(): SQLiteDriver = BundledSQLiteDriver()

actual fun platformDatabaseBuilder(): RoomDatabase.Builder<AppDatabase> {
    val directory = File(System.getProperty("user.home"), ".pomegranate").apply { mkdirs() }
    return Room.databaseBuilder<AppDatabase>(File(directory, "pomegranate.db").absolutePath)
}
