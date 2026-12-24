package com.chow.pomegranate.data.local

import kotlinx.coroutines.CancellationException

/** 仅向界面和日志传递分类，不暴露 SQL、文件路径或用户数据。 */
internal enum class DatabaseFailure {
    Migration, Corrupt, Storage, Busy, Unknown;

    companion object {
        fun classify(error: Throwable): DatabaseFailure {
            var cause: Throwable? = error
            repeat(12) {
                val current = cause ?: return Unknown
                if (current is CancellationException) throw current
                val message = current.message.orEmpty().lowercase()
                when {
                    "sqlite_full" in message || "disk is full" in message ||
                        "no space left" in message || "sqlite_cantopen" in message ||
                        "sqlite_ioerr" in message || "unable to open database file" in message -> return Storage
                    "sqlite_busy" in message || "sqlite_locked" in message ||
                        "database is locked" in message -> return Busy
                    "sqlite_corrupt" in message || "sqlite_notadb" in message ||
                        "not a database" in message || "disk image is malformed" in message -> return Corrupt
                    "migration" in message || "integrity" in message ||
                        "schema" in message -> return Migration
                }
                cause = current.cause
            }
            return Unknown
        }
    }
}
