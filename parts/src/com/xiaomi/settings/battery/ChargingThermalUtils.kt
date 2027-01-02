/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.battery

import android.content.Context
import android.os.Build
import android.provider.Settings
import java.io.File

object ChargingThermalUtils {
    private const val TAG = "ChargingThermalUtils"
    const val ENABLED_KEY = "charging_temp_cutoff_enabled"
    const val DEFAULT_CUTOFF = 42
    private val targets = setOf(38, 40, 42, 44, 45)

    // Keep the original setting as the only persisted state. Zero releases the cap.
    const val SETTING_KEY = "charging_temp_cutoff"
    private val SYSFS_NODE = File("/sys/class/xm_power/charger/charger_thermal/charge_temp_cutoff")

    const val SPEED_KEY = "charging_top_speed"
    private val speedNode = File("/sys/devices/virtual/thermal/thermal_message/charger_temp")

    fun supportsTopSpeed() =
        ChargingControl.isOwner && Build.DEVICE == "myron" && speedNode.canWrite()

    fun isTopSpeedEnabled(context: Context): Boolean =
        context.getSharedPreferences(TAG, Context.MODE_PRIVATE).getBoolean(SPEED_KEY, false)

    fun setTopSpeed(context: Context, enabled: Boolean): Boolean {
        if (!supportsTopSpeed()) return false
        // mi_thermald uses 6–8 for the highest skin temperature profile.
        if (!ChargingControl.write(speedNode, if (enabled) 6 else 0)) return false
        context.getSharedPreferences(TAG, Context.MODE_PRIVATE)
            .edit().putBoolean(SPEED_KEY, enabled).apply()
        return true
    }

    fun isSupported() = ChargingControl.isOwner && SYSFS_NODE.canWrite()

    fun getCutoff(context: Context) =
        Settings.System.getInt(context.contentResolver, SETTING_KEY, 0)
            .takeIf { it in targets } ?: 0

    fun setCutoff(context: Context, tempC: Int): Boolean {
        if (tempC != 0 && tempC !in targets) return false
        val previous = getCutoff(context)
        return ChargingControl.update(
            context, SETTING_KEY, tempC,
            apply = { ChargingControl.write(SYSFS_NODE, tempC) },
            rollback = { ChargingControl.write(SYSFS_NODE, previous) },
        )
    }

    fun restoreCutoff(context: Context): Boolean {
        val saved = getCutoff(context)
        return saved == 0 || ChargingControl.write(SYSFS_NODE, saved)
    }

    fun restoreSpeed(context: Context) =
        Build.DEVICE != "myron" || !isTopSpeedEnabled(context) || ChargingControl.write(speedNode, 6)
}
