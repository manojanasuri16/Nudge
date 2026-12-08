package com.nudge.app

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
    var kind by rememberSaveable { mutableStateOf(old?.kind ?: Kind.MEDICINE) }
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
        (repeat != Repeat.WEEKDAYS || weekdays != 0) && (repeat != Repeat.EVERY_N_DAYS || every != null)

    fun save() {
        val r = Reminder(
            id = old?.id ?: System.currentTimeMillis(), kind = kind, name = name.trim(), detail = detail.trim(),
            times = times.toList(), repeat = repeat, weekdays = weekdays, everyDays = every ?: 2,
            start = start, end = end, paused = old?.paused ?: false,
            stock = if (kind.isPill) stock.toIntOrNull() else null,
        )
        Store.update(activity) { it.save(r, System.currentTimeMillis(), ZoneId.systemDefault()) }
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
        Kind.entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { k -> Choice(k.label, kind == k, Modifier.weight(1f)) { kind = k } }
            }
        }
        Field("Name", name) { name = it }
        Field(if (kind.isPill) "Dose, e.g. 1 tablet after food" else "Note (optional)", detail) { detail = it }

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
                Choice("Daily", repeat == Repeat.DAILY, Modifier.weight(1f)) { repeat = Repeat.DAILY }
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

        Compartment("For how long?", Mint) {
            Pill("Starts ${if (start == today) "today" else date(start)}", end = "change") {
                pickDate(start) { picked ->
                    // keep the course the same length when its start moves
                    endDay = end?.let { picked.toEpochDay() + ChronoUnit.DAYS.between(start, it) }
                    startDay = picked.toEpochDay()
                }
            }
            val length = end?.let { ChronoUnit.DAYS.between(start, it) + 1 }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("No end", end == null) { endDay = null }
                listOf(5L, 7L, 30L).forEach { n -> Choice("$n days", length == n) { endDay = startDay + n - 1 } }
                Choice(if (end != null && length !in listOf(5L, 7L, 30L)) "Until ${date(end)}" else "End date", end != null && length !in listOf(5L, 7L, 30L)) {
                    pickDate(end ?: start) { endDay = it.toEpochDay() }
                }
            }
            if (end != null && end < start) T("The end date is before the start.", 13)
            else if (end != null) T("Last day: ${date(end)}", 13)
        }

        if (kind.isPill) Field("Pills left (optional)", stock, number = true) { stock = it.filter(Char::isDigit).take(5) }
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
