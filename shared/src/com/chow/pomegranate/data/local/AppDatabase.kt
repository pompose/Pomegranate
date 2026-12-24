package com.chow.pomegranate.data.local

import androidx.room3.AutoMigration
import androidx.room3.ConstructedBy
import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import androidx.sqlite.SQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

/** 应用数据库。 */
@Database(
    entities = [
        AppPreferenceEntity::class,
        OtpAccountEntity::class,
        UserEntity::class,
        ExtracurricularSessionEntity::class,
        AcademicSnapshotEntity::class,
    ],
    version = 2,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
    /** 返回应用偏好 DAO。 */
    abstract fun preferenceDao(): AppPreferenceDao

    /** 返回 OTP 账户 DAO。 */
    abstract fun otpAccountDao(): OtpAccountDao

    /** 返回用户 DAO。 */
    abstract fun userDao(): UserDao

    /** 返回第二课堂会话 DAO。 */
    abstract fun extracurricularSessionDao(): ExtracurricularSessionDao

    abstract fun academicSnapshotDao(): AcademicSnapshotDao
}

/** Room 生成的数据库构造器。 */
@Suppress("NO_ACTUAL_FOR_EXPECT")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}

/** 返回应用数据库。 */
fun createAppDatabase(): AppDatabase = platformDatabaseBuilder().openDatabase()

internal fun RoomDatabase.Builder<AppDatabase>.openDatabase(): AppDatabase = this
    .setDriver(platformSQLiteDriver())
    .setOpenFailureHandler { error ->
        // 正常返回会让 Room 自动重试。保留原异常和数据库，由用户决定何时重试。
        println("Room open failed: ${DatabaseFailure.classify(error)}")
        throw error
    }
    .setQueryCoroutineContext(Dispatchers.IO)
    .build()

internal expect fun platformSQLiteDriver(): SQLiteDriver

/** 返回当前平台的数据库构建器。 */
expect fun platformDatabaseBuilder(): RoomDatabase.Builder<AppDatabase>
