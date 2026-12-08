package com.nudge.app

import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val zone: ZoneId get() = ZoneId.systemDefault()
private typealias Change = (String, (Data) -> Data) -> Unit

private fun dayTitle(d: LocalDate, today: LocalDate): String = when (d) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> d.format(DateTimeFormatter.ofPattern("EEEE d MMM"))
}

@Composable
fun HistoryScreen(data: Data, change: Change) {
    val now = rememberNow()
    val today = dayOf(now, zone)
    val streak = remember(data, now) { data.streak(now, zone) }

    Page("History", if (streak == 1) "1 day streak" else "$streak day streak") {
        Month(data, now, today, streak, change)
    }
}

/** One day's doses. Tapping logs a dose, or takes the log back. */
@Composable
private fun DayList(data: Data, d: LocalDate, now: Long, today: LocalDate, color: Color, change: Change) {
    val day = data.visible(d, zone)
    val states = day.map { data.status(it, now) }
    Compartment(dayTitle(d, today), color, if (day.isEmpty()) "" else "${states.count { it == Status.TAKEN }} of ${day.size}") {
        if (day.isEmpty()) T("Nothing logged or scheduled.", 14)
        day.zip(states).forEach { (o, s) ->
            val logged = data.log[o.key]?.at ?: 0
            // backfilled doses carry no time; a time on another day would mislead
            val at = if (s == Status.TAKEN && logged > 0 && dayOf(logged, zone) == o.key.date) {
                val t = Instant.ofEpochMilli(logged).atZone(zone)
                "taken " + time(t.hour * 60 + t.minute)
            } else ""
            val end = when (s) { Status.TAKEN -> "done"; Status.SKIPPED -> "skipped"; Status.MISSED -> "log late"; null -> "tap" }
            Pill(o.reminder.name, listOf("Due ${time(o.key.minute)}", at).filter { it.isNotBlank() }.joinToString(" · "), end, open = s != Status.MISSED) {
                if (o.due > now + 12 * 60 * 60_000L) return@Pill
                val done = s == Status.TAKEN || s == Status.SKIPPED
                // a dose from before the reminder was entered must stay visible when un-ticked
                val next = if (!done) Status.TAKEN else if (o.due < o.reminder.since) Status.MISSED else null
                change(if (done) "Marked not done" else "Logged") { it.mark(listOf(o.key), next, System.currentTimeMillis()) }
            }
        }
    }
}

@Composable
private fun Month(data: Data, now: Long, today: LocalDate, streak: Int, change: Change) {
    var shown by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    var picked by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    val month = YearMonth.parse(shown)
    val days = remember(data, now, shown) {
        (1..month.lengthOfMonth()).map { month.atDay(it) }
            .associateWith { if (it > today) emptyList() else data.statuses(it, now, zone) }
    }
    val all = days.values.flatten()

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Stat("$streak", "day streak", Sun, Modifier.weight(1f))
        Stat(percent(all)?.let { "$it%" } ?: "–", "this month", Coral, Modifier.weight(1f))
        Stat("${all.count { it == Status.TAKEN }}", "doses taken", Mint, Modifier.weight(1f))
    }

    Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(28.dp)).padding(8.dp)) {
        fun move(by: Long) {
            val next = month.plusMonths(by)
            shown = next.toString()
            picked = (if (next == YearMonth.from(today)) today else next.atDay(1)).toEpochDay()
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ move(-1) }, Modifier.semantics { contentDescription = "Previous month" }) { T("‹", 22, FontWeight.ExtraBold) }
            Box(Modifier.weight(1f), Alignment.Center) { T(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), 16, FontWeight.ExtraBold) }
            TextButton({ move(1) }, Modifier.semantics { contentDescription = "Next month" }, enabled = month < YearMonth.from(today)) { T("›", 22, FontWeight.ExtraBold) }
        }
        Row { "MTWTFSS".forEach { c -> Box(Modifier.weight(1f), Alignment.Center) { T("$c", 13) } } }
        AnimatedContent(
            month,
            transitionSpec = {
                val way = if (targetState > initialState) 1 else -1
                (slideInHorizontally { way * it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -way * it / 3 } + fadeOut())
            },
            label = "month",
        ) { m ->
            // the outgoing month keeps drawing during the slide, so it computes its own days
            val inside = if (m == month) days else remember(data, m) {
                (1..m.lengthOfMonth()).map { m.atDay(it) }.associateWith { if (it > today) emptyList() else data.statuses(it, now, zone) }
            }
            Column {
                val cells = List(m.atDay(1).dayOfWeek.value - 1) { null } + inside.keys.toList()
                cells.chunked(7).forEach { week ->
                    Row {
                        (week + List(7 - week.size) { null }).forEach { d ->
                            if (d == null) Spacer(Modifier.weight(1f))
                            else Day(d, inside.getValue(d), d == today, d.toEpochDay() == picked, d <= today, Modifier.weight(1f)) { picked = d.toEpochDay() }
                        }
                    }
                }
            }
        }
        T("Dark: all done. Outlined: some. Dashed: missed.", 13, modifier = Modifier.padding(8.dp))
    }

    DayList(data, LocalDate.ofEpochDay(picked), now, today, Mint, change)
}

@Composable
private fun Day(d: LocalDate, states: List<Status?>, today: Boolean, picked: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val done = states.count { it == Status.TAKEN }
    val full = states.isNotEmpty() && done == states.size
    val label = "${d.dayOfMonth}, $done of ${states.size} done"
    Surface(
        selected = picked, onClick = onClick, enabled = enabled, shape = CircleShape,
        color = if (picked) Sun else Color.Transparent,
        modifier = modifier.aspectRatio(1f).semantics { contentDescription = label },
    ) {
        val shape = CircleShape
        val mark = when {
            full -> Modifier.background(Ink, shape)
            done > 0 -> Modifier.outline(radius = 40)
            Status.MISSED in states -> Modifier.outline(dashed = true)
            today -> Modifier.background(Coral, shape)
            else -> Modifier
        }
        Box(Modifier.padding(4.dp).then(mark), Alignment.Center) {
            T("${d.dayOfMonth}", 14, if (today) FontWeight.ExtraBold else FontWeight.Normal,
                color = if (full) Color.White else if (enabled) Ink else Ink.copy(alpha = 0.35f))
        }
    }
}

@Composable
internal fun Stat(value: String, label: String, color: Color, modifier: Modifier) {
    Column(modifier.background(color, RoundedCornerShape(22.dp)).padding(12.dp)) {
        T(value, 26, FontWeight.ExtraBold)
        T(label, 12)
    }
}
