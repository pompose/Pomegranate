package com.chow.pomegranate.data.local

import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.NativeSQLiteDriver
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask

internal actual fun platformSQLiteDriver(): SQLiteDriver = NativeSQLiteDriver()

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
actual fun platformDatabaseBuilder(): RoomDatabase.Builder<AppDatabase> {
    val documentDirectory = NSFileManager.defaultManager.URLForDirectory(
        directory = NSDocumentDirectory,
        inDomain = NSUserDomainMask,
        appropriateForURL = null,
        create = true,
        error = null,
    )?.path ?: error("Unable to locate the documents directory")
    return Room.databaseBuilder<AppDatabase>("$documentDirectory/pomegranate.db")
}
