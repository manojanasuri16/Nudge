package com.nudge.app

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/* Pure Kotlin: no Android types, covered by ModelTest. Times are epoch millis. */

enum class Kind(val label: String) { TASK("Task"), HABIT("Habit"), SUPPLEMENT("Supplement"), MEDICINE("Medicine"), WORKOUT("Workout");
    val isPill get() = this == MEDICINE || this == SUPPLEMENT
}
enum class Repeat { DAILY, WEEKDAYS, EVERY_N_DAYS, ONCE }
enum class Status { TAKEN, SKIPPED, MISSED }

data class Reminder(
    val id: Long,
    val kind: Kind,
    val name: String,
    val detail: String = "",
    val times: List<Int>,          // minutes after midnight
    val repeat: Repeat = Repeat.DAILY,
    val weekdays: Int = 127,       // bit 0 = Monday
    val everyDays: Int = 2,
    val start: LocalDate,
    val end: LocalDate? = null,    // inclusive
    val paused: Boolean = false,
    val stock: Int? = null,
    val since: Long = 0,           // occurrences before this are never reported as missed
    val alarm: Boolean = false,    // ring like an alarm instead of a single notification sound
    val custom: String = "",       // user's own category name; such reminders are of kind TASK
    val tint: Int = 0,             // colour of the custom category
)

val Reminder.label get() = custom.ifBlank { kind.label }

/** True once nothing more will ever be scheduled. */
fun Reminder.ended(today: LocalDate) = if (repeat == Repeat.ONCE) start < today else end != null && end < today

data class Key(val id: Long, val date: LocalDate, val minute: Int) {
    override fun toString() = "$id|$date|$minute"
    companion object {
        fun parse(s: String): Key = s.split("|").let { Key(it[0].toLong(), LocalDate.parse(it[1]), it[2].toInt()) }
    }
}

data class Entry(val status: Status, val at: Long)

data class Data(
    val reminders: List<Reminder> = emptyList(),
    val log: Map<Key, Entry> = emptyMap(),
    val snoozes: Map<Key, Long> = emptyMap(),
    val lock: Boolean = false,
    val hideNames: Boolean = false,
    val snoozeMinutes: Int = 15,
    val lastBackup: Long = 0,
)

data class Occurrence(val reminder: Reminder, val key: Key, val due: Long)

const val NAG_AFTER = 15 * 60_000L
const val MISSED_AFTER = 60 * 60_000L
private const val CATCH_UP = 12 * 60 * 60_000L

fun Reminder.runsOn(d: LocalDate): Boolean {
    if (d < start || (end != null && d > end)) return false
    return when (repeat) {
        Repeat.DAILY -> true
        Repeat.ONCE -> d == start
        Repeat.WEEKDAYS -> weekdays and (1 shl (d.dayOfWeek.value - 1)) != 0
        Repeat.EVERY_N_DAYS -> ChronoUnit.DAYS.between(start, d) % everyDays.coerceAtLeast(1) == 0L
    }
}

fun millis(d: LocalDate, minute: Int, zone: ZoneId): Long =
    d.atTime(minute / 60, minute % 60).atZone(zone).toInstant().toEpochMilli()

fun dayOf(t: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()

/** Scheduled occurrences on one day, ignoring pause. */
fun Data.on(d: LocalDate, zone: ZoneId): List<Occurrence> = reminders.filter { it.runsOn(d) }
    .flatMap { r -> r.times.map { Occurrence(r, Key(r.id, d, it), millis(d, it, zone)) } }
    .sortedBy { it.due }

/** Logged status, or MISSED once an hour has passed. null = still open. */
fun Data.status(o: Occurrence, now: Long): Status? {
    log[o.key]?.let { return it.status }
    if (o.reminder.paused || o.due < o.reminder.since) return null
    return if (now > maxOf(o.due, snoozes[o.key] ?: 0) + MISSED_AFTER) Status.MISSED else null
}

/** What belongs on a day's screen: logged entries, plus anything scheduled since the reminder was set up. */
fun Data.visible(d: LocalDate, zone: ZoneId): List<Occurrence> {
    val scheduled = on(d, zone).filter { it.key in log || (!it.reminder.paused && it.due >= it.reminder.since) }
    val shown = scheduled.mapTo(HashSet()) { it.key }
    // Entries logged at times the reminder no longer has (it was edited) stay in history.
    val old = log.keys.filter { it.date == d && it !in shown }.mapNotNull { k ->
        reminders.find { it.id == k.id }?.let { Occurrence(it, k, millis(d, k.minute, zone)) }
    }
    return (scheduled + old).sortedBy { it.due }
}

/** The moments an open occurrence should alert: when due and 15 minutes later, restarted by a snooze. */
private fun Data.alerts(o: Occurrence): List<Long> {
    val base = snoozes[o.key] ?: o.due
    return listOf(base, base + NAG_AFTER)
}

private fun Data.open(from: LocalDate, to: LocalDate, zone: ZoneId): List<Occurrence> =
    generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.flatMap { on(it, zone) }
        .filter { it.key !in log && !it.reminder.paused && it.due >= it.reminder.since }.toList()

/** Next moment after [after] that needs an alarm. */
fun Data.nextAlert(after: Long, zone: ZoneId): Long? {
    val today = dayOf(after, zone)
    // every-N-days can be up to a year apart
    return open(today.minusDays(1), today.plusDays(366), zone).asSequence()
        .flatMap { alerts(it).asSequence() }.filter { it > after }.minOrNull()
}

/** Occurrences with an alert in (after, now]. Anything over 12 hours old is left as missed. */
fun Data.dueBetween(after: Long, now: Long, zone: ZoneId): List<Occurrence> =
    open(dayOf(now, zone).minusDays(1), dayOf(now, zone), zone)
        .filter { o -> o.due > now - CATCH_UP && alerts(o).any { it > after && it <= now } }

/** Taken / skipped / cleared (status null). Keeps pill stock in step. */
fun Data.mark(keys: Collection<Key>, status: Status?, now: Long): Data {
    var next = this
    for (k in keys) {
        val before = next.log[k]?.status
        val delta = (if (before == Status.TAKEN) 1 else 0) - (if (status == Status.TAKEN) 1 else 0)
        next = next.copy(
            log = if (status == null) next.log - k else next.log + (k to Entry(status, now)),
            snoozes = next.snoozes - k,
            reminders = next.reminders.map { r -> if (r.id == k.id && r.stock != null) r.copy(stock = (r.stock + delta).coerceAtLeast(0)) else r },
        )
    }
    return next
}

fun Data.snooze(keys: Collection<Key>, now: Long): Data = copy(snoozes = snoozes + keys.map { it to now + snoozeMinutes * 60_000L })

/** Writes down past misses so that editing or pausing a reminder does not erase its history. */
private fun Data.freeze(r: Reminder, now: Long, zone: ZoneId): Data {
    if (r.paused) return this
    val from = maxOf(dayOf(r.since, zone), r.start, dayOf(now, zone).minusDays(60))
    val missed = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= dayOf(now, zone) }
        .flatMap { on(it, zone) }.filter { it.reminder.id == r.id && status(it, now) == Status.MISSED }
        .associate { it.key to (log[it.key] ?: Entry(Status.MISSED, now)) }
    return copy(log = log + missed)
}

/** Add or replace. [r].since is set to now so new times never show up as already missed. */
fun Data.save(r: Reminder, now: Long, zone: ZoneId): Data {
    val old = reminders.find { it.id == r.id }
    val base = if (old == null) this else freeze(old, now, zone)
    val fresh = r.copy(since = now - now % 60_000)
    return base.copy(
        reminders = if (old == null) base.reminders + fresh else base.reminders.map { if (it.id == r.id) fresh else it },
        snoozes = base.snoozes.filterKeys { it.id != r.id },
    )
}

/** For a course begun before it was entered: logs every earlier dose as taken. Stock is the count left now, so it is not touched. */
fun Data.backfill(id: Long, now: Long, zone: ZoneId): Data {
    val r = reminders.find { it.id == id } ?: return this
    val earlier = generateSequence(r.start) { it.plusDays(1) }.takeWhile { it <= dayOf(now, zone) }
        .flatMap { on(it, zone) }.filter { it.reminder.id == id && it.due <= now && it.key !in log }
        .associate { it.key to Entry(Status.TAKEN, 0) } // 0: the real time is unknown
    return copy(log = log + earlier)
}

fun Data.delete(id: Long): Data = copy(
    reminders = reminders.filter { it.id != id },
    log = log.filterKeys { it.id != id },
    snoozes = snoozes.filterKeys { it.id != id },
)
