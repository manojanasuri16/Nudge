package com.nudge.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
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
            val sub = listOf("Due ${time(o.key.minute)}", at).filter { it.isNotBlank() }.joinToString(" · ")
            val onTap = {
                if (o.due <= now + 12 * 60 * 60_000L) {
                    val done = s == Status.TAKEN || s == Status.SKIPPED
                    // a dose from before the reminder was entered must stay visible when un-ticked
                    val next = if (!done) Status.TAKEN else if (o.due < o.reminder.since) Status.MISSED else null
                    change(if (done) "Marked not done" else "Logged") { it.mark(listOf(o.key), next, System.currentTimeMillis()) }
                }
            }
            if (s == null) Pill(o.reminder.name, sub, "tap", badge = o.reminder, onClick = onTap) else DoseRow(o.reminder, sub, s, onTap)
        }
    }
}

/** Taken = solid, skipped = grey and struck out, missed = dashed red. */
@Composable
private fun DoseRow(r: Reminder, sub: String, status: Status, onClick: () -> Unit) {
    val shape = RoundedCornerShape(40.dp)
    val taken = status == Status.TAKEN
    val missed = status == Status.MISSED
    val fg = if (taken) Color.White else Ink
    val line = if (missed) Danger else Ink
    Row(
        Modifier.fillMaxWidth().padding(bottom = 4.dp).heightIn(min = 58.dp)
            .background(if (taken) Ink else if (missed) Color(0xFFFFF0F3) else Paper, shape)
            .then(if (missed) Modifier.outline(dashed = true, color = Danger) else Modifier)
            .clip(shape).clickable(role = Role.Button, onClickLabel = if (missed) "Log late" else "Mark not done", onClick = onClick)
            .padding(start = 12.dp, end = 22.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KindBadge(r, ring = if (taken) Color.White else line)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            T(r.name, 18, FontWeight.Bold, color = fg, modifier = if (status == Status.SKIPPED) Modifier.drawBehind {
                drawLine(Ink, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.dp.toPx())
            } else Modifier)
            T(listOf(sub, when (status) { Status.SKIPPED -> "skipped"; Status.MISSED -> "missed · tap to log late"; else -> "" }).filter { it.isNotBlank() }.joinToString(" · "), 13, color = if (missed) Danger else fg)
        }
        Box(
            Modifier.size(30.dp).background(if (taken) Color.White else Color.Transparent, CircleShape).border(2.dp, if (taken) Color.White else line, CircleShape),
            Alignment.Center,
        ) { T(when (status) { Status.TAKEN -> "✓"; Status.SKIPPED -> "–"; else -> "!" }, 15, FontWeight.ExtraBold, color = if (taken) Ink else line) }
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
        val cells = List(month.atDay(1).dayOfWeek.value - 1) { null } + days.keys.toList()
        cells.chunked(7).forEach { week ->
            Row {
                (week + List(7 - week.size) { null }).forEach { d ->
                    if (d == null) Spacer(Modifier.weight(1f))
                    else Day(d, days.getValue(d), d == today, d.toEpochDay() == picked, d <= today, Modifier.weight(1f)) { picked = d.toEpochDay() }
                }
            }
        }
        T("Dark: all done. Half: some. Dashed: none.", 13, modifier = Modifier.padding(8.dp))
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
            done > 0 -> Modifier.outline(radius = 40).background(Brush.horizontalGradient(0.5f to Ink, 0.5f to Color.White), shape)
            Status.MISSED in states -> Modifier.outline(dashed = true)
            today -> Modifier.background(Coral, shape)
            else -> Modifier
        }
        Box(Modifier.padding(4.dp).then(mark), Alignment.Center) {
            val half = done > 0 && !full
            T("${d.dayOfMonth}", 14, if (today) FontWeight.ExtraBold else FontWeight.Normal,
                modifier = if (half) Modifier.background(Color.White, CircleShape).padding(horizontal = 5.dp, vertical = 1.dp) else Modifier,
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
