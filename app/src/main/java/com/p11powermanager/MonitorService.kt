package com.p11powermanager

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

internal class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (Runtime.prefs(context).getBoolean("boot", true)) MonitorService.start(context)
    }
}

internal class MonitorService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val preferences by lazy { Runtime.prefs(this) }
    private val alarms by lazy { getSystemService(AlarmManager::class.java) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val alarmIntent by lazy {
        PendingIntent.getService(this, 1, Intent(this, javaClass).setAction(TICK), PendingIntent.FLAG_IMMUTABLE)
    }
    private lateinit var countdown: Countdown
    private var status = ""
    private var boot = -1
    private var unknownRetries = 0
    private val tick = Runnable { update() }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val power = when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> true
                Intent.ACTION_POWER_DISCONNECTED -> Runtime.power(context) ?: false
                else -> Runtime.plugged(intent)
            }
            update(power)
        }
    }

    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "전원 감시", NotificationManager.IMPORTANCE_LOW))
        startForeground(ID, notification("외부 전력 상태 확인 중"))
        boot = Runtime.boot(this)
        val sameBoot = boot >= 0 && boot == preferences.getInt("stateBoot", -1)
        countdown = Countdown(
            if (sameBoot && preferences.contains("powered")) preferences.getBoolean("powered", false) else null,
            if (sameBoot) preferences.getLong("deadline", -1).takeIf { it >= 0 } else null
        )
        registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CANCEL || !preferences.getBoolean("auto", false)) {
            val hadTimer = countdown.deadline != null
            countdown.cancel()
            val cancelled = PowerAccessibility.connected?.cancelAutomatic("사용자가 자동 종료를 취소했습니다.") == true
            if (hadTimer || cancelled) {
                status = "사용자가 자동 종료를 취소했습니다."
                Runtime.log(this, status)
            }
        }
        update()
        return START_STICKY
    }

    private fun update(power: Boolean? = Runtime.power(this)) {
        if (power == true) PowerAccessibility.connected?.cancelAutomatic("전력이 재공급되었습니다.")
        val now = SystemClock.elapsedRealtime()
        val previous = countdown.deadline
        val enabled = preferences.getBoolean("auto", false)
        countdown.observe(power, enabled, now, preferences.getInt("delay", 600) * 1000L)
        val next = countdown.deadline
        if (next != previous) {
            unknownRetries = 0
            status = if (next != null) "외부 전력 차단 · 자동 종료 예약"
                else if (power == true) "전력 재공급 · 자동 종료 취소" else "자동 종료 취소"
            Runtime.log(this, status)
        }
        if (next != null && now >= next) {
            val currentPower = Runtime.power(this)
            when {
                countdown.consume(now, currentPower) -> {
                    status = "자동 종료 요청"
                    if (persist(durable = true)) {
                        Runtime.log(this, status)
                        if (!Runtime.request(this, true)) status = "자동 종료를 시작하지 못했습니다. 작동 기록을 확인하세요."
                    } else {
                        status = "종료 예약 상태를 저장하지 못해 종료를 중단했습니다."
                        Runtime.log(this, status)
                    }
                }
                currentPower == true -> {
                    countdown.observe(true, enabled, now, 0)
                    status = "전력 재공급 · 자동 종료 취소"
                    Runtime.log(this, status)
                }
                ++unknownRetries >= 5 -> {
                    countdown.cancel()
                    status = "외부 전력 상태를 확인할 수 없어 종료를 중단했습니다."
                    Runtime.log(this, status)
                }
            }
        }
        persist()
        handler.removeCallbacks(tick)
        val deadline = countdown.deadline
        if (deadline == null) alarms.cancel(alarmIntent)
        else {
            if (deadline != previous || now >= deadline || scheduled != deadline) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    if (deadline > now) deadline else now + 1000, alarmIntent)
            }
            handler.postDelayed(tick, (deadline - now).takeIf { it > 0 }?.coerceAtMost(1000) ?: 1000)
        }
        scheduled = deadline
        notifications.notify(ID, notification(deadline?.let { "자동 종료까지 ${remaining(it)}" }
            ?: when (power) {
                true -> "외부 전력 공급 중"
                false -> "외부 전력 차단"
                null -> "외부 전력 확인 불가"
            }))
    }

    private var scheduled: Long? = null

    private fun persist(durable: Boolean = false): Boolean {
        val edit = preferences.edit()
            .putInt("stateBoot", boot)
            .putLong("deadline", countdown.deadline ?: -1)
        if (status.isNotEmpty()) edit.putString("status", status)
        countdown.powered?.let { edit.putBoolean("powered", it) }
        if (durable) return edit.commit()
        edit.apply()
        return true
    }

    private fun notification(message: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val builder = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.power)
            .setContentTitle("P11 Power Manager").setContentText(message).setContentIntent(open)
            .setOngoing(true).setOnlyAlertOnce(true)
        if (::countdown.isInitialized && countdown.deadline != null) {
            val cancel = PendingIntent.getService(this, 2, Intent(this, javaClass).setAction(CANCEL), PendingIntent.FLAG_IMMUTABLE)
            builder.addAction(Notification.Action.Builder(null, "자동 종료 취소", cancel).build())
        }
        return builder.build()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        unregisterReceiver(receiver)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?) = null

    companion object {
        private const val CHANNEL = "monitor"
        private const val ID = 1
        private const val TICK = "tick"
        const val CANCEL = "cancel"

        fun start(context: Context, action: String? = null) {
            context.startForegroundService(Intent(context, MonitorService::class.java).setAction(action))
        }

        fun remaining(deadline: Long): String {
            val seconds = ((deadline - SystemClock.elapsedRealtime() + 999) / 1000).coerceAtLeast(0)
            return "${seconds / 60}분 ${seconds % 60}초"
        }
    }
}
