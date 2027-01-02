/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings

import android.app.Application
import com.xiaomi.settings.battery.BypassChargingUtils
import com.xiaomi.settings.battery.ChargingControl

class XiaomiPartsApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (ChargingControl.isOwner) {
            BypassChargingUtils.restoreBatteryMonitor(this)
        }
    }
}
