/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.battery

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import java.io.File
import java.io.IOException

internal object ChargingControl {
    private const val TAG = "ChargingControl"

    // The MCA nodes are device-wide. Only the system user's settings drive them.
    val isOwner get() = Process.myUserHandle() == UserHandle.SYSTEM

    fun restore(context: Context) {
        if (!isOwner) return
        val app = context.applicationContext
        val main = Handler(Looper.getMainLooper())

        // A late driver or init permission change must not cause the other
        // controls to be replayed. Re-read the preference on each attempt.
        fun restoreOne(attempts: Int = 5, apply: () -> Boolean) {
            if (!apply() && attempts > 1) {
                main.postDelayed({ restoreOne(attempts - 1, apply) }, 3000L)
            }
        }
        restoreOne { ChargingThermalUtils.restoreCutoff(app) }
        restoreOne { ChargingLimitUtils.restore(app) }
        restoreOne { ChargingThermalUtils.restoreSpeed(app) }
    }

    fun write(node: File, value: Int): Boolean {
        if (!isOwner) return false
        return try {
            node.writeText(value.toString())
            true
        } catch (e: IOException) {
            Log.e(TAG, "Failed to write $node=$value", e)
            false
        }
    }

    fun update(
        context: Context,
        key: String,
        value: Int,
        apply: () -> Boolean,
        rollback: () -> Unit,
    ): Boolean {
        if (!isOwner || !apply()) return false
        try {
            if (Settings.System.putInt(context.contentResolver, key, value)) return true
        } catch (e: SecurityException) {
            Log.e(TAG, "Failed to save $key", e)
        }
        rollback()
        return false
    }
}
