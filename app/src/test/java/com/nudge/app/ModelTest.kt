package com.nudge.app

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class ModelTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val day = LocalDate.of(2026, 12, 8) // Tuesday
    private fun at(h: Int, m: Int = 0, d: LocalDate = day) = millis(d, h * 60 + m, zone)
    private val med = Reminder(1, Kind.MEDICINE, "Amox", times = listOf(8 * 60, 20 * 60), start = day, end = day.plusDays(6), stock = 14)
    private val data = Data(listOf(med))
    private val key = Key(1, day, 8 * 60)

    @Test fun courseHasStartAndInclusiveEnd() {
        assertFalse(med.runsOn(day.minusDays(1)))
        assertTrue(med.runsOn(day.plusDays(6)))
        assertFalse(med.runsOn(day.plusDays(7)))
    }

    @Test fun weekdaysAndEveryNDays() {
        val tue = med.copy(repeat = Repeat.WEEKDAYS, weekdays = 0b10, end = null)
        assertTrue(tue.runsOn(day)); assertFalse(tue.runsOn(day.plusDays(1))); assertTrue(tue.runsOn(day.plusDays(7)))
        val third = med.copy(repeat = Repeat.EVERY_N_DAYS, everyDays = 3, end = null)
        assertTrue(third.runsOn(day.plusDays(3))); assertFalse(third.runsOn(day.plusDays(2)))
    }

    @Test fun alarmIsDueThenNagThenNextDose() {
        assertEquals(at(8), data.nextAlert(at(7), zone))
        assertEquals(at(8, 15), data.nextAlert(at(8), zone))
        assertEquals(at(20), data.nextAlert(at(8, 15), zone))
        assertEquals(listOf(key), data.dueBetween(at(7), at(8), zone).map { it.key })
    }

    @Test fun takenStopsTheNagAndCountsStock() {
        val taken = data.mark(listOf(key), Status.TAKEN, at(8, 1))
        assertEquals(at(20), taken.nextAlert(at(8, 1), zone))
        assertEquals(13, taken.reminders[0].stock)
        assertEquals(14, taken.mark(listOf(key), null, at(8, 2)).reminders[0].stock)
    }

    @Test fun snoozeMovesTheAlert() {
        val s = data.snooze(listOf(key), at(8, 5))
        assertEquals(at(8, 20), s.nextAlert(at(8, 5), zone))
        assertNull(s.status(s.on(day, zone)[0], at(9, 10)))
        assertEquals(Status.MISSED, s.status(s.on(day, zone)[0], at(9, 21)))
    }

    @Test fun lastDoseOfCourseHasNoLaterAlarm() {
        assertNull(data.nextAlert(at(20, 15, day.plusDays(6)), zone))
    }

    @Test fun rebootDoesNotReplayOldAlerts() {
        assertTrue(data.dueBetween(at(7), at(8, 0, day.plusDays(3)), zone).all { it.due > at(20, 0, day.plusDays(1)) })
    }

    @Test fun addingMidDayDoesNotInventMisses() {
        val d = Data().save(med, at(12), zone)
        assertEquals(listOf(20 * 60), d.visible(day, zone).map { it.key.minute })
    }

    @Test fun editingKeepsPastMisses() {
        val d = data.save(med.copy(times = listOf(9 * 60)), at(12), zone)
        assertEquals(Status.MISSED, d.log[key]?.status)
        assertTrue(d.visible(day, zone).any { it.key == key })
    }

    @Test fun pausedIsSilent() {
        assertNull(Data(listOf(med.copy(paused = true))).nextAlert(at(7), zone))
    }

    @Test fun fileRoundTrip() {
        val d = data.mark(listOf(key), Status.SKIPPED, 5).snooze(listOf(Key(1, day, 1200)), 9).copy(lock = true)
        assertEquals(d, parseData(d.toJson()))
        assertThrows(Exception::class.java) { parseData("{}") }
    }

    @Test fun backfillLogsEarlierDosesOnceAndKeepsStock() {
        val zone = java.time.ZoneId.of("UTC")
        val now = millis(day.plusDays(2), 12 * 60, zone)
        val d = Data().save(med.copy(alarm = true), now, zone).backfill(med.id, now, zone)
        assertEquals(5, d.log.values.count { it.status == Status.TAKEN }) // 2 + 2 + this morning
        assertEquals(14, d.reminders.single().stock)
        assertEquals(d, d.backfill(med.id, now, zone))
        assertEquals(d, parseData(d.toJson()))
    }

    @Test fun streakCountsFullDaysAndIgnoresOpenToday() {
        val zone = java.time.ZoneId.of("UTC")
        val now = millis(day.plusDays(2), 12 * 60, zone)
        val d = Data().save(med, now, zone).backfill(med.id, now, zone)
        assertEquals(2, d.streak(now, zone)) // two full days; tonight's dose is still open
        val broken = d.mark(listOf(Key(med.id, day.plusDays(1), 8 * 60)), Status.SKIPPED, now)
        assertEquals(0, broken.streak(now, zone))
        assertEquals(50, percent(listOf(Status.TAKEN, Status.MISSED, null)))
    }

    @Test fun onceRunsOnOneDayAndCustomCategorySurvivesBackup() {
        val r = med.copy(kind = Kind.TASK, repeat = Repeat.ONCE, end = null, custom = "Study", tint = 2)
        assertEquals(listOf(true, false), listOf(r.runsOn(day), r.runsOn(day.plusDays(1))))
        assertEquals(true, r.ended(day.plusDays(1)))
        assertEquals("Study", r.label)
        val d = Data(reminders = listOf(r))
        assertEquals(d, parseData(d.toJson()))
    }
}
