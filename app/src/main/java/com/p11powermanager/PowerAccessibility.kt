package com.p11powermanager

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.util.Locale

internal class PowerAccessibility : AccessibilityService() {
    private enum class Phase { MENU, RESULT, FINAL }
    private val handler = Handler(Looper.getMainLooper())
    private var phase: Phase? = null
    private var automatic = false
    private var expires = 0L
    private var wakeLock: PowerManager.WakeLock? = null
    private val scan = Runnable { inspect() }

    override fun onServiceConnected() {
        connected = this
        Runtime.log(this, "접근성 서비스 연결")
    }

    @Suppress("DEPRECATION")
    fun shutdown(isAutomatic: Boolean): Boolean {
        if (phase != null) {
            Runtime.log(this, "중복 종료 요청 무시")
            return false
        }
        automatic = isAutomatic
        if (!powerAllowsClick()) return false
        phase = Phase.MENU
        val manager = getSystemService(PowerManager::class.java)
        wakeLock = manager.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "P11:Shutdown"
        ).apply { acquire(12_000) }
        handler.postDelayed({
            if (!powerAllowsClick()) finish("최종 확인에서 외부 전력 상태가 변경되어 종료 중단")
            else if (!performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)) finish("시스템 전원 메뉴 호출 실패")
            else {
                expires = SystemClock.uptimeMillis() + 4500
                inspect()
            }
        }, if (manager.isInteractive) 250 else 650)
        return true
    }

    fun cancelAutomatic(reason: String): Boolean {
        if (!automatic || phase == null || phase == Phase.FINAL) return false
        finish(reason)
        return true
    }

    private fun powerAllowsClick() = !automatic ||
        (Runtime.prefs(this).getBoolean("auto", false) && Runtime.power(this) == false)

    private fun inspect() {
        val current = phase ?: return
        if (expires == 0L) return
        if (current != Phase.FINAL && !powerAllowsClick()) {
            finish("외부 전력 재공급 또는 상태 확인 불가 · 종료 중단")
            return
        }
        if (SystemClock.uptimeMillis() >= expires) {
            finish(when (current) {
                Phase.MENU -> "종료 실패 · 활성 시스템 메뉴에서 전원 끄기 항목을 식별하지 못했습니다."
                Phase.RESULT -> "전원 끄기 선택 전달 · 종료 확인 버튼 또는 실제 종료 결과를 확인할 수 없습니다."
                Phase.FINAL -> "종료 확인 선택 전달 · 시스템 종료 결과를 확인할 수 없습니다."
            })
            return
        }
        if (current != Phase.FINAL) inspectActiveWindow(current)
        if (phase != null) handler.postDelayed(scan, 200)
    }

    private fun inspectActiveWindow(current: Phase) {
        val active = windows.filter { it.isActive && it.type == AccessibilityWindowInfo.TYPE_SYSTEM }
            .singleOrNull()?.root ?: return
        if (active.packageName?.toString() !in systemPackages) return
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        val buttons = mutableSetOf<AccessibilityNodeInfo>()
        var prompt = false
        var alternativeAction = false
        var count = 0
        pending.add(active)
        while (pending.isNotEmpty() && count++ < 500) {
            val node = pending.removeFirst()
            if (!node.isVisibleToUser) continue
            val labels = listOfNotNull(node.text, node.contentDescription)
                .map { it.toString().trim().lowercase(Locale.ROOT) }
            if (labels.any { it in confirmationPrompts } && clickableAncestor(node) == null) prompt = true
            if (labels.any { it in otherPowerActions }) alternativeAction = true
            val matching = if (current == Phase.MENU) labels.any { it in offLabels }
                else labels.any { it in offLabels || it in confirmLabels && node.viewIdResourceName in positiveIds }
            if (matching) clickableAncestor(node)?.let(buttons::add)
            for (index in 0 until node.childCount) node.getChild(index)?.let(pending::addLast)
        }
        if (pending.isNotEmpty()) return
        if (current == Phase.MENU && !alternativeAction) return
        if (current == Phase.RESULT && (!prompt || alternativeAction)) return
        val button = buttons.singleOrNull() ?: return
        if (!powerAllowsClick()) {
            finish("버튼 선택 직전 전력 상태 재확인 · 종료 중단")
            return
        }
        if (!button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            finish("종료 실패 · 전원 메뉴 버튼 클릭이 거부되었습니다.")
            return
        }
        phase = if (current == Phase.MENU) Phase.RESULT else Phase.FINAL
        expires = SystemClock.uptimeMillis() + 5500
        Runtime.log(this, if (current == Phase.MENU) "시스템 전원 끄기 선택" else "시스템 종료 확인 선택")
    }

    private fun clickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var candidate: AccessibilityNodeInfo? = node
        repeat(4) {
            val current = candidate ?: return null
            if (current.isClickable && current.isEnabled && current.isVisibleToUser &&
                current.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK } &&
                current.collectionInfo == null && !current.isScrollable) return current
            candidate = current.parent
        }
        return null
    }

    private fun finish(message: String) {
        phase = null
        expires = 0
        handler.removeCallbacksAndMessages(null)
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        Runtime.log(this, message)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (phase == null || expires == 0L || event?.packageName?.toString() !in systemPackages) return
        handler.removeCallbacks(scan)
        handler.post(scan)
    }

    override fun onInterrupt() {
        if (phase != null) finish("접근성 서비스 중단 · 종료 작업 중지")
    }

    override fun onDestroy() {
        onInterrupt()
        if (connected === this) connected = null
        super.onDestroy()
    }

    companion object {
        var connected: PowerAccessibility? = null
            private set
        private val systemPackages = setOf("com.android.systemui", "android")
        private val offLabels = setOf("power off", "shut down", "shutdown", "전원 끄기", "전원 종료", "종료", "关机", "關機")
        private val otherPowerActions = setOf("restart", "reboot", "다시 시작", "재시작", "재부팅", "重启", "重新启动", "重新啟動", "重新開機")
        private val confirmLabels = setOf("ok", "confirm", "확인", "确定", "確認", "確定")
        private val positiveIds = setOf("android:id/button1", "com.android.systemui:id/button1")
        private val confirmationPrompts = setOf(
            "power off", "shut down", "shutdown", "your phone will shut down.", "your tablet will shut down.",
            "power off your tablet?", "are you sure you want to shut down?",
            "전원 끄기", "전원을 끄시겠습니까?", "태블릿을 종료합니다.", "关机", "關機", "确定要关机吗？", "確定要關機嗎？"
        )
    }
}
