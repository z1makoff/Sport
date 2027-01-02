package com.z1makoff.sport.core

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadinessTest {
    private val today = LocalDate.of(2026, 12, 31)
    private fun nights(hrv: (Int) -> Double?, rest: (Int) -> Long?, sleep: Long?) = (0 until 28).map { i ->
        NightVitals(today.minusDays(i.toLong()), hrv(i), rest(i), if (i == 0) sleep else 450)
    }

    @Test fun normal() {
        val r = readiness(nights({ 50.0 + it % 3 }, { 52L + it % 2 }, 450), today, 4)
        assertEquals(0, r.level)
        assertEquals("Готовность в норме: тренируйся по плану.", readinessText(r, 4))
    }

    @Test fun lowHrvHighPulseShortSleep() {
        val r = readiness(nights({ if (it < 7) 35.0 else 50.0 + it % 3 }, { if (it < 2) 60L else 52L + it % 2 }, 330), today, null)
        assertEquals(listOf("HRV ниже своей нормы", "пульс в покое выше обычного 2 дня", "сон 5 ч 30 мин"), r.signals)
        assertTrue(readinessText(r, null)!!.startsWith("Готовность низкая"))
    }

    @Test fun pulseOneDayIsNotASignal() {
        val r = readiness(nights({ 50.0 + it % 3 }, { if (it == 0) 60L else 52L + it % 2 }, 450), today, 2)
        assertEquals(listOf("самочувствие 2 из 5"), r.signals)
    }

    @Test fun noData() {
        val r = readiness(emptyList(), today, null)
        assertEquals(0, r.level)
        assertNull(readinessText(r, null))
    }
}
