package com.z1makoff.sport

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.work.WorkManager
import com.z1makoff.sport.health.WeightSync
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

// Opt-in only. Run exclusively against a disposable emulator with WRITE_WEIGHT granted.
internal suspend fun checkWeightSync(app: SportApp, phase: String?) {
    val hc = HealthConnectClient.getOrCreate(app)
    val dao = app.body
    val day = LocalDate.now().minusDays(2)
    val zone = ZoneId.systemDefault()
    val key = day.toString()
    suspend fun records() = hc.readRecords(ReadRecordsRequest(
        WeightRecord::class,
        timeRangeFilter = TimeRangeFilter.between(day.atStartOfDay(zone).toInstant(), day.plusDays(1).atStartOfDay(zone).toInstant()),
        dataOriginFilter = setOf(DataOrigin(app.packageName))
    )).records
    suspend fun waitForSync() = withTimeout(45000) {
        while (dao.changeOn(key) != null) delay(500)
    }
    if (phase == "revoked") {
        check(WeightSync.session(app) == null && dao.weightOn(key) == null)
        WeightSync.configure(app, true)
        dao.setWeight(day, 73.0)
        withTimeout(30000) { while (WeightSync.status.value.error == null) delay(500) }
        check(dao.changeOn(key) != null)
        return
    }
    if (phase == "resume") {
        check(WeightSync.session(app) != null)
        waitForSync()
        check(records().single().weight.inKilograms == 73.0)
        dao.deleteWeight(key)
        waitForSync()
        check(records().isEmpty())
        WeightSync.configure(app, false)
        return
    }
    check(WeightSync.session(app) == null && dao.weightOn(key) == null && records().isEmpty())
    try {
        dao.setWeight(day, 75.0)
        check(dao.changeOn(key) == null)
        repeat(2) { WeightSync.manual(app, dao.weightOn(key)!!) }
        check(records().single().weight.inKilograms == 75.0)
        dao.setWeight(day, 76.0)
        WeightSync.manual(app, dao.weightOn(key)!!)
        check(records().single().weight.inKilograms == 76.0)
        println("PASS: duplicate and correction")
        WeightSync.configure(app, true)
        check(WeightSync.history(app, day, day) == 1)
        waitForSync()
        check(records().single().weight.inKilograms == 76.0)
        dao.setWeight(day, 77.0)
        dao.setWeight(day, 78.0)
        waitForSync()
        check(records().single().weight.inKilograms == 78.0)
        check(WorkManager.getInstance(app).getWorkInfosForUniqueWork("weight-daily").get().any { !it.state.isFinished })
        dao.deleteWeight(key)
        waitForSync()
        check(records().isEmpty())
        WeightSync.configure(app, false)
        dao.setWeight(day, 70.0)
        check(dao.changeOn(key) == null && records().isEmpty())
    } finally {
        WeightSync.configure(app, false)
        dao.deleteWeight(key)
        hc.deleteRecords(WeightRecord::class, emptyList(), listOf("weight:$key"))
    }
}
