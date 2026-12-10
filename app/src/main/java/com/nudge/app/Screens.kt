package com.nudge.app

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.BorderStroke
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val zone: ZoneId get() = ZoneId.systemDefault()
private val clock = DateTimeFormatter.ofPattern("h:mm a")
private val shortDate = DateTimeFormatter.ofPattern("d MMM")

fun time(minute: Int): String = LocalTime.of(minute / 60, minute % 60).format(clock)
fun date(d: LocalDate): String = d.format(shortDate)
private fun snoozedTo(t: Long): String = "Snoozed to " + Instant.ofEpochMilli(t).atZone(zone).toLocalTime().format(clock)
private fun Occurrence.sub() = listOf(time(key.minute), reminder.detail).filter { it.isNotBlank() }.joinToString(" · ")

fun Reminder.schedule(): String {
    val days = when (repeat) {
        Repeat.DAILY -> "Every day"
        Repeat.ONCE -> "Once, ${date(start)}"
        Repeat.EVERY_N_DAYS -> "Every $everyDays days"
        Repeat.WEEKDAYS -> java.time.DayOfWeek.entries.filter { weekdays and (1 shl (it.value - 1)) != 0 }
            .joinToString(", ") { it.name.take(3).lowercase().replaceFirstChar(Char::uppercase) }
    }
    val at = if (times.size <= 3) times.joinToString(", ") { time(it) } else "${times.size} times"
    return "$days · $at"
}

/** Current time, refreshed while the screen is visible. */
@Composable
internal fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) { now = System.currentTimeMillis(); delay(15_000) }
        }
    }
    return maxOf(now, System.currentTimeMillis() - 15_000)
}

@Composable
fun LockScreen(onUnlock: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        T("Nudge", 42, FontWeight.ExtraBold)
        T("Locked", 16)
        Spacer(Modifier.weight(1f))
        Big("Unlock with fingerprint or PIN", Modifier.fillMaxWidth(), onClick = onUnlock)
    }
}

/** Scrolling page with a large title, optional back link and optional bottom area. */
@Composable
fun Page(
    title: String, sub: String = "", back: (() -> Unit)? = null, backLabel: String = "Back",
    action: (@Composable () -> Unit)? = null, add: (() -> Unit)? = null, bottom: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Box(Modifier.weight(1f)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (back != null) TextButton(back, Modifier.heightIn(min = 48.dp)) { T(backLabel, 16, FontWeight.Bold) }
            Row(Modifier.fillMaxWidth().padding(top = if (back == null) 24.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    T(title, 40, FontWeight.ExtraBold)
                    if (sub.isNotBlank()) T(sub, 16)
                }
                action?.invoke()
            }
            content()
            // room to scroll the last row clear of the plus button
            Spacer(Modifier.height(if (add != null) 84.dp else 4.dp))
        }
        // rows fade out at the bottom edge instead of being sliced
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(28.dp).background(Brush.verticalGradient(listOf(Paper.copy(alpha = 0f), Paper))))
        if (add != null) {
            Surface(
                add, Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 12.dp).size(64.dp)
                    .semantics { contentDescription = "Add reminder" },
                shape = CircleShape, color = Sun, contentColor = Ink, border = BorderStroke(2.dp, Ink), shadowElevation = 6.dp,
            ) { Box(contentAlignment = Alignment.Center) { T("+", 34, FontWeight.ExtraBold) } }
        }
        }
        bottom()
    }
}

@Composable
fun NudgeApp(activity: MainActivity) {
    var screen by rememberSaveable { mutableStateOf("today") }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val data = Store.data
    val id = screen.substringAfter(':', "0").toLong()
    val go = { to: String -> screen = to }

    /** Applies a change and offers to undo it. */
    fun change(message: String, edit: (Data) -> Data) {
        val before = Store.data
        Store.update(activity, edit)
        scope.launch {
            snack.currentSnackbarData?.dismiss()
            if (snack.showSnackbar(message, "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                Store.update(activity) { before.copy(lock = it.lock, hideNames = it.hideNames) }
            }
        }
    }

    BackHandler(screen != "today") {
        screen = when {
            screen.startsWith("detail") -> "all"
            screen.startsWith("edit:") && id != 0L -> "detail:$id"
            else -> "today"
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column {
            val tabbed = screen in listOf("today", "all", "history")
            // the tab row already sits above the system bar
            Box(Modifier.weight(1f).then(if (tabbed) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier)) {
                when {
                    screen == "all" -> AllScreen(data, go)
                    screen == "history" -> HistoryScreen(data, ::change)
                    screen == "settings" -> SettingsScreen(activity, go)
                    screen.startsWith("detail") -> data.reminders.find { it.id == id }?.let { DetailScreen(activity, data, it, go) } ?: AllScreen(data, go)
                    screen.startsWith("edit") -> EditScreen(activity, data.reminders.find { it.id == id }, go)
                    else -> TodayScreen(data, go, ::change)
                }
            }
            if (tabbed) {
                Row(Modifier.navigationBarsPadding().padding(16.dp, 6.dp, 16.dp, 10.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("today" to "Today", "all" to "Reminders", "history" to "History").forEach { (key, label) ->
                        Surface(
                            selected = screen == key, onClick = { screen = key }, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(24.dp), color = if (screen == key) Ink else Color.Transparent,
                            contentColor = if (screen == key) Color.White else Ink,
                        ) { Box(Modifier.padding(12.dp), Alignment.Center) { T(label, 15, FontWeight.Bold) } }
                    }
                }
            }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 148.dp))
    }
}

@Composable
private fun TodayScreen(data: Data, go: (String) -> Unit, change: (String, (Data) -> Data) -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val now = rememberNow()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val items = data.visible(today, zone)
    val rings = { o: Occurrence -> data.snoozes[o.key] ?: o.due }
    // Due now comes first, newest alert on top; then what is still to come.
    val (due, later) = items.filter { data.status(it, now) == null }.partition { rings(it) <= now }
    val alsoDue = due.sortedByDescending(rings)
    val upcoming = later.sortedBy(rings)
    val open = alsoDue + upcoming
    val missed = items.filter { data.status(it, now) == Status.MISSED }
    val done = items.filter { data.status(it, now).let { s -> s == Status.TAKEN || s == Status.SKIPPED } }
    val next = open.firstOrNull()
    val streak = remember(data, now) { data.streak(now, zone) }
    // Everything due now (or sharing the next time) goes into one capsule, ticked ones included.
    val pending = if (alsoDue.size > 1) alsoDue else upcoming.takeIf { alsoDue.isEmpty() }.orEmpty().filter { rings(it) == next?.due }.ifEmpty { listOfNotNull(next) }
    val minutes = pending.map { it.key.minute }.toSet()
    val group = (pending + done.filter { it.key.minute in minutes }).sortedWith(compareBy({ it.key.minute }, { it.reminder.id }))
    val grouped = group.size > 1
    val snoozable = pending.filter { it.due <= now && (data.snoozes[it.key] ?: 0) <= now }

    fun markAll(status: Status, message: String) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        change(message) { it.mark(pending.map { o -> o.key }, status, System.currentTimeMillis()) }
    }

    fun mark(o: Occurrence, asked: Status?) {
        // a dose from before the reminder was entered must stay visible when un-ticked
        val status = if (asked == null && o.due < o.reminder.since) Status.MISSED else asked
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        val message = when (status) { Status.TAKEN -> "${o.reminder.name} done"; Status.SKIPPED -> "Skipped"; else -> "Marked not done" }
        change(message) { it.mark(listOf(o.key), status, System.currentTimeMillis()) }
    }

    Page(
        today.format(DateTimeFormatter.ofPattern("EEEE")),
        if (items.isEmpty()) date(today) else "${done.count { data.log[it.key]?.status == Status.TAKEN }} of ${items.size} done" + (if (streak > 0) " · $streak day streak" else ""),
        action = { Choice("Settings", false) { go("settings") } },
        add = { go("edit:0") },
    ) {
        if (data.reminders.isNotEmpty() && !NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            Pill("Notifications are off", "Reminders cannot reach you", "fix") {
                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            }
        }
        if (data.reminders.isNotEmpty()) WeekStrip(data, now, today) { go("history") }
        if (next != null) {
            val snoozed = data.snoozes[next.key]?.let(::snoozedTo)
            if (grouped) GroupPill(next, group, data, now, snoozed) { mark(it, if (data.log[it.key] == null) Status.TAKEN else null) }
            else NextPill(next, now, snoozed) { mark(next, Status.TAKEN) }
        } else {
            Compartment(if (data.reminders.isEmpty()) "Nothing here yet" else "All clear", Mint) {
                T(if (data.reminders.isEmpty()) "Add your first task, habit, medicine or workout." else "Nothing left for today.", modifier = Modifier.padding(horizontal = 8.dp))
            }
        }
        if (next != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val pills = pending.all { it.reminder.kind.isPill }
                val label = if (pending.size == 1) (if (pills) "Taken" else "Done") else (if (pills) "Take all ${pending.size}" else "All ${pending.size} done")
                Big(label, Modifier.weight(if (pending.size > 1) 1.5f else 1f)) {
                    if (pending.size == 1) mark(pending[0], Status.TAKEN) else markAll(Status.TAKEN, "${pending.size} marked done")
                }
                Big("Snooze", Modifier.weight(1f), solid = false, enabled = snoozable.isNotEmpty()) {
                    change("Snoozed ${data.snoozeMinutes} minutes") { it.snooze(snoozable.map { o -> o.key }, System.currentTimeMillis()) }
                }
                Big("Skip", Modifier.weight(1f), solid = false) { markAll(Status.SKIPPED, "Skipped") }
            }
        }
        if (missed.isNotEmpty()) {
            Compartment("Missed", Sun, "${missed.size}") {
                missed.forEach { Pill(it.reminder.name, it.sub(), "log late", badge = it.reminder) { mark(it, Status.TAKEN) } }
            }
        }
        val rest = upcoming - pending.toSet()
        if (rest.isNotEmpty()) {
            Compartment(if (rest.all { it.key.minute >= 17 * 60 }) "This evening" else "Later", Lilac, "${rest.size}") {
                rest.forEach { o ->
                    val course = o.reminder.courseDay(today)?.let { (day, total) -> "day $day of $total" }
                    val sub = data.snoozes[o.key]?.let(::snoozedTo) ?: listOfNotNull(o.sub(), course).joinToString(" · ")
                    Pill(o.reminder.name, sub, "tap", badge = o.reminder) { mark(o, Status.TAKEN) }
                }
            }
        }
        val doneElsewhere = if (grouped) done - group.toSet() else done
        if (doneElsewhere.isNotEmpty()) {
            Compartment("Done", Color.White, "tap to undo") {
                doneElsewhere.forEach { o ->
                    val entry = data.log[o.key]
                    val at = entry?.at?.takeIf { it > 0 }?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime().format(clock) }
                    val taken = entry?.status == Status.TAKEN
                    Pill(o.reminder.name, if (taken && at != null) "taken $at" else o.sub(), if (taken) "done" else "skipped", open = false, badge = o.reminder) { mark(o, null) }
                }
            }
        }
    }
}

@Composable
private fun WeekStrip(data: Data, now: Long, today: LocalDate, onClick: () -> Unit) {
    val days = remember(data, now) { (6L downTo 0L).map { today.minusDays(it) }.map { it to data.statuses(it, now, zone) } }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        days.forEach { (d, states) ->
            val full = states.isNotEmpty() && states.all { it == Status.TAKEN }
            val shape = RoundedCornerShape(18.dp)
            Column(
                Modifier.weight(1f).clip(shape).background(if (d == today) Sun else if (full) Ink else Color.White)
                    .outline(dashed = Status.MISSED in states && d != today, radius = 18)
                    .clickable(onClickLabel = "Open history", onClick = onClick).padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val ink = if (full && d != today) Color.White else Ink
                T(d.dayOfWeek.name.take(1), 11, color = ink)
                T("${d.dayOfMonth}", 15, FontWeight.ExtraBold, color = ink)
            }
        }
    }
}

/** The giant two-tone capsule for what comes next. */
@Composable
private fun NextPill(o: Occurrence, now: Long, snoozed: String?, onTaken: () -> Unit) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val shape = RoundedCornerShape(130.dp)
    Box(Modifier.fillMaxWidth().press(source).padding(bottom = 8.dp)) {
        Box(Modifier.matchParentSize().offset(y = 8.dp).background(Ink, shape))
        Column(
            Modifier.fillMaxWidth().background(Color.White, shape).clip(shape)
                .clickable(source, ripple(), onClickLabel = "Mark done", onClick = onTaken),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.fillMaxWidth().background(o.reminder.color()).padding(top = 40.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val wait = (o.due - now + 59_999) / 60_000
                T(snoozed ?: if (o.due <= now) "Now" else "Next · in " + (if (wait < 60) "$wait min" else "${wait / 60} h ${wait % 60} min"), 16)
                T(time(o.key.minute), 48, FontWeight.ExtraBold)
            }
            Box(Modifier.fillMaxWidth().height(2.dp).background(Ink))
            Column(Modifier.padding(24.dp, 20.dp, 24.dp, 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(o.reminder.name, textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                if (o.reminder.detail.isNotBlank()) T(o.reminder.detail, 15)
            }
        }
        Box(Modifier.matchParentSize().outline(radius = 130))
    }
}

/** One capsule for several things at once; tap a row to tick or untick it. */
@Composable
private fun GroupPill(next: Occurrence, group: List<Occurrence>, data: Data, now: Long, snoozed: String?, onTap: (Occurrence) -> Unit) {
    val shape = RoundedCornerShape(topStart = 90.dp, topEnd = 90.dp, bottomStart = 56.dp, bottomEnd = 56.dp)
    Box(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Box(Modifier.matchParentSize().offset(y = 8.dp).background(Ink, shape))
        Column(Modifier.fillMaxWidth().background(Color.White, shape).border(2.dp, Ink, shape).clip(shape)) {
            Column(Modifier.fillMaxWidth().background(next.reminder.color()).padding(top = 28.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val wait = (next.due - now + 59_999) / 60_000
                T((snoozed ?: if (next.due <= now) "Due now" else "In " + (if (wait < 60) "$wait min" else "${wait / 60} h ${wait % 60} min")) + " · ${group.size} together", 16)
                T(time(next.key.minute), 40, FontWeight.ExtraBold)
            }
            Box(Modifier.fillMaxWidth().height(2.dp).background(Ink))
            Column(Modifier.padding(bottom = 20.dp)) {
                group.forEach { o ->
                    val status = data.log[o.key]?.status
                    Row(
                        Modifier.fillMaxWidth().clickable(onClickLabel = if (status == null) "Mark done" else "Undo") { onTap(o) }.padding(horizontal = 24.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        KindBadge(o.reminder, 30.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            T(o.reminder.name, 18, FontWeight.ExtraBold)
                            val detail = if (o.key.minute == next.key.minute) o.reminder.detail else o.sub()
                            if (detail.isNotBlank()) T(detail, 13)
                        }
                        Box(Modifier.size(32.dp).background(if (status == Status.TAKEN) Ink else Color.White, CircleShape).border(2.dp, Ink, CircleShape), contentAlignment = Alignment.Center) {
                            if (status != null) T(if (status == Status.TAKEN) "✓" else "–", 16, FontWeight.ExtraBold, color = if (status == Status.TAKEN) Color.White else Ink)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AllScreen(data: Data, go: (String) -> Unit) {
    val today = LocalDate.now()
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    val active = data.reminders.count { !it.paused && !it.ended(today) }
    Page("Reminders", "$active active", add = { go("edit:0") }) {
        if (data.reminders.isNotEmpty()) {
            OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Search reminders") },
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Color.White, unfocusedContainerColor = Color.White),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("All", category == null) { category = null }
                data.reminders.sortedWith(compareBy({ it.custom.isNotBlank() }, { it.kind })).map { it.label }.distinct()
                    .forEach { c -> Choice(c, category == c) { category = c } }
            }
        }
        // Day start to day end, by each reminder's first time.
        val sorted = data.reminders
            .filter { (category == null || it.label == category) && it.name.contains(query.trim(), ignoreCase = true) }
            .sortedBy { it.times.minOrNull() ?: 0 }
        listOf(Triple("Morning", 0, Sun), Triple("Afternoon", 12 * 60, Coral), Triple("Evening", 17 * 60, Lilac)).forEach { (label, from, color) ->
            val to = when (from) { 0 -> 12 * 60; 12 * 60 -> 17 * 60; else -> 24 * 60 }
            val list = sorted.filter { (it.times.minOrNull() ?: 0) in from until to }
            if (list.isNotEmpty()) {
                Compartment(label, color, "${list.size}") {
                    list.forEach { r ->
                        val ended = r.ended(today)
                        val nextDay = if (r.repeat == Repeat.DAILY || ended) null else
                            (0L..366L).map { today.plusDays(it) }.firstOrNull { r.runsOn(it) }
                        val end = when {
                            ended -> "ended"
                            r.paused -> "paused"
                            r.stock != null && r.stock <= 5 -> "low: ${r.stock}"
                            r.stock != null -> "${r.stock} left"
                            nextDay == today -> "today"
                            nextDay != null -> "next ${date(nextDay)}"
                            else -> ""
                        }
                        val sub = listOfNotNull(
                            r.label, r.schedule(),
                            r.courseDay(today)?.takeIf { !ended }?.let { (day, total) -> "day $day of $total" },
                            if (r.alarm) "alarm" else null,
                        ).joinToString(" · ")
                        Pill(r.name, sub, end, open = !ended && !r.paused, badge = r) { go("detail:${r.id}") }
                    }
                }
            }
        }
        if (data.reminders.isEmpty()) T("No reminders yet.") else if (sorted.isEmpty()) T("Nothing matches.")
    }
}

@Composable
private fun DetailScreen(activity: MainActivity, data: Data, r: Reminder, go: (String) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    var refill by remember { mutableStateOf<String?>(null) }
    val today = LocalDate.now()
    val now = rememberNow()
    val course = r.courseDay(today)
    val done = percent(data.log.filterKeys { it.id == r.id }.values.map { it.status })
    val taken = data.log.count { it.key.id == r.id && it.value.status == Status.TAKEN }
    val total = r.end?.let { end ->
        generateSequence(r.start) { it.plusDays(1) }.takeWhile { it <= end }.count { r.runsOn(it) } * r.times.size
    }
    Page(r.name, r.detail.ifBlank { r.label }, back = { go("all") }) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (course != null) Stat("${course.first}/${course.second}", "days", Sun, Modifier.weight(1f))
            else Stat("${data.streak(now, zone, r.id)}", "in a row", Sun, Modifier.weight(1f))
            Stat(done?.let { "$it%" } ?: "–", "done", Coral, Modifier.weight(1f))
            Stat(r.stock?.toString() ?: "$taken", if (r.stock != null) "pills left" else "doses taken", Mint, Modifier.weight(1f))
        }
        if (course != null && total != null) {
            Compartment("Course", Color.White, "${course.second - course.first} days left") {
                LinearProgressIndicator(
                    { course.first / course.second.toFloat() }, Modifier.fillMaxWidth().height(14.dp),
                    color = Ink, trackColor = Paper, gapSize = 0.dp, drawStopIndicator = {},
                )
                T("${date(r.start)} to ${date(r.end!!)} · $taken of $total doses", 13)
                if (total in 1..56) {
                    (0 until total).chunked(7).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { i -> Box(Modifier.weight(1f).aspectRatio(1f).background(if (i < taken) Ink else Color.White, CircleShape).outline()) }
                            repeat(7 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        Compartment("Schedule", Mint) {
            val how = if (r.alarm) "Alarm sound" else "Notification"
            Pill(r.schedule(), "$how · from ${date(r.start)}" + (r.end?.let { "" } ?: ", no end"), "edit") { go("edit:${r.id}") }
        }
        if (r.stock != null) {
            Compartment("Stock", Lilac) {
                Pill("${r.stock} left", if (r.stock <= 5) "Time to refill" else "In stock", "+ refill") { refill = "" }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Big(if (r.paused) "Resume" else "Pause", Modifier.weight(1f), solid = false) {
                Store.update(activity) { it.save(r.copy(paused = !r.paused), System.currentTimeMillis(), zone) }
            }
            Big("Edit", Modifier.weight(1f)) { go("edit:${r.id}") }
        }
        TextButton({ confirm = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { T("Delete reminder", 15, FontWeight.Bold, color = Danger) }
    }
    refill?.let { text ->
        AlertDialog(
            onDismissRequest = { refill = null },
            title = { Text("How many did you add?") },
            text = {
                OutlinedTextField(
                    text, { refill = it.filter(Char::isDigit).take(4) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            },
            confirmButton = {
                TextButton({
                    val added = text.toIntOrNull() ?: 0
                    refill = null
                    // not save(): a refill must not reset when the reminder counts misses from
                    Store.update(activity) { d -> d.copy(reminders = d.reminders.map { if (it.id == r.id) it.copy(stock = (it.stock ?: 0) + added) else it }) }
                }) { Text("Add") }
            },
            dismissButton = { TextButton({ refill = null }) { Text("Cancel") } },
        )
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete ${r.name}?") },
            text = { Text("Its history is deleted too. This cannot be undone.") },
            confirmButton = { TextButton({ confirm = false; go("all"); Store.update(activity) { it.delete(r.id) } }) { Text("Delete") } },
            dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SettingsScreen(activity: MainActivity, go: (String) -> Unit) {
    val data = Store.data
    var message by remember { mutableStateOf<String?>(null) }
    var restore by remember { mutableStateOf<Uri?>(null) }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) Alarms.test(activity)
        else message = "Notifications are off. Turn them on in the phone's settings for Nudge."
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            message = runCatching { activity.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Store.data.toJson().toByteArray()) } }
                .onSuccess { Store.update(activity) { d -> d.copy(lastBackup = System.currentTimeMillis()) } }
                .fold({ "Backup saved." }, { "Could not save the backup." })
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { restore = it }
    fun open(intent: Intent) = runCatching { activity.startActivity(intent) }.onFailure { message = "Not available on this phone." }

    Page("Settings", "Alerts, privacy and data", back = { go("today") }) {
        rememberNow() // re-reads the checks below after a trip to the phone's settings
        val notify = NotificationManagerCompat.from(activity).areNotificationsEnabled()
        val exact = Alarms.canBeExact(activity)
        val battery = activity.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(activity.packageName)
        val appPage = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}"))
        Compartment("Alerts health", Coral, if (notify && exact && battery) "all good" else "check below") {
            Pill("Notifications", if (notify) "Allowed" else "Off: reminders cannot reach you", if (notify) "✓" else "fix", open = !notify) {
                open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName))
            }
            Pill("Exact alarms", if (exact) "Allowed" else "Off: alerts can be late", if (exact) "✓" else "fix", open = !exact) {
                if (Build.VERSION.SDK_INT >= 31) open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${activity.packageName}")))
            }
            Pill("Battery", if (battery) "Unrestricted" else "May delay alerts. Set to unrestricted", if (battery) "✓" else "fix", open = !battery) { open(appPage) }
            Pill("Test notification", "Check that alerts arrive", "send") {
                if (Build.VERSION.SDK_INT >= 33 && !notify) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                else Alarms.test(activity)
            }
        }
        Compartment("Sounds", Sun) {
            Pill("Alarm tone", "For reminders set to alarm sound", "change") {
                open(
                    Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName)
                        .putExtra(Settings.EXTRA_CHANNEL_ID, Alarms.alarmChannel(activity)),
                )
            }
            Pill("Snooze length", "${data.snoozeMinutes} minutes", "change") {
                val steps = listOf(5, 10, 15, 30, 60)
                Store.update(activity) { it.copy(snoozeMinutes = steps.firstOrNull { n -> n > it.snoozeMinutes } ?: steps.first()) }
            }
        }
        Compartment("Privacy", Lilac) {
            Pill("Fingerprint lock", "Asks when you open Nudge", if (data.lock) "on" else "off") {
                if (!activity.canLock()) message = "Set up a screen lock or fingerprint on your phone first."
                else activity.authenticate(if (data.lock) "Turn lock off" else "Turn lock on") {
                    Store.update(activity) { it.copy(lock = !it.lock) }
                    activity.applySecure()
                }
            }
            Pill("Hide names in notifications", "Shows only \"Time for your reminder\"", if (data.hideNames) "on" else "off") {
                Store.update(activity) { it.copy(hideNames = !it.hideNames) }
            }
        }
        Compartment("Your data", Mint) {
            val last = if (data.lastBackup == 0L) "never" else date(dayOf(data.lastBackup, zone))
            Pill("Back up to a file", "Last: $last. Not encrypted", "save") { save.launch("nudge-backup-${LocalDate.now()}.json") }
            Pill("Restore", "From a backup file", "open") { pick.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
        }
    }
    message?.let {
        AlertDialog(onDismissRequest = { message = null }, text = { Text(it) }, confirmButton = { TextButton({ message = null }) { Text("OK") } })
    }
    restore?.let { uri ->
        AlertDialog(
            onDismissRequest = { restore = null },
            title = { Text("Replace everything?") },
            text = { Text("Your current reminders and history are replaced by the backup.") },
            confirmButton = {
                TextButton({
                    restore = null
                    message = runCatching {
                        val loaded = parseData(activity.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() })
                        // The lock stays as it is: a file must not be able to switch it.
                        Store.update(activity) { loaded.copy(lock = it.lock) }
                    }.fold({ "Backup restored." }, { "That is not a Nudge backup file." })
                }) { Text("Replace") }
            },
            dismissButton = { TextButton({ restore = null }) { Text("Cancel") } },
        )
    }
}
