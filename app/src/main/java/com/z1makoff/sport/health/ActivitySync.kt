package com.z1makoff.sport.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.work.*
import androidx.room.InvalidationTracker
import kotlinx.coroutines.channels.awaitClose
import com.z1makoff.sport.SportApp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.*
import java.util.concurrent.TimeUnit

internal data class Conflict(val id: Long, val description: String)
internal data class Transfer(
    val active: Boolean = false, val waiting: Int = 0, val last: Long = 0,
    val issue: String? = null, val conflicts: List<Conflict> = emptyList(), val busy: Boolean = false
)

internal object ActivitySync {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val mutex = Mutex()
    private const val DAILY = "activity-daily"
    private const val SOON = "activity-now"
    private val states = MutableStateFlow<Map<Channel, Transfer>>(emptyMap())
    val status = states.asStateFlow()
    private fun prefs(c: Context) = c.getSharedPreferences("health_sync", Context.MODE_PRIVATE)
    private fun enabled(c: Context, k: Channel) = prefs(c).getBoolean(k.name, false)
    private fun last(c: Context, k: Channel) = prefs(c).getLong("last_$k", 0L)
    private fun queue(app: SportApp, k: Channel) = ActivityQueue(k.room(app).openHelper.writableDatabase, k)
    private fun put(k: Channel, state: Transfer) = states.update { it + (k to state) }
    fun pauseForRestore(c: Context) {
        val edit = prefs(c).edit()
        Channel.entries.forEach { edit.remove(it.name).remove("last_$it") }
        edit.putBoolean("cleanup", true).commit()
    }

    private fun schedule(app: SportApp) {
        val wm = WorkManager.getInstance(app)
        if (Channel.entries.any { enabled(app,it) }) {
            wm.enqueueUniquePeriodicWork(DAILY, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ActivityWorker>(24,TimeUnit.HOURS).build())
        } else {
            wm.cancelUniqueWork(DAILY)
            wm.cancelUniqueWork(SOON)
        }
    }

    fun soon(app: SportApp) {
        WorkManager.getInstance(app).enqueueUniqueWork(SOON, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ActivityWorker>().setInitialDelay(3,TimeUnit.SECONDS).build())
    }

    // Observe invalidations directly. Set edits may touch only entries, and loading the
    // entire diary on each edit is unnecessary because the triggers identify changed rows.
    private fun changes(app: SportApp, k: Channel) = callbackFlow<Unit> {
        val tables = when (k) {
            Channel.LIFT -> arrayOf(k.table, "entries", "days")
            Channel.TIMER -> arrayOf(k.table, "workouts")
            else -> arrayOf(k.table)
        }
        val tracker = k.room(app).invalidationTracker
        val observer = object : InvalidationTracker.Observer(tables.first(), *tables.drop(1).toTypedArray()) {
            override fun onInvalidated(tables: Set<String>) { trySend(Unit) }
        }
        tracker.addObserver(observer)
        trySend(Unit)
        awaitClose { tracker.removeObserver(observer) }
    }.conflate()

    fun install(app: SportApp) {
        Channel.entries.forEach { put(it, Transfer(enabled(app,it),last=last(app,it))) }
        scope.launch {
            mutex.withLock {
                if (prefs(app).getBoolean("cleanup",false)) {
                    Channel.entries.filterNot { enabled(app,it) }.forEach { queue(app,it).disable() }
                    prefs(app).edit().remove("cleanup").commit()
                }
                schedule(app)
            }
        }
        for (k in Channel.entries) scope.launch {
            status.map { it[k]?.active == true }.distinctUntilChanged().collectLatest { active ->
                if (!active) return@collectLatest
                changes(app,k).collect {
                    mutex.withLock {
                        if (!enabled(app,k)) return@withLock
                        val q = queue(app,k)
                        q.enable(false)
                        val pending = q.tickets().size
                        put(k, (status.value[k] ?: Transfer(true)).copy(waiting=pending))
                        if (pending > 0) soon(app)
                    }
                }
            }
        }
    }

    suspend fun configure(app: SportApp, k: Channel, on: Boolean) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (on == enabled(app,k)) return@withLock
            val q = queue(app,k)
            if (on) q.enable(true)
            check(prefs(app).edit().putBoolean(k.name,on).commit())
            if (!on) q.disable()
            put(k,Transfer(on,last=last(app,k)))
            schedule(app)
        }
    }

    suspend fun history(app: SportApp, k: Channel, start: LocalDate, end: LocalDate) = withContext(Dispatchers.IO) {
        require(start <= end && end <= LocalDate.now())
        mutex.withLock {
            check(enabled(app,k))
            val q = queue(app,k)
            q.history(start,end.plusDays(1))
            put(k,Transfer(true,q.tickets().size,last(app,k)))
        }
        soon(app)
    }

    suspend fun choose(app: SportApp, k: Channel, id: Long, keepLocal: Boolean) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (enabled(app,k)) queue(app,k).choose(id, if (keepLocal) 1 else 2)
        }
        soon(app)
    }

    suspend fun drain(app: SportApp, background: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        var retry = false
        for (k in Channel.entries) mutex.withLock {
            if (!enabled(app,k)) return@withLock
            val previous = status.value[k] ?: Transfer(true)
            put(k,previous.copy(busy=true))
            val conflicts = mutableListOf<Conflict>()
            var problem: String? = null
            var waiting = previous.waiting
            try {
                val q = queue(app,k)
                q.enable(false)
                val tickets = q.tickets(k != Channel.FOOD)
                waiting = tickets.count { it.token.isNotEmpty() }
                if (tickets.isEmpty()) return@withLock
                val hc = HealthConnectClient.getOrCreate(app)
                val permissions = hc.permissionController.getGrantedPermissions()
                if (!permissions.containsAll(k.permissions)) throw SecurityException()
                val now = System.currentTimeMillis()
                val canRead = !background || HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND in permissions
                val items = tickets.associateWith { q.event(it.id) }
                val dates = items.filterKeys { it.choice == 0 }.values.filterNotNull().map { it.start }
                val external = if (k != Channel.FOOD && dates.isNotEmpty() && canRead) {
                    hc.pages(ExerciseSessionRecord::class, Instant.ofEpochMilli(dates.min()-86400000L), Instant.ofEpochMilli(now))
                        .filter { it.metadata.dataOrigin.packageName != app.packageName }
                } else emptyList()
                for ((t,row) in items) {
                    ensureActive()
                    try {
                        if (row == null || t.choice == 2) {
                            hc.remove(k,t.id)
                            q.ack(t,true)
                        } else {
                            if (row.duration <= 0) {
                                problem = "Нет длительности. Запись остаётся в дневнике."
                                continue
                            }
                            if (k != Channel.FOOD && t.choice == 0) {
                                if (!canRead) {
                                    if (t.token.isNotEmpty()) problem = "Откройте Sport для проверки совпадений или разрешите фоновое чтение."
                                    continue
                                }
                                val match = external.firstOrNull { row.matches(k,it) }
                                if (match != null) {
                                    val time = Instant.ofEpochMilli(row.start).atZone(ZoneId.systemDefault()).toLocalTime().withNano(0)
                                    conflicts.add(Conflict(t.id,"${row.date} $time · ${row.label}\n${match.metadata.dataOrigin.packageName}"))
                                    continue
                                }
                            }
                            if (t.token.isEmpty()) continue
                            val version = maxOf(now, prefs(app).getLong("activity_version",0L)+1)
                            check(prefs(app).edit().putLong("activity_version",version).commit())
                            val parts = if (k == Channel.LIFT) SetMarks.segments(app,row) else emptyList()
                            hc.insertRecords(row.records(k, version, now, parts))
                            q.ack(t)
                        }
                        prefs(app).edit().putLong("last_$k",System.currentTimeMillis()).apply()
                    } catch (e: CancellationException) { throw e }
                    catch (e: SecurityException) { throw e }
                    catch (_: IllegalArgumentException) { problem = "Проверьте дату, длительность и значения. Другие записи обработаны." }
                    catch (_: Exception) { retry = true; problem = "Часть записей осталась в очереди. Повторим позже." }
                }
                waiting = q.tickets().size
            } catch (e: CancellationException) { throw e }
            catch (_: SecurityException) { problem = "Проверьте разрешения Health Connect." }
            catch (_: Exception) { problem = "Не удалось связаться с Health Connect."; retry = true }
            finally { put(k, Transfer(true,waiting,last(app,k),problem,conflicts)) }
        }
        !retry
    }
}

class ActivityWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        if (ActivitySync.drain(applicationContext as SportApp, true) || runAttemptCount >= 3) Result.success()
        else Result.retry()
}
