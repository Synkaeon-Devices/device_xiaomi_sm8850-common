/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.battery

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.xiaomi.settings.R
import com.xiaomi.settings.battery.BypassChargingUtils.Availability

class BypassChargingTileService : TileService() {

    private var receiverRegistered = false
    private val voteListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        updateTile()
    }
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            updateTile()
        }
    }

    override fun onStartListening() {
        super.onStartListening()
        if (!receiverRegistered) {
            registerReceiver(
                batteryReceiver,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                Context.RECEIVER_NOT_EXPORTED,
            )
            BypassChargingUtils.prefs(this).registerOnSharedPreferenceChangeListener(voteListener)
            receiverRegistered = true
        }
        updateTile()
    }

    override fun onStopListening() {
        if (receiverRegistered) {
            BypassChargingUtils.prefs(this).unregisterOnSharedPreferenceChangeListener(voteListener)
            unregisterReceiver(batteryReceiver)
            receiverRegistered = false
        }
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        if (BypassChargingUtils.isBypassEnabled(this)) {
            BypassChargingUtils.disableIfActive(this, "tile")
        } else {
            BypassChargingUtils.enable(this)
        }
        updateTile()
    }

    private fun updateTile() {
        if (!BypassChargingUtils.isSupported()) {
            renderTile(Tile.STATE_UNAVAILABLE, R.string.bypass_charging_unavailable)
            return
        }
        if (BypassChargingUtils.isBypassEnabled(this)) {
            renderTile(Tile.STATE_ACTIVE, R.string.bypass_charging_on)
            return
        }
        when (BypassChargingUtils.availability(this)) {
            Availability.READY -> renderTile(Tile.STATE_INACTIVE, R.string.bypass_charging_off)
            Availability.UNPLUGGED -> renderTile(Tile.STATE_UNAVAILABLE, R.string.bypass_charging_plug_in)
            Availability.LOW -> renderTile(Tile.STATE_UNAVAILABLE, R.string.bypass_charging_low_battery)
            Availability.UNKNOWN -> renderTile(Tile.STATE_UNAVAILABLE, R.string.bypass_charging_unavailable)
        }
    }

    private fun renderTile(state: Int, subtitleRes: Int) {
        val tile = qsTile ?: return
        tile.label = getString(R.string.bypass_charging_tile_label)
        tile.state = state
        tile.subtitle = getString(subtitleRes)
        tile.updateTile()
    }
}
