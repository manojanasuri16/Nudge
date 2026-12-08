package com.nudge.app

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.text.font.FontWeight
import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

private val presets = listOf("Morning" to 8 * 60, "Noon" to 13 * 60, "Night" to 20 * 60)

@Composable
private fun Field(label: String, value: String, number: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), singleLine = true, label = { Text(label) }, shape = RoundedCornerShape(24.dp),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            keyboardType = if (number) KeyboardType.Number else KeyboardType.Text,
        ),
        colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Color.White, unfocusedContainerColor = Color.White),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditScreen(activity: MainActivity, old: Reminder?, go: (String) -> Unit) {
    val today = LocalDate.now()
    var kind by rememberSaveable { mutableStateOf(old?.kind ?: Kind.TASK) }
    var custom by rememberSaveable { mutableStateOf(old?.custom ?: "") }
    var tint by rememberSaveable { mutableIntStateOf(old?.tint ?: 0) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf(old?.name ?: "") }
    var detail by rememberSaveable { mutableStateOf(old?.detail ?: "") }
    // stored as text so it survives rotation and the lock screen
    var timesText by rememberSaveable { mutableStateOf((old?.times ?: listOf(8 * 60)).joinToString(",")) }
    val times = timesText.split(",").filter { it.isNotEmpty() }.map { it.toInt() }
    var repeat by rememberSaveable { mutableStateOf(old?.repeat ?: Repeat.DAILY) }
    var weekdays by rememberSaveable { mutableIntStateOf(old?.weekdays ?: 127) }
    var everyDays by rememberSaveable { mutableStateOf("${old?.everyDays ?: 2}") }
    var startDay by rememberSaveable { mutableLongStateOf((old?.start ?: today).toEpochDay()) }
    var endDay by rememberSaveable { mutableStateOf(old?.end?.toEpochDay()) }
    var stock by rememberSaveable { mutableStateOf(old?.stock?.toString() ?: "") }
    var hours by remember { mutableStateOf(false) }
    var alarm by rememberSaveable { mutableStateOf(old?.alarm ?: false) }
    var tookEarlier by rememberSaveable { mutableStateOf(false) }
    val start = LocalDate.ofEpochDay(startDay)
    val end = endDay?.let(LocalDate::ofEpochDay)
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        go(if (old == null) "today" else "detail:${old.id}")
    }

    // reads the current text, not the list captured when a dialog was opened
    fun setTimes(next: Collection<Int>) { timesText = next.distinct().sorted().joinToString(",") }
    fun pickDate(initial: LocalDate, onPick: (LocalDate) -> Unit) =
        DatePickerDialog(activity, { _, y, m, d -> onPick(LocalDate.of(y, m + 1, d)) }, initial.year, initial.monthValue - 1, initial.dayOfMonth).show()

    val every = everyDays.toIntOrNull()?.takeIf { it in 1..365 }
    val valid = name.isNotBlank() && times.isNotEmpty() && (end == null || end >= start) &&
        (repeat != Repeat.ONCE || times.any { millis(start, it, ZoneId.systemDefault()) > System.currentTimeMillis() }) &&
        (repeat != Repeat.WEEKDAYS || weekdays != 0) && (repeat != Repeat.EVERY_N_DAYS || every != null)

    fun save() {
        val r = Reminder(
            id = old?.id ?: System.currentTimeMillis(), kind = kind, name = name.trim(), detail = detail.trim(),
            times = times.toList(), repeat = repeat, weekdays = weekdays, everyDays = every ?: 2,
            start = start, end = if (repeat == Repeat.ONCE) null else end, alarm = alarm, custom = custom, tint = tint, paused = old?.paused ?: false,
            stock = if (kind.isPill) stock.toIntOrNull() else null,
        )
        Store.update(activity) {
            val now = System.currentTimeMillis()
            val saved = it.save(r, now, ZoneId.systemDefault())
            if (tookEarlier && start < today && repeat != Repeat.ONCE) saved.backfill(r.id, now, ZoneId.systemDefault()) else saved
        }
        // Ask for notifications at the moment they first matter.
        if (Build.VERSION.SDK_INT >= 33 && !NotificationManagerCompat.from(activity).areNotificationsEnabled()) {
            askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else go(if (old == null) "today" else "detail:${old.id}")
    }

    Page(
        if (old == null) "New reminder" else "Edit",
        back = { go(if (old == null) "today" else "detail:${old.id}") }, backLabel = "Cancel",
        bottom = { Big("Save", Modifier.fillMaxWidth().padding(16.dp, 8.dp), enabled = valid, onClick = ::save) },
    ) {
        // custom categories live on their reminders: one disappears with its last reminder
        val own = (Store.data.reminders.filter { it.custom.isNotBlank() }.map { it.custom to it.tint } +
            if (custom.isNotBlank()) listOf(custom to tint) else emptyList()).distinctBy { it.first }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Kind.entries.forEach { k -> Choice(k.label, custom.isBlank() && kind == k) { kind = k; custom = "" } }
            own.forEach { (n, c) -> Choice(n, custom == n) { custom = n; tint = c; kind = Kind.TASK } }
            Choice("+ New", false) { adding = true }
        }
        Field("Name", name) { name = it }
        Field(if (kind.isPill) "Dose, e.g. 1 tablet after food" else "Note (optional)", detail) { detail = it }

        if (kind.isPill) {
            val timings = listOf("After food", "Before food", "With milk", "Bedtime")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                timings.forEach { t ->
                    val on = detail.endsWith(t, ignoreCase = true)
                    Choice(t, on) {
                        val base = timings.fold(detail) { text, x -> text.replace(x, "", ignoreCase = true) }.trim().trimEnd(',')
                        detail = if (on) base else if (base.isEmpty()) t else "$base, ${t.lowercase()}"
                    }
                }
            }
        }

        Compartment("What time?", Sun) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEach { (label, m) ->
                    Choice(label, m in times, Modifier.weight(1f)) { setTimes(if (m in times) times - m else times + m) }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                times.forEach { m ->
                    Choice("${time(m)}  ✕", false, Modifier.semantics { contentDescription = "Remove ${time(m)}" }) { setTimes(times - m) }
                }
                Choice("+ Time", false) { TimePickerDialog(activity, { _, h, min -> setTimes(times + (h * 60 + min)) }, 9, 0, false).show() }
                Choice("Every few hours", false) { hours = true }
            }
        }

        Compartment("Which days?", Lilac) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Once", repeat == Repeat.ONCE, Modifier.weight(1f)) { repeat = Repeat.ONCE }
                Choice("Daily", repeat == Repeat.DAILY, Modifier.weight(1f)) { repeat = Repeat.DAILY }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Pick days", repeat == Repeat.WEEKDAYS, Modifier.weight(1f)) { repeat = Repeat.WEEKDAYS; if (weekdays == 127) weekdays = 0 }
                Choice("Every N", repeat == Repeat.EVERY_N_DAYS, Modifier.weight(1f)) { repeat = Repeat.EVERY_N_DAYS }
            }
            if (repeat == Repeat.WEEKDAYS) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DayOfWeek.entries.forEach { d ->
                        val bit = 1 shl (d.value - 1)
                        Choice(d.name.take(3).lowercase().replaceFirstChar(Char::uppercase), weekdays and bit != 0) { weekdays = weekdays xor bit }
                    }
                }
            }
            if (repeat == Repeat.EVERY_N_DAYS) Field("Repeat every how many days", everyDays, number = true) { everyDays = it }
        }

        if (repeat == Repeat.ONCE) {
            Compartment("Which date?", Mint) {
                Pill(if (start == today) "Today" else date(start), end = "change") { pickDate(start) { startDay = it.toEpochDay() } }
                if (times.isNotEmpty() && times.none { millis(start, it, ZoneId.systemDefault()) > System.currentTimeMillis() }) {
                    T("That time has passed. Pick a later time or date.", 13)
                }
            }
        } else Compartment("For how long?", Mint) {
            Pill(
                if (start == today) "Starts today" else "Started ${date(start)}",
                if (start == today) "Already started? Pick the first day" else "", "change",
            ) {
                pickDate(start) { picked ->
                    // keep the course the same length when its start moves
                    endDay = end?.let { picked.toEpochDay() + ChronoUnit.DAYS.between(start, it) }
                    startDay = picked.toEpochDay()
                }
            }
            val length = end?.let { ChronoUnit.DAYS.between(start, it) + 1 }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("No end", end == null) { endDay = null }
                listOf(5L, 7L, 15L, 30L).forEach { n -> Choice("$n days", length == n) { endDay = startDay + n - 1 } }
                val custom = end != null && length !in listOf(5L, 7L, 15L, 30L)
                Choice(if (custom) "Until ${date(end!!)}" else "End date", custom) {
                    pickDate(end ?: start) { endDay = it.toEpochDay() }
                }
            }
            Field("Or type number of days", length?.takeIf { it > 0 }?.toString() ?: "", number = true) { text ->
                val n = text.filter(Char::isDigit).take(4).toLongOrNull()?.takeIf { it > 0 }
                endDay = n?.let { startDay + it - 1 }
            }
            if (end != null && end < start) T("The end date is before the start.", 13)
            else if (end != null) T("Last day: ${date(end)}", 13)
        }

        if (start < today && repeat != Repeat.ONCE) {
            Compartment("Doses before now", Coral) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice("I took them", tookEarlier, Modifier.weight(1f)) { tookEarlier = true }
                    Choice("Don't log", !tookEarlier, Modifier.weight(1f)) { tookEarlier = false }
                }
            }
        }

        Compartment("How to remind?", Sun) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Notification", !alarm, Modifier.weight(1f)) { alarm = false }
                Choice("Alarm sound", alarm, Modifier.weight(1f)) { alarm = true }
            }
        }

        if (kind.isPill) Field("Pills left (optional)", stock, number = true) { stock = it.filter(Char::isDigit).take(5) }

        if (times.isNotEmpty()) {
            val plan = Reminder(0, kind, name, times = times.toList(), repeat = repeat, weekdays = weekdays, everyDays = every ?: 2, start = start)
            val length = end?.takeIf { repeat != Repeat.ONCE }?.let { " for ${ChronoUnit.DAYS.between(start, it) + 1} days" } ?: ""
            T(plan.schedule() + length + if (alarm) ", with alarm" else "", 15, FontWeight.Bold, Modifier.padding(8.dp))
        }
    }

    if (adding) {
        var title by rememberSaveable { mutableStateOf("") }
        var colour by rememberSaveable { mutableIntStateOf(0) }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("New category") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Field("Name, e.g. Study", title) { title = it.take(20) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Tints.forEachIndexed { i, c ->
                            Surface(
                                selected = colour == i, onClick = { colour = i }, shape = CircleShape, color = c,
                                border = BorderStroke(if (colour == i) 4.dp else 1.dp, Ink),
                                modifier = Modifier.size(48.dp).semantics { contentDescription = "Colour ${i + 1}" },
                            ) {}
                        }
                    }
                }
            },
            confirmButton = {
                TextButton({
                    val typed = title.trim()
                    // typing a built-in name just selects it
                    val builtIn = Kind.entries.find { it.label.equals(typed, ignoreCase = true) }
                    if (builtIn != null) { kind = builtIn; custom = "" } else { custom = typed; tint = colour; kind = Kind.TASK }
                    adding = false
                }, enabled = title.isNotBlank()) { Text("Add") }
            },
            dismissButton = { TextButton({ adding = false }) { Text("Cancel") } },
        )
    }

    if (hours) {
        var step by remember { mutableIntStateOf(2) }
        var from by remember { mutableIntStateOf(9) }
        var to by remember { mutableIntStateOf(21) }
        AlertDialog(
            onDismissRequest = { hours = false },
            title = { Text("Every few hours") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Stepper("Every $step h", { step = (step - 1).coerceAtLeast(1) }, { step = (step + 1).coerceAtMost(12) })
                    Stepper("From ${time(from * 60)}", { from = (from - 1).coerceAtLeast(0) }, { from = (from + 1).coerceAtMost(to) })
                    Stepper("To ${time(to * 60)}", { to = (to - 1).coerceAtLeast(from) }, { to = (to + 1).coerceAtMost(23) })
                }
            },
            confirmButton = { TextButton({ setTimes((from..to step step).map { it * 60 }); hours = false }) { Text("Set times") } },
            dismissButton = { TextButton({ hours = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Stepper(label: String, less: () -> Unit, more: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        T(label, modifier = Modifier.weight(1f))
        Choice("−", false, Modifier.semantics { contentDescription = "Less, $label" }, less)
        Choice("+", false, Modifier.semantics { contentDescription = "More, $label" }, more)
    }
}
