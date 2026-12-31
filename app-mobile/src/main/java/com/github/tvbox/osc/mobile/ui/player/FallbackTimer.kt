package com.github.tvbox.osc.mobile.ui.player

/** 自动换源等待时长（搬上游 f654716b）：默认起播 45 秒 / 缓冲 30 秒，可自选或仅报错时换。 */
internal enum class FallbackWait(val label: String, val startSeconds: Int, val bufferSeconds: Int = startSeconds) {
    DEFAULT("默认", 45, 30),
    SECONDS_15("15 秒", 15),
    SECONDS_30("30 秒", 30),
    SECONDS_45("45 秒", 45),
    SECONDS_60("60 秒", 60),
    SECONDS_90("90 秒", 90),
    SECONDS_120("120 秒", 120),
    ERROR_ONLY("仅报错时换源", 0),
}

/** 位置不动且持续准备/缓冲超过等待时长才触发一次；位置推进或换档位重新计时。 */
internal class FallbackTimer {
    private var since: Long? = null
    private var lastPosition = 0L
    private var lastWait = FallbackWait.DEFAULT
    private var fired = false

    fun reset() {
        since = null
        fired = false
    }

    fun expired(now: Long, position: Long, started: Boolean, wait: FallbackWait): Boolean {
        if (wait == FallbackWait.ERROR_ONLY) {
            reset()
            return false
        }
        val start = since
        if (start == null || position != lastPosition || wait != lastWait) {
            since = now
            lastPosition = position
            lastWait = wait
            fired = false
            return false
        }
        val seconds = if (started) wait.bufferSeconds else wait.startSeconds
        if (fired || now - start < seconds * 1000L) return false
        fired = true
        return true
    }
}
