package com.z1makoff.sport

import android.content.Intent
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.z1makoff.sport.body.MealEntity
import com.z1makoff.sport.data.*
import com.z1makoff.sport.health.*
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import kotlin.reflect.KClass

// A separate test package supplies two synthetic runs and a heart rate sample.
internal suspend fun checkExternal(app: SportApp) {
    app.startActivity(Intent(app,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    delay(2500)
    Insights.select(app, Source.WORKOUT, true)
    Insights.select(app, Source.PULSE, true)
    val fixtures=Insights.snapshot(app,7).workouts.filter { it.metadata.dataOrigin.packageName=="sport.fixture" }
    check(fixtures.size==2) { "Expected two external sessions" }
    val first=fixtures.first()
    check(Insights.session(app,first.startTime,first.endTime).points.single().bpm==123)
    ActivitySync.configure(app,Channel.RUN,true)
    val runs=fixtures.map {
        val r=RunEntity(startedAt=it.startTime.toEpochMilli(),durationMs=120000,distanceM=400)
        r.copy(id=app.dao.insertRun(r))
    }
    val lateRun=RunEntity(startedAt=first.startTime.plusSeconds(1200).toEpochMilli(),durationMs=120000,distanceM=400)
    var lateId:Long?=null
    try {
        ActivitySync.drain(app)
        val conflicts=ActivitySync.status.value.getValue(Channel.RUN).conflicts
        check(conflicts.map { it.id }.toSet()==runs.map { it.id }.toSet())
        ActivitySync.choose(app,Channel.RUN,runs.first().id,false)
        ActivitySync.choose(app,Channel.RUN,runs.last().id,true)
        ActivitySync.drain(app)
        val hc=HealthConnectClient.getOrCreate(app)
        val own=hc.pages(ExerciseSessionRecord::class,fixtures.last().startTime.minusSeconds(1),Instant.now())
            .filter { it.metadata.dataOrigin.packageName==app.packageName }
        check(own.single().metadata.clientRecordId==Channel.RUN.key(runs.last().id))
        check(Insights.snapshot(app,7).workouts.count { it.metadata.dataOrigin.packageName=="sport.fixture" }==2)
        lateId=app.dao.insertRun(lateRun)
        ActivitySync.drain(app)
        val from=Instant.ofEpochMilli(lateRun.startedAt-1)
        suspend fun ownLate()=hc.pages(ExerciseSessionRecord::class,from,Instant.now())
            .filter { it.metadata.dataOrigin.packageName==app.packageName }
        check(ownLate().single().metadata.clientRecordId==Channel.RUN.key(lateId))
        app.startActivity(Intent().setClassName("sport.fixture","sport.fixture.Source")
            .putExtra("late",lateRun.startedAt).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        delay(2000)
        app.startActivity(Intent(app,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        delay(1500)
        check(Insights.snapshot(app,7).workouts.any { it.startTime.toEpochMilli()==lateRun.startedAt })
        ActivitySync.drain(app)
        check(ActivitySync.status.value.getValue(Channel.RUN).conflicts.single().id==lateId)
        ActivitySync.choose(app,Channel.RUN,lateId,false)
        ActivitySync.drain(app)
        check(ownLate().isEmpty())
        check(hc.pages(DistanceRecord::class,from,Instant.now()).none { it.metadata.dataOrigin.packageName==app.packageName })
        check(hc.pages(ExerciseSessionRecord::class,from,Instant.now()).any { it.metadata.dataOrigin.packageName=="sport.fixture" })
    } finally {
        lateId?.let { app.dao.deleteRun(lateRun.copy(id=it)) }
        runs.forEach { app.dao.deleteRun(it) }
        ActivitySync.drain(app)
        ActivitySync.configure(app,Channel.RUN,false)
        Insights.select(app,Source.WORKOUT,false)
        Insights.select(app,Source.PULSE,false)
    }
}

internal suspend fun checkActivities(app:SportApp) {
    app.startActivity(Intent(app,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    delay(2000)
    val hc=HealthConnectClient.getOrCreate(app)
    val now=System.currentTimeMillis()
    val start=now-3600000
    suspend fun <T: Record> own(type:KClass<T>)=hc.readRecords(ReadRecordsRequest(type,
        TimeRangeFilter.between(Instant.ofEpochMilli(start-1000),Instant.now()),
        dataOriginFilter=setOf(DataOrigin(app.packageName)))).records
    app.strength.seedIfEmpty()
    val meal=MealEntity(date=Instant.ofEpochMilli(start).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString(),eatenAt=start,name="Test meal",kcal=220)
    val prior=LocalDate.now().minusDays(3)
    val past=app.body.insertMeal(meal.copy(date=prior.toString()))
    Channel.entries.forEach { ActivitySync.configure(app,it,true) }
    val invalid=app.body.insertMeal(meal.copy(kcal=0))
    val food=app.body.insertMeal(meal)
    val run=RunEntity(startedAt=start+10000,durationMs=100000,distanceM=500)
    val runId=app.dao.insertRun(run)
    val workout=app.dao.insertWorkout(WorkoutEntity(name="Test timer",rounds=1,restSec=0,createdAt=start))
    val attempt=AttemptEntity(workoutId=workout,startedAt=start+200000,totalMs=60000,splits="",manual=true)
    val attemptId=app.dao.insertAttempt(attempt)
    val lift=app.strength.startSession(2,start+400000)
    val entry=app.strength.entriesOnce(lift).first()
    app.strength.updateEntry(entry.copy(reps="5",setTimes="${start+410000}:${start+420000}"))
    try {
        ActivitySync.drain(app)
        check(own(NutritionRecord::class).single().energy!!.inKilocalories.toInt()==220)
        check(ActivitySync.status.value[Channel.FOOD]?.waiting==1)
        app.body.deleteMeal(invalid)
        ActivitySync.history(app,Channel.FOOD,prior,prior)
        check(own(ExerciseSessionRecord::class).size==2) { "draft excluded: ${ActivitySync.status.value}" }
        app.strength.updateSession(app.strength.sessionOnce(lift)!!.copy(finished=true,durationMs=300000,finishedAt=start+700000))
        app.body.updateMeal(meal.copy(id=food,kcal=245))
        app.dao.updateRun(run.copy(id=runId,distanceM=630))
        app.dao.updateAttempt(attempt.copy(id=attemptId,totalMs=70000))
        app.strength.updateEntry(entry.copy(reps="6",setTimes="${start+410000}:${start+420000}"))
        repeat(2) { ActivitySync.drain(app) }
        check(ActivitySync.status.value.values.all { it.issue==null && it.waiting==0 }) { ActivitySync.status.value }
        check(own(NutritionRecord::class).single().energy!!.inKilocalories.toInt()==245)
        val old=hc.readRecords(ReadRecordsRequest(NutritionRecord::class,
            TimeRangeFilter.between(prior.atStartOfDay(),prior.plusDays(1).atStartOfDay()),
            dataOriginFilter=setOf(DataOrigin(app.packageName)))).records
        check(old.any { it.metadata.clientRecordId==Channel.FOOD.key(past) && it.energy!!.inKilocalories.toInt()==220 })
        check(own(DistanceRecord::class).single().distance.inMeters.toInt()==630)
        val exercises=own(ExerciseSessionRecord::class)
        check(exercises.size==3)
        check(exercises.single { it.exerciseType==Channel.LIFT.type() }.segments.single().repetitions==6)
        val timer=exercises.single { it.exerciseType==Channel.TIMER.type() }
        check(timer.endTime.toEpochMilli()-timer.startTime.toEpochMilli()==70000L)
        Source.entries.forEach { Insights.select(app,it,true) }
        repeat(2) {
            val snap=Insights.snapshot(app,7)
            check(snap.days.size==7 && snap.workouts.none { it.metadata.dataOrigin.packageName==app.packageName })
            check(snap.days.all { it.distance==null })
            check(snap.errors.isEmpty()) { snap.errors }
        }
    } finally {
        Source.entries.forEach { Insights.select(app,it,false) }
        app.body.deleteMeal(food)
        app.body.deleteMeal(past)
        app.body.deleteMeal(invalid)
        app.dao.deleteRun(run.copy(id=runId))
        app.dao.deleteWorkout(workout)
        app.strength.deleteSession(lift)
        ActivitySync.drain(app)
        Channel.entries.forEach { ActivitySync.configure(app,it,false) }
    }
    check(own(NutritionRecord::class).isEmpty())
    check(own(DistanceRecord::class).isEmpty())
    check(own(ExerciseSessionRecord::class).isEmpty())
}
