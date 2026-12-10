package com.p11powermanager

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.provider.Settings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal object Runtime {
    fun prefs(context: Context) = context.getSharedPreferences("power", Context.MODE_PRIVATE)

    fun battery(context: Context): Intent? =
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

    fun plugged(intent: Intent?): Boolean? = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)
        ?.takeIf { it >= 0 }?.let { it != 0 }

    fun power(context: Context) = plugged(battery(context))

    fun boot(context: Context) = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    fun log(context: Context, message: String) {
        val preferences = prefs(context)
        val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.KOREA).format(Date())
        val history = preferences.getString("log", "").orEmpty()
        preferences.edit().putString("log", ("$time  $message\n" + history).lineSequence().take(80).joinToString("\n")).apply()
    }

    fun request(context: Context, automatic: Boolean): Boolean {
        val service = PowerAccessibility.connected
        if (service == null) {
            log(context, "종료 실패 · 접근성 서비스가 연결되지 않았습니다.")
            return false
        }
        return service.shutdown(automatic)
    }
}
