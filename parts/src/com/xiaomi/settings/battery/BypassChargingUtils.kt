/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.battery

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import java.io.File
import java.io.IOException

object BypassChargingUtils {
    private const val TAG = "BypassChargingUtils"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_BOOT = "boot"
    private const val KEY_RELEASING = "releasing"
    private const val MIN_BATTERY_LEVEL = 10
    private const val RETRY_MS = 5000L

    private val primary = File("/sys/class/xm_power/charger/charge_interface/charge_enable")
    private val fallback = File("/sys/devices/platform/soc/soc:mca_charge_interface/charge_enable")
    private val node get() = if (primary.exists()) primary else fallback
    private val main = Handler(Looper.getMainLooper())
    private var monitor: BroadcastReceiver? = null
    private var retry: Runnable? = null

    enum class Availability { READY, UNPLUGGED, LOW, UNKNOWN }

    // Only the buck and wired quick-charge drivers implement set_charge_enable.
    internal fun availability(plugged: Int, level: Int, scale: Int): Availability {
        if (plugged != BatteryManager.BATTERY_PLUGGED_AC &&
            plugged != BatteryManager.BATTERY_PLUGGED_USB) return Availability.UNPLUGGED
        if (scale <= 0 || level !in 0..scale) return Availability.UNKNOWN
        if (level * 100L < MIN_BATTERY_LEVEL * scale.toLong()) return Availability.LOW
        return Availability.READY
    }

    private fun availability(intent: Intent?) = availability(
        intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0,
        intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1,
        intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1,
    )

    fun availability(context: Context) = availability(
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    )

    fun isSupported() = Process.myUserHandle() == UserHandle.SYSTEM && node.canWrite()

    internal fun prefs(context: Context) =
        context.getSharedPreferences("bypass_charging", Context.MODE_PRIVATE)

    // Aggregate charge_enable also reflects the SoC limit and pump handovers.
    // Track only our own vote. All callbacks run on the application main thread.
    fun isBypassEnabled(context: Context) = prefs(context).getBoolean(KEY_ENABLED, false)

    private fun bootCount(context: Context) =
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    fun restoreBatteryMonitor(context: Context) {
        if (!isBypassEnabled(context)) return
        val state = prefs(context)
        val boot = bootCount(context)
        if (boot >= 0 && state.contains(KEY_BOOT) && state.getInt(KEY_BOOT, -1) != boot) {
            // Kernel votes never survive a reboot. Leave the new session alone.
            state.edit().clear().apply()
            return
        }
        if (boot < 0 || !state.contains(KEY_BOOT) || state.getBoolean(KEY_RELEASING, false) ||
            availability(context) != Availability.READY) {
            disableIfActive(context, "restoring interrupted session")
        } else {
            startBatteryMonitor(context)
        }
    }

    fun enable(context: Context) {
        if (!isSupported() || isBypassEnabled(context) || availability(context) != Availability.READY)
            return

        // Record a pending rollback before MCA fans the write out to multiple drivers.
        val state = prefs(context)
        val saved = state.edit()
            .putInt(KEY_BOOT, bootCount(context))
            .putBoolean(KEY_ENABLED, true)
            .putBoolean(KEY_RELEASING, true)
            .commit()
        if (!saved) {
            state.edit().clear().apply()
            return
        }
        if (!writeVote(true)) {
            disableIfActive(context, "partial vote")
            return
        }
        state.edit().remove(KEY_RELEASING).apply()
        startBatteryMonitor(context)
    }

    fun disableIfActive(context: Context, reason: String) {
        if (Process.myUserHandle() != UserHandle.SYSTEM || !isBypassEnabled(context)) return
        val app = context.applicationContext
        retry?.let { main.removeCallbacks(it) }
        retry = null
        if (!writeVote(false)) {
            prefs(app).edit().putBoolean(KEY_RELEASING, true).apply()
            val task = Runnable { disableIfActive(app, "retry") }
            retry = task
            main.postDelayed(task, RETRY_MS)
            return
        }
        Log.i(TAG, "Released bypass vote ($reason)")
        prefs(app).edit().clear().apply()
        monitor?.let { app.unregisterReceiver(it) }
        monitor = null
    }

    private fun startBatteryMonitor(context: Context) {
        if (monitor != null) return
        val app = context.applicationContext
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val state = availability(intent)
                if (state != Availability.READY) disableIfActive(app, state.name)
            }
        }
        monitor = receiver
        app.registerReceiver(
            receiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            Context.RECEIVER_NOT_EXPORTED,
        )
    }

    private fun writeVote(enabled: Boolean): Boolean {
        val target = node
        val command = if (enabled) "bypass all 0" else "bypass all 1"
        return try {
            target.writeText(command)
            true
        } catch (e: IOException) {
            Log.e(TAG, "Failed to write '$command' to $target", e)
            false
        }
    }
}
