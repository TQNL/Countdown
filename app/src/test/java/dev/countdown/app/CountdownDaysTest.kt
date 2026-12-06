// SPDX-License-Identifier: GPL-3.0-or-later
package dev.countdown.app
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test
class CountdownDaysTest {
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val start = Instant.parse("2026-12-13T10:00:00Z")
    private fun at(seconds: Long) = countdownDayDetail(start.toEpochMilli(), false, start.plusSeconds(seconds), zone)
    @Test fun neverRoundsRemainingDaysPastTheStart() {
        assertEquals("6 days left", at(-7*86400+1).description)
        assertEquals("1 day left", at(-86400).description)
        assertEquals("Less than 1 day left", at(-86399).description)
        assertEquals("<1d", at(-1).compact)
    }
    @Test fun changesDirectionAtTheExactStart() {
        assertEquals("Now", at(0).description)
        assertEquals("Less than 1 day ago", at(1).description)
        assertEquals("<1d ago", at(1).compact)
        assertEquals("1 day ago", at(86400).description)
        assertEquals("2 days ago", at(2*86400).description)
    }
    @Test fun crossingMidnightDoesNotInventAFullElapsedDay() {
        val begin = Instant.parse("2026-12-12T22:59:59Z")
        assertEquals("Less than 1 day ago", countdownDayDetail(begin.toEpochMilli(), false,
            begin.plusSeconds(2), zone).description)
    }
    @Test fun allDayStartsAtFirstLocalMidnightInBothModes() {
        val encoded = Instant.parse("2026-12-13T00:00:00Z").toEpochMilli()
        for (name in listOf("Europe/Amsterdam", "America/Los_Angeles", "Pacific/Auckland")) {
            val z = ZoneId.of(name)
            val midnight = java.time.LocalDate.parse("2026-12-13").atStartOfDay(z).toInstant()
            assertEquals(midnight, countdownTarget(encoded, true, z))
            assertEquals("Less than 1 day left", countdownDayDetail(encoded, true, midnight.minusMillis(1), z).description)
            assertEquals("Now", countdownDayDetail(encoded, true, midnight, z).description)
            assertEquals("Less than 1 day ago", countdownDayDetail(encoded, true, midnight.plusMillis(1), z).description)
            assertEquals("ago", countdownHours(encoded, true, midnight.plusSeconds(12*3600), z).direction)
        }
    }
    @Test fun daylightSavingAndLeapDaysUseTheActualStartInstant() {
        for (date in listOf("2026-03-30", "2026-10-26", "2028-03-01")) {
            val encoded = Instant.parse("${date}T00:00:00Z").toEpochMilli()
            val target = countdownTarget(encoded, true, zone)
            assertEquals("1 day left", countdownDayDetail(encoded, true, target.minusSeconds(86400), zone).description)
            assertEquals("Less than 1 day left", countdownDayDetail(encoded, true, target.minusSeconds(86399), zone).description)
            assertEquals("Less than 1 day ago", countdownDayDetail(encoded, true, target.plusSeconds(1), zone).description)
        }
    }
    @Test fun switchingHoursDoesNotChangeTheTargetOrDirection() {
        for (allDay in listOf(true,false)) for (seconds in listOf(-90000L,-3600,-1,0,1,3600,90000)) {
            val target = countdownTarget(start.toEpochMilli(), allDay, zone)
            val now = target.plusSeconds(seconds)
            val day = countdownDayDetail(start.toEpochMilli(), allDay, now, zone)
            val hour = countdownHours(start.toEpochMilli(), allDay, now, zone)
            assertEquals(hour.past, day.past)
            assertEquals(hour.status == "Now", day.now)
            assertEquals(hour.days, day.days)
        }
    }
}
