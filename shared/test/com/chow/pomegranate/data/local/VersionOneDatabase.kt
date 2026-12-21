package com.chow.pomegranate.data.local

import androidx.sqlite.SQLiteDriver
import androidx.sqlite.execSQL

/** Version 1 schema and saved data for Room migration tests on both drivers. */
internal fun SQLiteDriver.createVersionOneDatabase(path: String) {
    open(path).use { db ->
        db.execSQL("CREATE TABLE app_preferences (`key` TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL)")
        db.execSQL("CREATE TABLE otp_accounts (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, issuer TEXT NOT NULL, accountName TEXT NOT NULL, secret TEXT NOT NULL, digits INTEGER NOT NULL, periodSeconds INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE users (userId TEXT NOT NULL PRIMARY KEY, secondClassroomPassword TEXT NOT NULL, cookies TEXT NOT NULL, isActive INTEGER NOT NULL, savedAt INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE extracurricular_sessions (userId TEXT NOT NULL PRIMARY KEY, sessionId TEXT NOT NULL, password TEXT NOT NULL)")
        db.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
        db.execSQL("INSERT INTO room_master_table VALUES (42, 'dfa70ad137fd05bce68c7054198a638f')")
        db.execSQL("INSERT INTO app_preferences VALUES ('existing-preference', 'kept')")
        db.execSQL("INSERT INTO users VALUES ('saved-user', '', '', 1, 1)")
        db.execSQL("PRAGMA user_version = 1")
    }
}
