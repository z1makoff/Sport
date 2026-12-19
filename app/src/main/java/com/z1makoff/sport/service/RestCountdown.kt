package com.z1makoff.sport.service

import android.content.Context
import com.z1makoff.sport.audio.Cues
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class RestTimerState(
    val sessionId: Long,
    val label: String,
    val nextSetHint: String,
    val totalSec: Int,
    val endAtMs: Long,
) {
    fun remaining(now: Long) = (endAtMs - now).coerceAtLeast(0L)

    fun adjusted(now: Long, deltaSec: Int): RestTimerState {
        val end = (maxOf(endAtMs, now) + deltaSec * 1000L).coerceAtLeast(now + 1000L)
        return copy(endAtMs = end, totalSec = maxOf(totalSec, ((end - now) / 1000L).toInt()))
    }
}

/** One foreground countdown per app. Its deadline and cues outlive the session screen. */
object RestCountdown {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val current = MutableStateFlow<RestTimerState?>(null)
    val state = current.asStateFlow()
    private var job: Job? = null

    fun start(context: Context, timer: RestTimerState) {
        val app = context.applicationContext
        job?.cancel()
        current.value = timer
        TimerService.clearRestAlert(app)
        TimerService.showCountdown(app, "Отдых · ${timer.label}", timer.nextSetHint, timer.endAtMs)
        job = scope.launch {
            val cues = Cues(app)
            try {
                while (true) {
                    val left = timer.remaining(System.currentTimeMillis())
                    if (left == 0L) break
                    delay(minOf(1000L, left))
                }
                TimerService.stop(app)
                TimerService.alertRestDone(app, "Отдых закончен", "${timer.label} · ${timer.nextSetHint}")
                cues.vibratePattern(longArrayOf(0, 300, 150, 300, 150, 450))
                cues.beep(long = true)
                cues.say("Отдых закончен")
                delay(3000L)
            } finally {
                cues.release()
                if (current.value === timer) current.value = null
            }
        }
    }

    fun cancel(context: Context, sessionId: Long? = null) {
        val active = current.value ?: return
        if (sessionId != null && sessionId != active.sessionId) return
        job?.cancel()
        current.value = null
        TimerService.stop(context)
        TimerService.clearRestAlert(context)
    }
}
