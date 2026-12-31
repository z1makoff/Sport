package com.z1makoff.sport.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class WeekTest {
    private val zone = ZoneOffset.UTC
    private val monday = LocalDate.of(2026, 12, 28)
    private fun at(day: Int, hour: Int) = monday.plusDays(day.toLong()).atTime(hour, 0).toInstant(zone).toEpochMilli()
    private val h = 3600_000L

    @Test fun focus() {
        assertEquals(setOf(Focus.Push), dayFocus("Push Day"))
        assertEquals(setOf(Focus.Pull), dayFocus("Pull Day"))
        assertEquals(setOf(Focus.Legs), dayFocus("Leg Day"))
        assertEquals(setOf(Focus.Push, Focus.Legs), timedFocus(listOf("Бёрпи", "Приседания")))
        assertEquals(setOf(Focus.Push, Focus.Pull, Focus.Legs), timedFocus(listOf("Pull-Ups", "Push-Ups", "Squats")))
        assertEquals(emptySet<Focus>(), timedFocus(listOf("Планка")))
    }

    @Test fun weekRules() {
        val all = listOf(
            Activity(at(0, 18), Kind.Gym, "Push Day", setOf(Focus.Push)),
            Activity(at(1, 18), Kind.Timed, "Aphrodite", setOf(Focus.Push, Focus.Legs)),
            Activity(at(2, 18), Kind.Timed, "Metis", setOf(Focus.Legs)),
            Activity(at(3, 8), Kind.Gym, "Push Day", setOf(Focus.Push)),
            Activity(at(4, 18), Kind.Run, "Бег", km = 6.0),
            Activity(at(5, 18), Kind.Timed, "Cindy", setOf(Focus.Pull)),
            Activity(at(-1, 18), Kind.Timed, "last week"),
        )
        val w = weekLoad(all, monday.plusDays(3), zone)
        assertEquals(2, w.gym); assertEquals(3, w.timed); assertEquals(1, w.runs)
        assertEquals(6.0, w.km, 0.0)
        assertEquals(3, w.warnings.size)
        assertTrue(w.warnings[0].startsWith("Тяжёлых на время уже 3"))
        assertEquals("Две тренировки на время с разрывом 24 ч, нужно от 48.", w.warnings[1])
        assertEquals("«Aphrodite» была за 38 ч до Push Day: те же мышцы, лучше от 48 ч.", w.warnings[2])
    }

    @Test fun todaysGymDay() {
        val queue = listOf(
            QueueDay(1, "Push Day", at(-6, 18), setOf(Focus.Push)),
            QueueDay(2, "Pull Day", at(-4, 18), setOf(Focus.Pull)),
            QueueDay(3, "Leg Day", at(-2, 18), setOf(Focus.Legs)),
        )
        // Nothing recent: the one not done longest.
        assertEquals(1L to null, pickGymDay(queue, emptyList(), at(0, 18)))
        // A push-up circuit yesterday: Push waits, Pull goes first.
        val circuit = listOf(Activity(at(0, 8), Kind.Timed, "Aphrodite", setOf(Focus.Push)))
        val (id, why) = pickGymDay(queue, circuit, at(0, 20))
        assertEquals(2L, id)
        assertEquals("Push Day подождёт: «Aphrodite» грузила те же мышцы 12 ч назад.", why)
        assertEquals("тренировка на время была 12 ч назад", conflictToday(emptySet(), true, circuit, at(0, 20)))
        assertNull(conflictToday(emptySet(), true, circuit, at(2, 9)))
    }

    @Test fun sRpeOfTheReport() {
        // Research topic 5, week of 5 sessions: 1905 AU, monotony 1.55, strain 2961.
        val w = loadWeek(listOf(420, 420, 360, 0, 385, 320, 0))
        assertEquals(1905, w.total)
        assertEquals(1.55, w.monotony!!, 0.01)
        assertEquals(2961.0, w.strain!!.toDouble(), 2.0) // report rounds monotony first
        assertEquals(1.90, loadWeek(listOf(420, 420, 360, 120, 385, 320, 0)).monotony!!, 0.01)
        assertNull(loadWeek(List(7) { 0 }).monotony)
        assertEquals(420, sessionLoad(60, 7))
    }

    @Test fun weekLoadLine() {
        val zone = java.time.ZoneOffset.UTC
        val monday = java.time.LocalDate.of(2026, 12, 28)
        fun day(d: Long, load: Int?) = Activity(monday.plusDays(d).atTime(18, 0).toInstant(zone).toEpochMilli(), Kind.Gym, "Push Day", load = load)
        assertNull(weekLoadText(listOf(day(0, null)), monday, zone))
        val acts = listOf(420, 420, 360, 0, 385, 320, 0).mapIndexed { i, l -> day(i.toLong(), l.takeIf { it > 0 }) }
        assertEquals("Нагрузка недели 1905 (минуты × тяжесть), монотонность 1,6", weekLoadText(acts, monday.plusDays(6), zone))
        assertEquals(3, weekPlan(3).total)
        assertEquals("Зал 2 из 3 · на время 0 из 1 · бег 1 из 1, 5,2 км", weekPlanText(WeekLoad(2, 0, 1, 5.2, emptyList()), weekPlan(5)))
    }
}
