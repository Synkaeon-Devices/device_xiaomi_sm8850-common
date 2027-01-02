/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.battery

import android.content.Context
import android.os.Build
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import java.io.File
import java.io.IOException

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

    fun supportsTopSpeed(): Boolean = Build.DEVICE == "myron" && speedNode.canWrite()

    fun isTopSpeedEnabled(context: Context): Boolean =
        context.getSharedPreferences(TAG, Context.MODE_PRIVATE).getBoolean(SPEED_KEY, false)

    fun setTopSpeed(context: Context, enabled: Boolean): Boolean {
        if (!supportsTopSpeed()) return false
        // mi_thermald uses 6–8 for the highest skin temperature profile.
        try {
            speedNode.writeText(if (enabled) "6" else "0")
        } catch (e: IOException) {
            Log.e(TAG, "Failed to set charging speed", e)
            return false
        }
        context.getSharedPreferences(TAG, Context.MODE_PRIVATE)
            .edit().putBoolean(SPEED_KEY, enabled).apply()
        return true
    }

    fun isSupported(): Boolean = SYSFS_NODE.exists() && SYSFS_NODE.canWrite()

    fun getCutoff(context: Context): Int {
        return Settings.System.getIntForUser(
            context.contentResolver,
            SETTING_KEY,
            0,
            UserHandle.USER_CURRENT,
        ).takeIf { it in targets } ?: 0
    }

    fun setCutoff(context: Context, tempC: Int): Boolean {
        if (tempC != 0 && tempC !in targets) return false
        val written = writeNode(tempC)
        if (written) {
            Settings.System.putIntForUser(
                context.contentResolver,
                SETTING_KEY,
                tempC,
                UserHandle.USER_CURRENT,
            )
        }
        return written
    }

    fun restore(context: Context) {
        if (isTopSpeedEnabled(context)) setTopSpeed(context, true)
        if (!SYSFS_NODE.exists()) return
        val saved = getCutoff(context)
        if (saved > 0) {
            Log.i(TAG, "Restoring charging cutoff temperature: $saved C")
            writeNode(saved)
        }
    }

    private fun writeNode(tempC: Int): Boolean {
        return try {
            SYSFS_NODE.writeText(tempC.toString())
            true
        } catch (e: IOException) {
            Log.e(TAG, "Failed to write $SYSFS_NODE=$tempC", e)
            false
        }
    }
}
