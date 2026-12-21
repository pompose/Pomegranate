package com.chow.pomegranate.data.local

import android.content.Context
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.AndroidSQLiteDriver
import org.koin.mp.KoinPlatform

internal actual fun platformSQLiteDriver(): SQLiteDriver = AndroidSQLiteDriver()

actual fun platformDatabaseBuilder(): RoomDatabase.Builder<AppDatabase> {
    val context = KoinPlatform.getKoin().get<Context>().applicationContext
    return Room.databaseBuilder<AppDatabase>(
        context = context,
        name = context.getDatabasePath("pomegranate.db").absolutePath,
    )
}
