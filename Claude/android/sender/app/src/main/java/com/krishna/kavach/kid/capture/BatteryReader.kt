package com.krishna.kavach.kid.capture

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

/** Reads a one-shot battery snapshot (level 0-100, charging flag). */
object BatteryReader {

    data class Snapshot(val level: Int, val charging: Boolean)

    fun read(context: Context): Snapshot? {
        val intent: Intent = context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        ) ?: return null
        return snapshotFrom(intent)
    }

    /** Pure mapping of a battery intent's extras to a snapshot. */
    fun snapshotFrom(intent: Intent): Snapshot {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val percent = percent(level, scale)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return Snapshot(percent, charging)
    }

    /** level/scale → 0-100 percent, guarding against missing values. */
    fun percent(level: Int, scale: Int): Int =
        if (level < 0 || scale <= 0) -1 else (level * 100 / scale)
}
