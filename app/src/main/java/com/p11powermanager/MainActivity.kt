package com.p11powermanager

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val preferences by lazy { Runtime.prefs(this) }
    private val handler = Handler(Looper.getMainLooper())
    private val pageBackground = Color.rgb(12, 18, 25)
    private val panel = Color.rgb(25, 36, 48)
    private val muted = Color.rgb(174, 191, 207)
    private val accent = Color.rgb(97, 226, 188)
    private lateinit var power: TextView
    private lateinit var battery: TextView
    private lateinit var remaining: TextView
    private lateinit var status: TextView
    private lateinit var access: Button
    private lateinit var optimization: Button
    private lateinit var delay: Button
    private lateinit var cancel: Button
    private lateinit var log: TextView
    private val refresh = object : Runnable {
        override fun run() {
            render()
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.statusBarColor = pageBackground
        window.navigationBarColor = pageBackground
        val body = column().apply { setPadding(dp(20), dp(18), dp(20), dp(26)) }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(pageBackground)
            isFillViewport = true
            addView(body)
        })
        body.addView(label("P11 Power Manager", 30, Color.WHITE, true))
        val overview = section(body)
        power = label("", 25, accent, true).also(overview::addView)
        battery = label("", 17, muted).also(overview::addView)
        remaining = label("", 26, Color.WHITE, true).also(overview::addView)
        status = label("", 15, muted).also(overview::addView)
        cancel = button(overview, "자동 종료 취소") { MonitorService.start(this, MonitorService.CANCEL) }

        val settings = section(body)
        toggle(settings, "자동 전원 종료", "auto", false) { MonitorService.start(this) }
        delay = button(settings, "") { editDelay() }
        toggle(settings, "부팅 후 자동 실행", "boot", true) {}
        access = button(settings, "") { openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
        optimization = button(settings, "") { openSettings(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) }

        val actions = section(body)
        button(actions, "홈 화면에 즉시 종료 바로가기 추가") { pinShortcut() }
        button(actions, "즉시 전원 종료") {
            if (!Runtime.request(this, false)) toast("종료 요청 실패 · 접근성 설정 또는 작동 기록을 확인하세요.")
        }.apply {
            backgroundTintList = ColorStateList.valueOf(Color.rgb(124, 42, 52))
            setTextColor(Color.WHITE)
        }

        val history = section(body)
        history.addView(label("작동 기록", 20, Color.WHITE, true))
        log = label("", 14, muted).also(history::addView)
    }

    override fun onResume() {
        super.onResume()
        MonitorService.start(this)
        handler.post(refresh)
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }

    private fun render() {
        val snapshot = Runtime.battery(this)
        power.text = when (Runtime.plugged(snapshot)) {
            true -> "외부 전력 공급 중"
            false -> "외부 전력 차단"
            null -> "외부 전력 확인 중"
        }
        val level = snapshot?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = snapshot?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        battery.text = if (level >= 0 && scale > 0) "배터리 ${100L * level / scale}%" else "배터리 확인 중"
        val deadline = preferences.getLong("deadline", -1)
        remaining.text = if (deadline >= 0) "종료까지 ${MonitorService.remaining(deadline)}" else "예약된 자동 종료 없음"
        cancel.isEnabled = deadline >= 0
        status.text = preferences.getString("status", "").orEmpty()
        access.text = if (PowerAccessibility.connected != null) "접근성 서비스 · 연결됨" else "접근성 서비스 · 활성화 필요"
        val exempt = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        optimization.text = if (exempt) "배터리 최적화 · 제외됨" else "배터리 최적화 · 제외 설정 열기"
        val seconds = preferences.getInt("delay", 600)
        delay.text = "종료 지연 · " + when {
            seconds == 0 -> "즉시"
            seconds % 60 == 0 -> "${seconds / 60}분"
            else -> "${seconds}초"
        }
        val history = preferences.getString("log", "").orEmpty().ifBlank { "기록 없음" }
        if (log.text != history) log.text = history
    }

    private fun editDelay() {
        val values = intArrayOf(0, 10, 30, 60, 300, 600, 900, 1800)
        val names = arrayOf("즉시", "10초", "30초", "1분", "5분", "10분", "15분", "30분", "직접 입력")
        val current = values.indexOf(preferences.getInt("delay", 600)).takeIf { it >= 0 } ?: names.lastIndex
        AlertDialog.Builder(this).setTitle("종료 지연 시간").setSingleChoiceItems(names, current) { dialog, index ->
            dialog.dismiss()
            if (index == values.size) customDelay() else saveDelay(values[index])
        }.setNegativeButton("취소", null).show()
    }

    private fun customDelay() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "0~86400초"
        }
        val dialog = AlertDialog.Builder(this).setTitle("종료 지연 시간 (초)").setView(input)
            .setNegativeButton("취소", null).setPositiveButton("저장", null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val value = input.text.toString().toIntOrNull()
            if (value == null || value !in 0..86400) input.error = "0~86400 사이의 초를 입력하세요."
            else {
                saveDelay(value)
                dialog.dismiss()
            }
        }
    }

    private fun saveDelay(seconds: Int) {
        preferences.edit().putInt("delay", seconds).apply()
        toast("다음 전력 차단부터 적용됩니다.")
        render()
    }

    private fun pinShortcut() {
        val manager = getSystemService(ShortcutManager::class.java)
        if (!manager.isRequestPinShortcutSupported) {
            toast("현재 홈 앱은 바로가기 고정을 지원하지 않습니다.")
            return
        }
        val shortcut = ShortcutInfo.Builder(this, "instant-shutdown")
            .setShortLabel("즉시 종료")
            .setIcon(Icon.createWithResource(this, R.drawable.power))
            .setIntent(Intent(this, ShortcutActivity::class.java).setAction(Intent.ACTION_VIEW))
            .build()
        if (!manager.requestPinShortcut(shortcut, null)) toast("바로가기 추가를 요청할 수 없습니다.")
    }

    private fun openSettings(action: String) {
        try {
            startActivity(Intent(action))
        } catch (_: android.content.ActivityNotFoundException) {
            toast("기기 설정에서 직접 변경해 주세요.")
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun section(parent: LinearLayout): LinearLayout = column().apply {
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(panel)
        }
        parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
    }

    private fun label(value: String, size: Int, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        setPadding(0, dp(4), 0, dp(4))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun button(parent: LinearLayout, title: String, action: (View) -> Unit) = Button(this).apply {
        text = title
        isAllCaps = false
        textSize = 16f
        minHeight = dp(52)
        setOnClickListener(action)
        parent.addView(this, LinearLayout.LayoutParams(-1, -2))
    }

    private fun toggle(parent: LinearLayout, title: String, key: String, default: Boolean, action: () -> Unit) {
        parent.addView(Switch(this).apply {
            text = title
            textSize = 17f
            minHeight = dp(50)
            isChecked = preferences.getBoolean(key, default)
            setOnCheckedChangeListener { _, checked ->
                preferences.edit().putBoolean(key, checked).apply()
                action()
            }
        }, LinearLayout.LayoutParams(-1, -2))
    }
}

class ShortcutActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (state == null) window.decorView.post {
            if (!Runtime.request(this, false)) {
                Toast.makeText(this, "종료 요청 실패 · 접근성 설정을 확인하세요.", Toast.LENGTH_LONG).show()
            }
            finish()
        } else finish()
    }
}
