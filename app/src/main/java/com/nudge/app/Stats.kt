package com.nudge.app

import java.time.LocalDate
import java.time.ZoneId

/* Pure Kotlin numbers behind the History tab. A null status means still open. */

fun Data.statuses(d: LocalDate, now: Long, zone: ZoneId): List<Status?> = visible(d, zone).map { status(it, now) }

/** Done as a whole percentage of everything already settled, or null when nothing is. */
fun percent(states: List<Status?>): Int? =
    states.filterNotNull().let { s -> if (s.isEmpty()) null else s.count { it == Status.TAKEN } * 100 / s.size }

/**
 * Days in a row, ending today, with everything done. Days with nothing scheduled are stepped over,
 * and a day with doses still open neither counts nor breaks the run. [id] limits it to one reminder.
 */
fun Data.streak(now: Long, zone: ZoneId, id: Long? = null): Int {
    val first = log.keys.filter { id == null || it.id == id }.minOfOrNull { it.date } ?: return 0
    val today = dayOf(now, zone)
    var run = 0
    var d = today
    while (d >= first) {
        val states = visible(d, zone).filter { id == null || it.reminder.id == id }.map { status(it, now) }
        if (states.any { it == Status.MISSED || it == Status.SKIPPED }) break
        if (states.any { it == null }) { if (d != today) break }
        else if (states.isNotEmpty()) run++
        d = d.minusDays(1)
    }
    return run
}

/** Which calendar day of a fixed-length course [today] is, and how long the course is. */
fun Reminder.courseDay(today: LocalDate): Pair<Long, Long>? = end?.let {
    val total = it.toEpochDay() - start.toEpochDay() + 1
    (today.toEpochDay() - start.toEpochDay() + 1).coerceIn(0, total) to total
}
