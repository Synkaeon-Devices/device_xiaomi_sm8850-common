/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings.battery

import android.os.Bundle
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.SeekBarPreference
import androidx.preference.SwitchPreferenceCompat
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import com.xiaomi.settings.R

class ChargingSettingsFragment :
    SettingsBasePreferenceFragment(), Preference.OnPreferenceChangeListener {

    private val limitEnabledPref by lazy {
        findPreference<SwitchPreferenceCompat>(ChargingLimitUtils.SETTING_ENABLED_KEY)!!
    }
    private val limitPercentPref by lazy {
        findPreference<SeekBarPreference>(ChargingLimitUtils.SETTING_PERCENT_KEY)!!
    }
    private val cutoffEnabledPref by lazy {
        findPreference<SwitchPreferenceCompat>(ChargingThermalUtils.ENABLED_KEY)!!
    }
    private val cutoffPref by lazy {
        findPreference<ListPreference>(ChargingThermalUtils.SETTING_KEY)!!
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.settings_charging, rootKey)

        val ctx = requireContext()
        val limitSupported = ChargingLimitUtils.isSupported()
        val limitPercent = ChargingLimitUtils.getLimit(ctx)

        limitEnabledPref.isChecked = ChargingLimitUtils.isEnabled(ctx)
        limitEnabledPref.isEnabled = limitSupported
        limitEnabledPref.onPreferenceChangeListener = this

        limitPercentPref.min = ChargingLimitUtils.MIN_PERCENT
        limitPercentPref.max = ChargingLimitUtils.MAX_PERCENT
        limitPercentPref.seekBarIncrement = 1
        limitPercentPref.showSeekBarValue = true
        limitPercentPref.updatesContinuously = false
        limitPercentPref.value = limitPercent
        limitPercentPref.summary = formatLimitSummary(limitPercent)
        limitPercentPref.isEnabled = limitSupported && limitEnabledPref.isChecked
        limitPercentPref.onPreferenceChangeListener = this

        findPreference<SwitchPreferenceCompat>(ChargingThermalUtils.SPEED_KEY)?.apply {
            isVisible = ChargingThermalUtils.supportsTopSpeed()
            isChecked = ChargingThermalUtils.isTopSpeedEnabled(ctx)
            onPreferenceChangeListener = this@ChargingSettingsFragment
        }

        val current = ChargingThermalUtils.getCutoff(ctx)
        cutoffEnabledPref.isEnabled = ChargingThermalUtils.isSupported()
        cutoffEnabledPref.isChecked = current > 0
        cutoffEnabledPref.onPreferenceChangeListener = this
        updateCutoff(current)
        cutoffPref.onPreferenceChangeListener = this
    }

    private fun updateCutoff(current: Int) {
        val target = if (current > 0) current else ChargingThermalUtils.DEFAULT_CUTOFF
        cutoffPref.value = target.toString()
        cutoffPref.isEnabled = current > 0 && cutoffEnabledPref.isEnabled
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any?): Boolean {
        val ctx = requireContext()
        if (preference.key == ChargingThermalUtils.SPEED_KEY) {
            return ChargingThermalUtils.setTopSpeed(ctx, newValue as? Boolean ?: return false)
        }
        return when (preference) {
            limitEnabledPref -> {
                val enabled = newValue as? Boolean ?: return false
                val ok = ChargingLimitUtils.setEnabled(ctx, enabled)
                if (ok) {
                    limitPercentPref.isEnabled = enabled && ChargingLimitUtils.isSupported()
                }
                ok
            }
            limitPercentPref -> {
                val percent = newValue as? Int ?: return false
                val ok = ChargingLimitUtils.setLimit(ctx, percent)
                if (ok) {
                    val clamped = percent.coerceIn(
                        ChargingLimitUtils.MIN_PERCENT,
                        ChargingLimitUtils.MAX_PERCENT,
                    )
                    limitPercentPref.summary = formatLimitSummary(clamped)
                }
                ok
            }
            cutoffEnabledPref -> {
                val enabled = newValue as? Boolean ?: return false
                val target = if (enabled) ChargingThermalUtils.DEFAULT_CUTOFF else 0
                if (!ChargingThermalUtils.setCutoff(ctx, target)) return false
                updateCutoff(target)
                true
            }
            cutoffPref -> {
                if (!cutoffEnabledPref.isChecked) return false
                val tempC = (newValue as? String)?.toIntOrNull() ?: return false
                ChargingThermalUtils.setCutoff(ctx, tempC)
            }
            else -> true
        }
    }

    private fun formatLimitSummary(percent: Int): String =
        getString(
            R.string.charging_limit_percent_summary,
            percent,
            (percent - ChargingLimitUtils.HYSTERESIS_PERCENT).coerceAtLeast(0),
        )
}
