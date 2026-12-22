package com.z1makoff.sport.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Mass
import androidx.work.*
import com.z1makoff.sport.SportApp
import com.z1makoff.sport.body.BodyDao
import com.z1makoff.sport.body.WeightEntity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.TimeUnit

internal data class SyncStatus(val enabled: Boolean, val last: Long, val error: String?, val count: Int)

internal object WeightSync {
    private const val DAILY = "weight-daily"
    private const val NOW = "weight-now"
    private val lock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val state = MutableStateFlow(SyncStatus(false, 0, null, 0))
    val status = state.asStateFlow()
    private fun prefs(c: Context) = c.getSharedPreferences("health_sync", Context.MODE_PRIVATE)
    fun session(c: Context) = prefs(c).getString("session", null)

    fun pauseForRestore(c: Context) {
        ActivitySync.pauseForRestore(c)
        prefs(c).edit().remove("session").remove("last").remove("error").commit()
    }

    private fun publish(c: Context, count: Int = state.value.count) {
        val p = prefs(c)
        state.value = SyncStatus(session(c) != null, p.getLong("last", 0), p.getString("error", null), count)
    }

    private fun periodic(c: Context) {
        WorkManager.getInstance(c).enqueueUniquePeriodicWork(DAILY, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<WeightWorker>(24, TimeUnit.HOURS).build())
    }

    fun retry(c: Context, replace: Boolean = true) {
        if (session(c) != null) WorkManager.getInstance(c).enqueueUniqueWork(
            NOW, if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<WeightWorker>().build())
    }

    fun install(app: SportApp) {
        publish(app)
        if (session(app) != null) periodic(app)
        else WorkManager.getInstance(app).cancelUniqueWork(DAILY)
        scope.launch {
            // Observes committed edits from all screens. The durable queue survives process death.
            var initial = true
            app.body.weightInvalidations().collect {
                val startup = initial
                initial = false
                val key = session(app) ?: return@collect
                val count = app.body.pending(key).size
                if (count > 0 && key == session(app)) {
                    publish(app, count)
                    retry(app, replace = !startup)
                }
            }
        }
    }

    suspend fun configure(app: SportApp, enabled: Boolean) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (enabled == (session(app) != null)) return@withLock
            if (enabled) {
                app.body.clearQueue()
                check(prefs(app).edit().putString("session", UUID.randomUUID().toString()).remove("error").commit())
                periodic(app)
            } else {
                check(prefs(app).edit().remove("session").remove("error").commit())
                WorkManager.getInstance(app).apply { cancelUniqueWork(DAILY); cancelUniqueWork(NOW) }
                app.body.clearQueue()
            }
            publish(app, 0)
        }
    }

    suspend fun history(app: SportApp, start: LocalDate, end: LocalDate) = withContext(Dispatchers.IO) {
        lock.withLock {
            require(start <= end && end <= LocalDate.now())
            val key = checkNotNull(session(app))
            val count = app.body.queueHistory(start.toString(), end.toString())
            publish(app, app.body.pending(key).size)
            retry(app)
            count
        }
    }

    private fun client(c: Context): HealthConnectClient {
        check(HealthConnectClient.getSdkStatus(c) == HealthConnectClient.SDK_AVAILABLE)
        return HealthConnectClient.getOrCreate(c)
    }

    private suspend fun send(c: Context, client: HealthConnectClient, date: String, entry: WeightEntity?) {
        if (entry == null) {
            client.deleteRecords(WeightRecord::class, emptyList(), listOf("weight:$date"))
        } else {
            val data = entry.forHealth(ZoneId.systemDefault(), Instant.now())
            // Persist before the network-independent binder call, even when the clock moves back.
            val version = maxOf(data.version, System.currentTimeMillis(), prefs(c).getLong("version", 0) + 1)
            check(prefs(c).edit().putLong("version", version).commit())
            client.insertRecords(listOf(WeightRecord(
                time = data.time.toInstant(), zoneOffset = data.time.offset,
                weight = Mass.kilograms(data.kg),
                metadata = Metadata.manualEntry(clientRecordId = data.id, clientRecordVersion = version)
            )))
        }
        prefs(c).edit().putLong("last", System.currentTimeMillis()).apply()
    }

    suspend fun manual(app: SportApp, entry: WeightEntity) = withContext(Dispatchers.IO) {
        lock.withLock {
            val change = app.body.changeOn(entry.date)
            check(app.body.weightOn(entry.date) == entry)
            send(app, client(app), entry.date, entry)
            if (change != null) app.body.acknowledge(change.token)
            val count = session(app)?.let { app.body.pending(it).size } ?: 0
            if (count == 0) prefs(app).edit().remove("error").apply()
            publish(app, count)
        }
    }

    suspend fun drain(app: SportApp, dao: BodyDao = app.body): Boolean = withContext(Dispatchers.IO) {
        val key = session(app) ?: return@withContext true
        var error: String? = null
        try {
            val pending = dao.pending(key)
            if (pending.isEmpty()) return@withContext true
            val hc = client(app)
            if (HealthPermission.getWritePermission(WeightRecord::class) !in hc.permissionController.getGrantedPermissions())
                throw SecurityException()
            for (change in pending) {
                try {
                    lock.withLock {
                        if (session(app) != key || dao.changeOn(change.date) != change) return@withLock
                        send(app, hc, change.date, dao.weightOn(change.date))
                        dao.acknowledge(change.token)
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: SecurityException) { throw e }
                catch (_: Exception) { error = "Часть записей не передана. Проверьте данные и повторите." }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: SecurityException) { error = "Разрешите запись веса в Health Connect." }
        catch (_: Exception) { error = "Не удалось связаться с Health Connect. Повторим позже." }
        lock.withLock {
            if (session(app) == key) {
                prefs(app).edit().putString("error", error).apply()
                publish(app, dao.pending(key).size)
            }
        }
        error == null
    }
}

class WeightWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        if (WeightSync.drain(applicationContext as SportApp) || runAttemptCount >= 3) Result.success()
        else Result.retry()
}
