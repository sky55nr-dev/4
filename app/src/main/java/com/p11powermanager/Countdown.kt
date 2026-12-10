package com.p11powermanager

internal class Countdown(var powered: Boolean? = null, var deadline: Long? = null) {
    fun observe(next: Boolean?, enabled: Boolean, now: Long, delay: Long) {
        val disconnected = powered == true && next == false
        if (next != null) powered = next
        if (next == true || !enabled) deadline = null
        else if (disconnected) deadline = now + delay
    }

    fun cancel() { deadline = null }

    fun consume(now: Long, power: Boolean?): Boolean {
        if (power == true) cancel()
        if (power != false || now < (deadline ?: return false)) return false
        cancel()
        return true
    }
}
