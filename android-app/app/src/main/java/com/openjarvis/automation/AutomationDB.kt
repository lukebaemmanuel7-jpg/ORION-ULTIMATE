package com.openjarvis.automation

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

@Entity(tableName = "automations")
data class AutomationEntity(
    @PrimaryKey val id: String,
    val name: String,
    val command: String,
    val scheduleType: String,
    val scheduleHour: Int = 0,
    val scheduleMinute: Int = 0,
    val scheduleDayOfWeek: Int = 0,
    val scheduleIntervalMs: Long = 0,
    val scheduleAtMs: Long = 0,
    val enabled: Boolean = true,
    val lastRun: Long? = null,
    val lastResult: String? = null,
    val runCount: Int = 0
)

fun AutomationEntity.toAutomation(): AutomationManager.Automation {
    val schedule = when (scheduleType) {
        "DAILY" -> AutomationManager.AutomationSchedule.Daily(scheduleHour, scheduleMinute)
        "WEEKLY" -> AutomationManager.AutomationSchedule.Weekly(scheduleDayOfWeek, scheduleHour, scheduleMinute)
        "INTERVAL" -> AutomationManager.AutomationSchedule.Interval(scheduleIntervalMs.coerceAtLeast(1L))
        else -> AutomationManager.AutomationSchedule.Once(scheduleAtMs)
    }
    return AutomationManager.Automation(
        id = id,
        name = name,
        command = command,
        schedule = schedule,
        enabled = enabled,
        lastRun = lastRun,
        lastResult = lastResult,
        runCount = runCount
    )
}

fun AutomationManager.Automation.toEntity(): AutomationEntity {
    var type = "ONCE"
    var hour = 0
    var minute = 0
    var day = 0
    var interval = 0L
    var at = 0L
    when (val s = schedule) {
        is AutomationManager.AutomationSchedule.Daily -> {
            type = "DAILY"; hour = s.hour; minute = s.minute
        }
        is AutomationManager.AutomationSchedule.Weekly -> {
            type = "WEEKLY"; day = s.dayOfWeek; hour = s.hour; minute = s.minute
        }
        is AutomationManager.AutomationSchedule.Interval -> {
            type = "INTERVAL"; interval = s.intervalMs
        }
        is AutomationManager.AutomationSchedule.Once -> {
            type = "ONCE"; at = s.atMs
        }
    }
    return AutomationEntity(
        id = id,
        name = name,
        command = command,
        scheduleType = type,
        scheduleHour = hour,
        scheduleMinute = minute,
        scheduleDayOfWeek = day,
        scheduleIntervalMs = interval,
        scheduleAtMs = at,
        enabled = enabled,
        lastRun = lastRun,
        lastResult = lastResult,
        runCount = runCount
    )
}

@Dao
interface AutomationDao {
    @Query("SELECT * FROM automations ORDER BY name")
    suspend fun getAll(): List<AutomationEntity>

    @Query("SELECT * FROM automations WHERE id = :id")
    suspend fun getById(id: String): AutomationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(automation: AutomationEntity)

    @Update
    suspend fun update(automation: AutomationEntity)

    @Query("DELETE FROM automations WHERE id = :id")
    suspend fun delete(id: String)
}

@Database(entities = [AutomationEntity::class], version = 2, exportSchema = false)
abstract class AutomationDB : RoomDatabase() {
    abstract fun automationDao(): AutomationDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: androidx.sqlite.db.SupportSQLiteDatabase) {
                database.execSQL(
                    "ALTER TABLE automations ADD COLUMN scheduleAtMs INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        @Volatile private var INSTANCE: AutomationDB? = null

        fun getInstance(context: Context): AutomationDB {
            return INSTANCE ?: synchronized(this) {
                Room.databaseBuilder(
                    context.applicationContext,
                    AutomationDB::class.java,
                    "automations.db"
                ).addMigrations(MIGRATION_1_2)
                    .build().also { INSTANCE = it }
            }
        }
    }
}

class AutomationWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString("automation_id") ?: return Result.failure()
        return try {
            val dao = AutomationDB.getInstance(applicationContext).automationDao()
            val entity = dao.getById(id) ?: return Result.failure()
            dao.update(entity.copy(
                lastRun = System.currentTimeMillis(),
                lastResult = "success",
                runCount = entity.runCount + 1
            ))
            Result.success()
        } catch (_: Exception) {
            Result.failure()
        }
    }
}
