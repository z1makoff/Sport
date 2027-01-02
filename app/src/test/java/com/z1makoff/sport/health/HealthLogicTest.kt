package com.z1makoff.sport.health

import org.junit.Assert.*
import org.junit.Test
import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.metadata.Metadata
import java.time.Instant
import java.time.ZoneOffset

class HealthLogicTest {
    @Test fun mealUsesDiaryDayAcrossZoneChange() {
        val now=Instant.parse("2026-03-30T05:00:00Z")
        val zone=java.time.ZoneId.of("Europe/Berlin")
        val day=java.time.LocalDate.parse("2026-03-29")
        assertEquals(Instant.parse("2026-03-29T10:00:00Z").toEpochMilli(),mealTime(day,now.toEpochMilli(),zone,now))
        assertEquals(now.toEpochMilli(),mealTime(day.plusDays(1),0,zone,now))
    }
    @Test fun bluetoothFrames() {
        assertEquals(92,decodePulse(byteArrayOf(0,92)))
        assertEquals(260,decodePulse(byteArrayOf(1,4,1)))
        assertEquals(155,decodePulse(byteArrayOf(6,155.toByte())))
        assertNull(decodePulse(byteArrayOf(4,60)))
        assertNull(decodePulse(byteArrayOf(1,80)))
        assertNull(decodePulse(byteArrayOf()))
        assertNull(decodePulse(byteArrayOf(0,0)))
    }
    @Test fun editPreservesMeasurementTime() {
        val s=SetMarks.begin("",2,1000)
        val saved=SetMarks.update(s,2,true,2000)
        assertEquals(1000L,SetMarks.start(saved,2))
        assertEquals(listOf(2000L),SetMarks.ends(SetMarks.update(saved,2,true,3000)))
        assertEquals(emptyList<Long>(),SetMarks.ends(SetMarks.update(saved,2,false,4000)))
        assertNull(SetMarks.start(SetMarks.update("",0,true,5000),0))
    }
    @Test fun coincidentSessions() {
        assertEquals(0.0,overlap(0,100,100,200),0.001)
        assertEquals(1.0,overlap(0,100,10,50),0.001)
        assertEquals(0.5,overlap(0,100,50,150),0.001)
        assertEquals(0.0,overlap(0,0,0,0),0.001)
    }
    @Test fun recoveryNeedsSamplesAndRest() {
        val points=listOf(Pulse(1000,155),Pulse(61000,120))
        assertEquals(35,recovery(points,1000,80000))
        assertNull(recovery(points,1000,45000))
        assertNull(recovery(points.take(1),1000,80000))
    }
    @Test fun missingEnergyIsNotZero() {
        assertEquals("Нет данных для баланса",balance(null,2000.0))
        assertEquals("Нет данных для баланса",balance(1000,null))
        assertEquals("По браслету дефицит ≈ 200 ккал",balance(1800,2000.0))
    }
    @Test fun sleepAcrossMidnight() {
        val from=Instant.parse("2026-11-24T23:00:00Z")
        val until=from.plusSeconds(8*3600)
        val sleep=SleepSessionRecord(from,ZoneOffset.UTC,until,ZoneOffset.UTC,
            metadata=Metadata.manualEntry(),stages=listOf(SleepSessionRecord.Stage(from,from.plusSeconds(900),SleepSessionRecord.STAGE_TYPE_AWAKE)))
        assertEquals(465L,sleepMinutes(sleep))
    }
    @Test fun stableIdsAndDistances() {
        val event=LocalEvent(12,1000000,10000,"Test",800)
        val records=event.records(Channel.RUN,10,2000000)
        assertEquals(2,records.size)
        assertEquals(800.0,(records[1] as DistanceRecord).distance.inMeters,0.001)
        assertEquals(records.map { it.metadata.clientRecordId },event.copy(amount=900).records(Channel.RUN,11,2000000).map { it.metadata.clientRecordId })
        assertNotEquals(Channel.TIMER.key(12),Channel.RUN.key(12))
        assertTrue(event.matches(Channel.RUN,records[0] as ExerciseSessionRecord))
        assertFalse(event.matches(Channel.LIFT,records[0] as ExerciseSessionRecord))
    }
}
