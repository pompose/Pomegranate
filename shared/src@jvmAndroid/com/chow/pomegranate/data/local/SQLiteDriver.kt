package com.chow.pomegranate.data.local

import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver

internal actual fun platformSQLiteDriver(): SQLiteDriver = BundledSQLiteDriver()
