package com.z1makoff.sport.health

import com.z1makoff.sport.body.WeightEntity
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class WeightExportTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val now = Instant.parse("2026-03-30T09:00:00Z")
    private val row = WeightEntity("2026-03-29", 80.0, now.toEpochMilli() - 100)

    @Test fun repeatedExportAndCorrectionShareIdentity() {
        val first = row.forHealth(zone, now)
        assertEquals(first, row.forHealth(zone, now.plusSeconds(120)))
        val correction = row.copy(kg = 81.0, updatedAt = now.toEpochMilli()).forHealth(zone, now)
        assertEquals(first.id, correction.id)
        assertTrue(correction.version > first.version)
        assertEquals(81.0, correction.kg, 0.0)
    }

    @Test fun backdatedEditUsesLocalNoonOnDaylightSavingTransition() {
        assertEquals(Instant.parse("2026-03-29T10:00:00Z"), row.forHealth(zone, now).time.toInstant())
    }

    @Test fun localDayOverridesUtcDay() {
        val instant = Instant.parse("2026-03-28T23:15:00Z")
        val data = row.copy(updatedAt = instant.toEpochMilli()).forHealth(zone, now)
        assertEquals(instant, data.time.toInstant())
        assertNotEquals(data.id, row.copy(date = "2026-03-30").forHealth(zone, now).id)
    }

    @Test fun invalidInputIsRejected() {
        for (invalid in listOf(row.copy(kg = Double.NaN), row.copy(kg = 0.0), row.copy(date = "2026-03-31"))) {
            assertThrows(IllegalArgumentException::class.java) { invalid.forHealth(zone, now) }
        }
    }
}
