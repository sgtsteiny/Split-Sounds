package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "app_route_rules")
data class AppRouteRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val packageName: String,
    val appLabel: String,
    val targetDeviceName: String,
    val targetDeviceType: String,
    val targetVolumePercent: Int = 80,
    val isEnabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "sound_profiles")
data class SoundProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val subtitle: String,
    val iconKey: String,
    val mediaVolume: Int,
    val ringVolume: Int,
    val notificationVolume: Int,
    val alarmVolume: Int,
    val preferredDeviceName: String,
)
