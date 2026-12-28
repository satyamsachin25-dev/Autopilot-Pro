package com.autopilot.pro.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class AppConverters {
    @TypeConverter
    fun fromProxyProtocol(value: ProxyProtocol): String = value.name

    @TypeConverter
    fun toProxyProtocol(value: String): ProxyProtocol = ProxyProtocol.valueOf(value)

    @TypeConverter
    fun fromAgentMode(value: AgentMode): String = value.name

    @TypeConverter
    fun toAgentMode(value: String): AgentMode = AgentMode.valueOf(value)

    @TypeConverter
    fun fromEnvMode(value: EnvMode): String = value.name

    @TypeConverter
    fun toEnvMode(value: String): EnvMode = EnvMode.valueOf(value)
}

@Database(
    entities = [
        ProxyProfile::class,
        AutomationTask::class,
        ScheduleEntity::class,
        ActivityLogEntity::class
    ],
    version = 1,
    exportSchema = false
)
@TypeConverters(AppConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun appDao(): AppDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "autopilot_pro_v6.db"
                ).fallbackToDestructiveMigration().build()
                INSTANCE = instance
                instance
            }
        }
    }
}
