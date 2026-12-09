package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AppRouteRuleDao {
    @Query("SELECT * FROM app_route_rules ORDER BY createdAt DESC")
    fun observeAllRules(): Flow<List<AppRouteRuleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRule(rule: AppRouteRuleEntity): Long

    @Update
    suspend fun updateRule(rule: AppRouteRuleEntity)

    @Query("DELETE FROM app_route_rules WHERE id = :id")
    suspend fun deleteRuleById(id: Long)
}

@Dao
interface SoundProfileDao {
    @Query("SELECT * FROM sound_profiles ORDER BY id ASC")
    fun observeAllProfiles(): Flow<List<SoundProfileEntity>>

    @Query("SELECT COUNT(*) FROM sound_profiles")
    suspend fun countProfiles(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProfile(profile: SoundProfileEntity): Long

    @Query("DELETE FROM sound_profiles WHERE id = :id")
    suspend fun deleteProfileById(id: Long)
}

@Database(
    entities = [AppRouteRuleEntity::class, SoundProfileEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class SplitSoundsDatabase : RoomDatabase() {
    abstract fun appRouteRuleDao(): AppRouteRuleDao
    abstract fun soundProfileDao(): SoundProfileDao

    companion object {
        @Volatile
        private var instance: SplitSoundsDatabase? = null

        fun getInstance(context: Context): SplitSoundsDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SplitSoundsDatabase::class.java,
                    "split_sounds.db",
                ).build().also { instance = it }
            }
        }
    }
}

class SplitSoundsLocalRepository(
    private val ruleDao: AppRouteRuleDao,
    private val profileDao: SoundProfileDao,
) {
    val rules: Flow<List<AppRouteRuleEntity>> = ruleDao.observeAllRules()
    val profiles: Flow<List<SoundProfileEntity>> = profileDao.observeAllProfiles()

    suspend fun ensureDefaultProfiles() {
        if (profileDao.countProfiles() == 0) {
            val defaults = listOf(
                SoundProfileEntity(
                    name = "BT Music + Quiet Phone",
                    subtitle = "High media, subtle phone notifications",
                    iconKey = "headphones",
                    mediaVolume = 85,
                    ringVolume = 40,
                    notificationVolume = 25,
                    alarmVolume = 80,
                    preferredDeviceName = "Bluetooth",
                ),
                SoundProfileEntity(
                    name = "Driving Split",
                    subtitle = "Max navigation/media, clear calls & alerts",
                    iconKey = "car",
                    mediaVolume = 95,
                    ringVolume = 80,
                    notificationVolume = 60,
                    alarmVolume = 90,
                    preferredDeviceName = "Bluetooth",
                ),
                SoundProfileEntity(
                    name = "Desk Speaker",
                    subtitle = "Balanced room audio on phone speaker",
                    iconKey = "speaker",
                    mediaVolume = 65,
                    ringVolume = 55,
                    notificationVolume = 50,
                    alarmVolume = 85,
                    preferredDeviceName = "Phone Speaker",
                ),
                SoundProfileEntity(
                    name = "Night Focus",
                    subtitle = "Soft media, muted alerts, alarm protected",
                    iconKey = "night",
                    mediaVolume = 35,
                    ringVolume = 0,
                    notificationVolume = 0,
                    alarmVolume = 90,
                    preferredDeviceName = "Phone Speaker",
                ),
            )
            defaults.forEach { profileDao.insertProfile(it) }
        }
    }

    suspend fun saveRule(rule: AppRouteRuleEntity) {
        if (rule.id == 0L) ruleDao.insertRule(rule) else ruleDao.updateRule(rule)
    }

    suspend fun toggleRule(rule: AppRouteRuleEntity, enabled: Boolean) {
        ruleDao.updateRule(rule.copy(isEnabled = enabled))
    }

    suspend fun deleteRule(id: Long) = ruleDao.deleteRuleById(id)

    suspend fun saveProfile(profile: SoundProfileEntity) = profileDao.insertProfile(profile)

    suspend fun deleteProfile(id: Long) = profileDao.deleteProfileById(id)
}
