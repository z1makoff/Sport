package com.z1makoff.sport.rest

import android.content.Context
import android.os.PowerManager
import com.z1makoff.sport.audio.Cues
import com.z1makoff.sport.core.adjustedRestEnd
import com.z1makoff.sport.service.TimerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** One rest between sets. [source] names the set that started it, so un-ticking that set cancels it. */
data class RestState(
    val sessionId: Long,
    val label: String,
    val hint: String,
    val totalSec: Int,
    val endAtMs: Long,
    val source: String? = null,
    val done: Boolean = false,
)

/**
 * The rest countdown. It belongs to the app, not to the workout screen, so leaving the screen,
 * rotating the phone or turning the display off does not lose the timer or its signal.
 */
object RestTimer {
    private const val DONE_SHOWN_MS = 3_000L
    private val DONE_VIBRATION = longArrayOf(0, 300, 150, 300, 150, 450)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow<RestState?>(null)
    val state: StateFlow<RestState?> = _state

    private var job: Job? = null
    private var cues: Cues? = null
    private var wakeLock: PowerManager.WakeLock? = null

    fun start(context: Context, sessionId: Long, label: String, hint: String, restSec: Int, source: String? = null) {
        if (restSec <= 0) return
        run(
            context.applicationContext,
            RestState(sessionId, label, hint, restSec, System.currentTimeMillis() + restSec * 1000L, source),
        )
    }

    /** Adds or removes seconds. After the signal, "+30" starts a fresh 30 seconds. */
    fun adjust(context: Context, deltaSec: Int) {
        val current = _state.value ?: return
        val now = System.currentTimeMillis()
        val end = adjustedRestEnd(current.endAtMs, now, deltaSec)
        run(
            context.applicationContext,
            current.copy(endAtMs = end, totalSec = maxOf(current.totalSec, ((end - now) / 1000L).toInt()), done = false),
        )
    }

    fun stop(context: Context) {
        val wasActive = _state.value != null
        job?.cancel()
        job = null
        _state.value = null
        release()
        if (wasActive) TimerService.stop(context.applicationContext)
        TimerService.clearRestAlert(context.applicationContext)
    }

    /** Stops the rest only if it was started by [source]. */
    fun stopIfFrom(context: Context, source: String) {
        if (_state.value?.source == source) stop(context)
    }

    private fun run(app: Context, rest: RestState) {
        job?.cancel()
        TimerService.clearRestAlert(app)
        _state.value = rest
        if (cues == null) cues = Cues(app)
        holdAwake(app, rest.endAtMs - System.currentTimeMillis() + 10_000L)
        TimerService.showCountdown(app, "Отдых · ${rest.label}", rest.hint, rest.endAtMs)
        job = scope.launch {
            while (true) {
                val left = rest.endAtMs - System.currentTimeMillis()
                if (left <= 0L) break
                delay(left.coerceAtMost(500L))
            }
            _state.value = rest.copy(done = true)
            TimerService.stop(app)
            TimerService.alertRestDone(app, "Отдых закончен", "${rest.label} · ${rest.hint}")
            cues?.vibratePattern(DONE_VIBRATION)
            cues?.beep(long = true)
            cues?.say("Отдых закончен")
            delay(DONE_SHOWN_MS)
            _state.value = null
            job = null
            release()
        }
    }

    /** Without this the processor may sleep with the screen off and the signal would come late. */
    private fun holdAwake(app: Context, ms: Long) {
        val lock = wakeLock ?: app.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sport:rest")
            .apply { setReferenceCounted(false) }
            .also { wakeLock = it }
        lock.acquire(ms.coerceAtLeast(1_000L))
    }

    private fun release() {
        cues?.release()
        cues = null
        wakeLock?.let { if (it.isHeld) it.release() }
    }
}
