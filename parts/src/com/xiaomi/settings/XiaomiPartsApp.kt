/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xiaomi.settings

import android.app.Application
import android.os.Process
import android.os.UserHandle
import com.xiaomi.settings.battery.BypassChargingUtils

class XiaomiPartsApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (Process.myUserHandle() == UserHandle.SYSTEM) {
            BypassChargingUtils.restoreBatteryMonitor(this)
        }
    }
}
