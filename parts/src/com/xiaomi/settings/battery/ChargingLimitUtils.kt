/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.battery

import android.content.Context
import android.provider.Settings
import java.io.File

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

    fun isSupported() = ChargingControl.isOwner && SYSFS_NODE.canWrite()

    fun isEnabled(context: Context) =
        Settings.System.getInt(context.contentResolver, SETTING_ENABLED_KEY, 0) == 1

    fun getLimit(context: Context) =
        Settings.System.getInt(context.contentResolver, SETTING_PERCENT_KEY, DEFAULT_PERCENT)
            .coerceIn(MIN_PERCENT, MAX_PERCENT)

    fun setEnabled(context: Context, enabled: Boolean): Boolean {
        val percent = getLimit(context)
        val previous = isEnabled(context)
        return ChargingControl.update(
            context, SETTING_ENABLED_KEY, if (enabled) 1 else 0,
            apply = { writeLimit(enabled, percent) },
            rollback = { writeLimit(previous, percent) },
        )
    }

    fun setLimit(context: Context, percent: Int): Boolean {
        val clamped = percent.coerceIn(MIN_PERCENT, MAX_PERCENT)
        val active = isEnabled(context)
        val previous = getLimit(context)
        return ChargingControl.update(
            context, SETTING_PERCENT_KEY, clamped,
            apply = { !active || writeLimit(true, clamped) },
            rollback = { if (active) writeLimit(true, previous) },
        )
    }

    fun restore(context: Context) = !isEnabled(context) || writeLimit(true, getLimit(context))

    private fun writeLimit(enabled: Boolean, percent: Int) =
        ChargingControl.write(SYSFS_NODE, encodeCommand(enabled, percent))

    internal fun encodeCommand(enabled: Boolean, percent: Int): Int {
        if (!enabled) return FUNC_ENDURANCE_PRO
        val clamped = percent.coerceIn(MIN_PERCENT, MAX_PERCENT)
        return (clamped shl 16) or FUNC_ENDURANCE_PRO or ENABLE_BIT
    }
}
