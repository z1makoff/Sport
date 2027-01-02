package com.z1makoff.sport.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ResearchStep1Test {
    private fun lift(kg: Double?, target: Int?, vararg reps: Int, sets: Int = reps.size, body: Double? = null, at: Long = 0) =
        PastLift(kg, target, sets, reps.toList(), bodyWeightKg = body, startedAt = at)

    @Test fun addWeightAfterMargin() {
        val hint = loadHint("Bench Press", listOf(lift(80.0, 6, 8, 8, 8, 8)), 80.0)
        assertEquals(82.5, (hint as LoadHint.AddWeight).kg, 0.001)
        assertEquals("Пробуем 82,5 кг?", loadHintText(hint))
    }

    @Test fun planDoneOnceIsNotEnough() {
        assertNull(loadHint("Bench Press", listOf(lift(80.0, 6, 6, 6, 6, 6)), 80.0))
        assertNull(loadHint("Bench Press", listOf(lift(80.0, 6, 6, 6, 6, 5), lift(80.0, 6, 6, 6, 6, 6)), 80.0))
    }

    @Test fun twoForTwo() {
        val hint = loadHint("Bench Press", listOf(lift(80.0, 6, 6, 6, 6, 6), lift(80.0, 6, 7, 6, 6, 6)), 80.0)
        assertEquals(82.5, (hint as LoadHint.AddWeight).kg, 0.001)
        // The earlier one was lighter: it does not count.
        assertNull(loadHint("Bench Press", listOf(lift(80.0, 6, 6, 6, 6, 6), lift(77.5, 6, 7, 6, 6, 6)), 80.0))
    }

    @Test fun nothingWhenWeightAlreadyChanged() {
        assertNull(loadHint("Bench Press", listOf(lift(80.0, 6, 8, 8, 8, 8)), 82.5))
        assertNull(loadHint("Bench Press", emptyList(), 80.0))
    }

    @Test fun beltForBodyWeight() {
        val hint = loadHint("Pull-Ups", listOf(lift(null, 10, 10, 11, 10), lift(null, 10, 12, 10, 10)), null)
        assertEquals(2.5, (hint as LoadHint.AddBelt).kg, 0.001)
        assertNull(loadHint("Pull-Ups", listOf(lift(null, 10, 10, 9, 10), lift(null, 10, 12, 10, 10)), null))
        assertNull(loadHint("Toes to Bar", listOf(lift(null, null, 20, 20, 20), lift(null, null, 20, 20, 20)), null))
        // Push-ups need 20 in every set.
        assertNull(loadHint("Push-Ups", listOf(lift(null, null, 19, 20), lift(null, null, 22, 20)), null))
    }

    @Test fun weightedMaxUsesThreshold() {
        val hint = loadHint("Dips", listOf(lift(20.0, null, 12, 10, 10), lift(20.0, null, 13, 11, 10)), 20.0)
        assertEquals(22.5, (hint as LoadHint.AddWeight).kg, 0.001)
        assertNull(loadHint("Dips", listOf(lift(20.0, null, 12, 10, 9), lift(20.0, null, 13, 11, 10)), 20.0))
    }

    @Test fun smallDumbbellsAskForRepsFirst() {
        val twelve = listOf(lift(8.0, null, 12, 12, 12), lift(8.0, null, 12, 12, 12))
        val more = loadHint("Lateral Raises", twelve, 8.0) as LoadHint.MoreReps
        assertEquals(15, more.reps)
        assertEquals(9.0, more.nextKg, 0.001)
        val fifteen = loadHint("Lateral Raises", listOf(lift(8.0, null, 15, 15, 16)), 8.0)
        assertEquals(9.0, (fifteen as LoadHint.AddWeight).kg, 0.001)
        // 10 → 11 kg is exactly 10%: the normal rule.
        val curls = loadHint("Hammer Curls", listOf(lift(10.0, 12, 12, 12, 14)), 10.0)
        assertEquals(11.0, (curls as LoadHint.AddWeight).kg, 0.001)
    }

    @Test fun heavierBodyIsProgress() {
        val history = listOf(lift(20.0, 6, 6, 6, 6, 6, body = 80.0))
        assertEquals(2.0, heavierBodyProgress("Pull-Ups", history, 20.0, 82.0, 24)!!, 0.001)
        assertNull(heavierBodyProgress("Pull-Ups", history, 20.0, 80.5, 24))
        assertNull(heavierBodyProgress("Pull-Ups", history, 20.0, 82.0, 23))
        assertNull(heavierBodyProgress("Bench Press", history, 20.0, 82.0, 24))
    }

    @Test fun repRanges() {
        assertEquals(6 to 8, parseRepRange("6-8"))
        assertEquals(6 to 8, parseRepRange("6–8"))
        assertEquals(8 to null, parseRepRange("8"))
        assertEquals(8 to null, parseRepRange("8-8"))
        assertNull(parseRepRange("8-6"))
        assertNull(parseRepRange("abc"))
        assertEquals("6–8 × 4", planRangeLabel(6, 8, 4))
        assertEquals("8 × 3", planRangeLabel(8, null, 3))
        assertTrue(rangeBeaten(6, 8, 3, listOf(8, 8, 9)))
        assertFalse(rangeBeaten(6, 8, 3, listOf(8, 7, 9)))
        // The top of the range decides the load hint.
        assertNull(loadHint("Bench Press", listOf(PastLift(80.0, 6, 4, listOf(7, 7, 7, 7), targetRepsMax = 8)), 80.0))
        val hint = loadHint("Bench Press", listOf(PastLift(80.0, 6, 4, listOf(10, 10, 10, 10), targetRepsMax = 8)), 80.0)
        assertEquals(82.5, (hint as LoadHint.AddWeight).kg, 0.001)
    }

    @Test fun stalls() {
        val day = 24L * 3600 * 1000
        val falling = listOf(lift(80.0, 6, 5, 5, 5, 5, at = 30 * day), lift(80.0, 6, 6, 6, 5, 5, at = 27 * day), lift(80.0, 6, 6, 6, 6, 6, at = 24 * day))
        assertEquals(StallHint.Falling(2, null), stallHint(falling, 31 * day, null))
        assertTrue(stallText(stallHint(falling, 31 * day, 700)!!).contains("дефиците"))
        val flat = listOf(
            lift(80.0, 6, 6, 6, 6, 6, at = 40 * day), lift(80.0, 6, 6, 6, 6, 6, at = 33 * day),
            lift(80.0, 6, 6, 6, 6, 6, at = 26 * day), lift(80.0, 6, 6, 6, 6, 6, at = 19 * day),
        )
        assertEquals(StallHint.Flat(3, null), stallHint(flat, 41 * day, null))
        val growing = listOf(lift(82.5, 6, 6, 6, 6, 6, at = 40 * day)) + flat.drop(1)
        assertNull(stallHint(growing, 41 * day, null))
        assertNull(stallHint(falling.take(2), 31 * day, null))
    }

    private val today = LocalDate.of(2026, 12, 31)

    @Test fun tdeeFromWeightTrend() {
        val weights = (1..28).filter { it % 2 == 0 }.map { WeightPoint(today.minusDays(it.toLong()), 80.0 + 0.05 * it) }
        val food = (1..28).associate { today.minusDays(it.toLong()) to 2000 }
        val (est, _) = tdeeByWeight(weights, food, today)
        // Losing 0.05 kg a day: 2000 + 0.05 × 7700 = 2385.
        assertEquals(2385, est!!.kcal)
        assertEquals(-0.35, est.kgPerWeek, 0.001)
        assertEquals(2000, est.intake)
        // Today does not count, nor days marked incomplete.
        val withToday = food + (today to 500)
        assertEquals(2385, tdeeByWeight(weights, withToday, today).first!!.kcal)
        val partial = food + (today.minusDays(1) to 300)
        assertEquals(2385, tdeeByWeight(weights, partial, today, incomplete = setOf(today.minusDays(1))).first!!.kcal)
    }

    @Test fun tdeeNeedsEnoughData() {
        val weights = listOf(WeightPoint(today.minusDays(10), 80.0), WeightPoint(today.minusDays(1), 79.5))
        val food = (1..5).associate { today.minusDays(it.toLong()) to 2000 }
        val (est, missing) = tdeeByWeight(weights, food, today)
        assertNull(est)
        assertEquals(TdeeMissing(9, 5, 2), missing)
        assertEquals("Расход по весу появится, когда наберётся: взвешивания ещё 5 дн., ещё 1 взвеш., ещё 3 дн. с едой", tdeeMissingText(missing))
    }

    @Test fun kcalGoal() {
        // Lose 0.5% of 80 kg a week: 0.4 × 7700 / 7 = 440 below the burn.
        assertEquals(1960, suggestedKcalGoal(2400, 80.0, WeightDirection.LOSE, null))
        assertEquals(2150, suggestedKcalGoal(2400, 80.0, WeightDirection.LOSE, 2300))
        assertEquals(2620, suggestedKcalGoal(2400, 80.0, WeightDirection.GAIN, null))
        assertNull(suggestedKcalGoal(2400, 80.0, WeightDirection.HOLD, 2390))
    }

    @Test fun bracelet() {
        val days = (1..8).map { today.minusDays(it.toLong()) }
        val band = days.associateWith { 2800.0 }
        assertEquals(400, braceletBias(2400, band, days.toSet()))
        assertNull(braceletBias(2400, band, days.take(6).toSet()))
        assertEquals("Браслет завышает расход на ~400 ккал в день", braceletBiasText(400))
        assertEquals("Браслет занижает расход на ~120 ккал в день", braceletBiasText(-120))
    }

    @Test fun deficit() {
        val food = (1..7).associate { today.minusDays(it.toLong()) to 1800 }
        assertEquals(600, dailyDeficit(2400, food, today))
        assertNull(dailyDeficit(null, food, today))
        assertTrue(deficitWarning(600)!!.startsWith("Дефицит ~600"))
        assertNull(deficitWarning(400))
    }

    @Test fun pulseWaitsAMinute() {
        assertFalse(pulseReadyCue(30_000, 100, 110, false))
        assertTrue(pulseReadyCue(60_000, 100, 110, false))
        assertFalse(pulseReadyCue(60_000, 100, 110, true))
        assertFalse(pulseReadyCue(90_000, 120, 110, false))
        assertFalse(pulseReadyCue(90_000, 100, 0, false))
        assertTrue(pulseStillHigh(120_000, 125, 110))
        assertFalse(pulseStillHigh(45_000, 125, 110))
        assertFalse(pulseStillHigh(120_000, null, 110))
        assertTrue(pulseUnreliable(true, false, 0))
        assertTrue(pulseUnreliable(true, true, 30_000))
        assertFalse(pulseUnreliable(true, true, 61_000))
    }
}
