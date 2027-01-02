/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.battery

import android.content.Context
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import java.io.File
import java.io.IOException

/**
 * Controls Xiaomi's native kernel SoC charging limit (SMART_CHG_ENDURANCE_PRO)
 * via /sys/class/xm_power/charger/smart_charge/smart_chg.
 *
 * Using SMART_CHG_ENDURANCE_PRO runs the limit loop in kernel space (5s work),
 * handles wired buck/quickchg and wireless chargers together, survives doze,
 * uses a separate "soc_limit" voter from bypass charging ("bypass"), and has
 * higher priority than smart_night. Hysteresis is fixed at 5% in the driver
 * (SMART_CHG_SOCLMT_CANCEL_DEFAULT).
 */
object ChargingLimitUtils {
    private const val TAG = "ChargingLimitUtils"
    const val SETTING_ENABLED_KEY = "charging_limit_enabled"
    const val SETTING_PERCENT_KEY = "charging_limit_percent"

    const val MIN_PERCENT = 50
    const val MAX_PERCENT = 95
    const val DEFAULT_PERCENT = 80
    const val HYSTERESIS_PERCENT = 5

    // union SMART_CHG_HEADER bitfield in mca_smart_charge.h:
    //   bit 0:     enable
    //   bit 4:     endurance_pro
    //   bits 16-23: soc_limit
    private const val FUNC_ENDURANCE_PRO = 1 shl 4
    private const val ENABLE_BIT = 1

    private val SYSFS_NODE = File("/sys/class/xm_power/charger/smart_charge/smart_chg")

    fun isSupported(): Boolean = SYSFS_NODE.exists() && SYSFS_NODE.canWrite()

    fun isEnabled(context: Context): Boolean {
        return Settings.System.getIntForUser(
            context.contentResolver,
            SETTING_ENABLED_KEY,
            0,
            UserHandle.USER_CURRENT,
        ) != 0
    }

    fun getLimit(context: Context): Int {
        return Settings.System.getIntForUser(
            context.contentResolver,
            SETTING_PERCENT_KEY,
            DEFAULT_PERCENT,
            UserHandle.USER_CURRENT,
        ).coerceIn(MIN_PERCENT, MAX_PERCENT)
    }

    fun setEnabled(context: Context, enabled: Boolean): Boolean {
        val percent = getLimit(context)
        val written = writeNode(encodeCommand(enabled, percent))
        if (written) {
            Settings.System.putIntForUser(
                context.contentResolver,
                SETTING_ENABLED_KEY,
                if (enabled) 1 else 0,
                UserHandle.USER_CURRENT,
            )
            Log.i(TAG, "Charging limit ${if (enabled) "enabled at $percent%" else "disabled"}")
        }
        return written
    }

    fun setLimit(context: Context, percent: Int): Boolean {
        val clamped = percent.coerceIn(MIN_PERCENT, MAX_PERCENT)
        if (isEnabled(context)) {
            if (!writeNode(encodeCommand(true, clamped))) {
                return false
            }
            Log.i(TAG, "Updated active charging limit to $clamped%")
        }
        Settings.System.putIntForUser(
            context.contentResolver,
            SETTING_PERCENT_KEY,
            clamped,
            UserHandle.USER_CURRENT,
        )
        return true
    }

    fun restore(context: Context) {
        if (!SYSFS_NODE.exists()) return
        if (isEnabled(context)) {
            val percent = getLimit(context)
            Log.i(TAG, "Restoring charging limit: $percent%")
            writeNode(encodeCommand(true, percent))
        }
    }

    internal fun encodeCommand(enabled: Boolean, percent: Int): Int {
        if (!enabled) return FUNC_ENDURANCE_PRO
        val clamped = percent.coerceIn(MIN_PERCENT, MAX_PERCENT)
        return (clamped shl 16) or FUNC_ENDURANCE_PRO or ENABLE_BIT
    }

    private fun writeNode(value: Int): Boolean {
        return try {
            SYSFS_NODE.writeText(value.toString())
            true
        } catch (e: IOException) {
            Log.e(TAG, "Failed to write $SYSFS_NODE=$value (0x${value.toString(16)})", e)
            false
        }
    }
}
