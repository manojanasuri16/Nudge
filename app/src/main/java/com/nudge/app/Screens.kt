package com.nudge.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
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
        Repeat.EVERY_N_DAYS -> "Every $everyDays days"
        Repeat.WEEKDAYS -> java.time.DayOfWeek.entries.filter { weekdays and (1 shl (it.value - 1)) != 0 }
            .joinToString(", ") { it.name.take(3).lowercase().replaceFirstChar(Char::uppercase) }
    }
    val at = if (times.size <= 3) times.joinToString(", ") { time(it) } else "${times.size} times"
    return "$days · $at"
}

/** Current time, refreshed while the screen is visible. */
@Composable
private fun rememberNow(): Long {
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
    action: (@Composable () -> Unit)? = null, bottom: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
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
            Spacer(Modifier.height(4.dp))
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
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 72.dp))
    }
}

@Composable
private fun AddBar(go: (String) -> Unit) = Big("Add reminder", Modifier.fillMaxWidth().padding(horizontal = 16.dp), solid = false) { go("edit:0") }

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
    var showDone by rememberSaveable { mutableStateOf(false) }

    fun mark(o: Occurrence, status: Status?) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        val message = when (status) { Status.TAKEN -> "${o.reminder.name} done"; Status.SKIPPED -> "Skipped"; else -> "Marked not done" }
        change(message) { it.mark(listOf(o.key), status, System.currentTimeMillis()) }
    }

    Page(
        today.format(DateTimeFormatter.ofPattern("EEEE")),
        if (items.isEmpty()) date(today) else "${done.count { data.log[it.key]?.status == Status.TAKEN }} of ${items.size} done",
        action = { Choice("Settings", false) { go("settings") } },
        bottom = { AddBar(go) },
    ) {
        if (data.reminders.isNotEmpty() && !NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            Pill("Notifications are off", "Reminders cannot reach you", "fix") {
                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            }
        }
        if (next != null) NextPill(next, now, data.snoozes[next.key]?.let(::snoozedTo)) { mark(next, Status.TAKEN) }
        else {
            Compartment(if (data.reminders.isEmpty()) "Nothing here yet" else "All clear", Mint) {
                T(if (data.reminders.isEmpty()) "Add your first medicine, supplement, workout or habit." else "Nothing left for today.", modifier = Modifier.padding(horizontal = 8.dp))
            }
        }
        if (alsoDue.size > 1) {
            Big("Take all ${alsoDue.size} due now", Modifier.fillMaxWidth()) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                change("${alsoDue.size} marked done") { it.mark(alsoDue.map { o -> o.key }, Status.TAKEN, System.currentTimeMillis()) }
            }
        }
        if (next != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Big("Snooze 15m", Modifier.weight(1f), solid = false, enabled = next.due <= now && (data.snoozes[next.key] ?: 0) <= now) {
                    change("Snoozed 15 minutes") { it.snooze(listOf(next.key), System.currentTimeMillis()) }
                }
                Big("Skip", Modifier.weight(1f), solid = false) { mark(next, Status.SKIPPED) }
            }
        }
        if (missed.isNotEmpty()) {
            Compartment("Missed", Sun, "${missed.size}") {
                missed.forEach { Pill(it.reminder.name, it.sub(), "log late") { mark(it, Status.TAKEN) } }
            }
        }
        if (alsoDue.size > 1) {
            Compartment("Also due now", Sun, "${alsoDue.size - 1}") {
                alsoDue.drop(1).forEach { Pill(it.reminder.name, it.sub(), "tap") { mark(it, Status.TAKEN) } }
            }
        }
        val rest = if (alsoDue.isEmpty()) upcoming.drop(1) else upcoming
        if (rest.isNotEmpty()) {
            Compartment("Later", Lilac, "${rest.size}") {
                rest.forEach { Pill(it.reminder.name, data.snoozes[it.key]?.let(::snoozedTo) ?: it.sub(), "tap") { mark(it, Status.TAKEN) } }
            }
        }
        if (done.isNotEmpty()) {
            if (showDone) {
                Compartment("Done and skipped", Mint, "tap to undo") {
                    done.forEach { Pill(it.reminder.name, it.sub(), if (data.log[it.key]?.status == Status.TAKEN) "taken" else "skipped", open = false) { mark(it, null) } }
                }
            } else {
                val summary = done.groupBy { data.log[it.key]?.status == Status.TAKEN }.entries.sortedByDescending { it.key }
                    .joinToString(" · ") { (taken, list) -> (if (taken) "Done: " else "Skipped: ") + list.joinToString(", ") { it.reminder.name } }
                Choice(summary, false, Modifier.fillMaxWidth()) { showDone = true }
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
            Column(Modifier.fillMaxWidth().background(o.reminder.kind.color()).padding(top = 40.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                T(snoozed ?: if (o.due <= now) "Now" else "Next", 16)
                T(time(o.key.minute), 48, FontWeight.ExtraBold)
            }
            Box(Modifier.fillMaxWidth().height(2.dp).background(Ink))
            Column(Modifier.padding(24.dp, 20.dp, 24.dp, 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(o.reminder.name, textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                if (o.reminder.detail.isNotBlank()) T(o.reminder.detail, 15)
                T("Tap when done", 13)
            }
        }
        Box(Modifier.matchParentSize().outline(radius = 130))
    }
}

@Composable
private fun AllScreen(data: Data, go: (String) -> Unit) {
    val today = LocalDate.now()
    Page("Reminders", "Medicine, supplements, workouts and habits", bottom = { AddBar(go) }) {
        // Day start to day end, by each reminder's first time.
        val sorted = data.reminders.sortedBy { it.times.minOrNull() ?: 0 }
        listOf(Triple("Morning", 0, Sun), Triple("Afternoon", 12 * 60, Coral), Triple("Evening", 17 * 60, Lilac)).forEach { (label, from, color) ->
            val to = when (from) { 0 -> 12 * 60; 12 * 60 -> 17 * 60; else -> 24 * 60 }
            val list = sorted.filter { (it.times.minOrNull() ?: 0) in from until to }
            if (list.isNotEmpty()) {
                Compartment(label, color) {
                    list.forEach { r ->
                        val ended = r.end != null && r.end < today
                        val end = when {
                            ended -> "ended"
                            r.paused -> "paused"
                            r.end != null -> "till ${date(r.end)}"
                            else -> ""
                        }
                        Pill(r.name, "${r.kind.label} · ${r.schedule()}", end, open = !ended && !r.paused) { go("detail:${r.id}") }
                    }
                }
            }
        }
        if (data.reminders.isEmpty()) T("No reminders yet.")
    }
}

@Composable
private fun DetailScreen(activity: MainActivity, data: Data, r: Reminder, go: (String) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    val taken = data.log.count { it.key.id == r.id && it.value.status == Status.TAKEN }
    val total = r.end?.let { end ->
        generateSequence(r.start) { it.plusDays(1) }.takeWhile { it <= end }.count { r.runsOn(it) } * r.times.size
    }
    Page(r.name, r.detail.ifBlank { r.kind.label }, back = { go("all") }) {
        Compartment(if (total != null) "Course" else "So far", r.kind.color(), if (total != null) "$taken of $total done" else "$taken done") {
            if (total != null && total in 1..56) {
                (0 until total).chunked(7).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { i -> Box(Modifier.weight(1f).aspectRatio(1f).background(if (i < taken) Ink else Color.White, CircleShape).outline()) }
                        repeat(7 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        Compartment("Schedule", Mint) {
            Pill(r.schedule(), "From ${date(r.start)}" + (r.end?.let { " to ${date(it)}" } ?: ", no end"), "edit") { go("edit:${r.id}") }
            if (r.stock != null) Pill("${r.stock} left", if (r.stock <= 5) "Time to refill" else "In stock", "edit") { go("edit:${r.id}") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Big(if (r.paused) "Resume" else "Pause", Modifier.weight(1f), solid = false) {
                Store.update(activity) { it.save(r.copy(paused = !r.paused), System.currentTimeMillis(), zone) }
            }
            Big("Edit", Modifier.weight(1f)) { go("edit:${r.id}") }
        }
        TextButton({ confirm = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { T("Delete reminder", 15, FontWeight.Bold, color = Danger) }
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

/** The weekly pill box: one compartment per reminder, one slot per day. */
@Composable
private fun HistoryScreen(data: Data, change: (String, (Data) -> Data) -> Unit) {
    val now = rememberNow()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val days = (6L downTo 0L).map { today.minusDays(it) }
    val week = days.associateWith { data.visible(it, zone) }
    var picked by rememberSaveable { mutableStateOf(6) }
    val past = week.values.flatten().mapNotNull { data.status(it, now) }
    val sub = if (past.isEmpty()) "Nothing to show yet" else "${past.count { it == Status.TAKEN } * 100 / past.size}% done in the last 7 days"

    Page("History", sub) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            days.forEachIndexed { i, d ->
                Surface(
                    selected = picked == i, onClick = { picked = i }, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(24.dp), color = if (picked == i) Ink else Color.Transparent,
                    contentColor = if (picked == i) Color.White else Ink,
                ) {
                    Column(Modifier.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        T(d.dayOfWeek.name.take(2).lowercase().replaceFirstChar(Char::uppercase), 12)
                        T("${d.dayOfMonth}", 16, FontWeight.ExtraBold)
                    }
                }
            }
        }
        data.reminders.forEach { r ->
            val states = days.map { d -> week.getValue(d).filter { it.reminder.id == r.id }.map { data.status(it, now) } }
            if (states.any { it.isNotEmpty() }) {
                Compartment(r.name, r.kind.color()) {
                    val summary = "${states.sumOf { s -> s.count { it == Status.TAKEN } }} done, ${states.sumOf { s -> s.count { it == Status.MISSED } }} missed"
                    Row(Modifier.semantics { contentDescription = summary }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        states.forEach { Slot(it, Modifier.weight(1f)) }
                    }
                }
            }
        }
        T("Dark: done. Dashed: missed. Line: skipped. Faded: still to come.", 13)
        val day = week.getValue(days[picked])
        if (day.isNotEmpty()) {
            Compartment(days[picked].format(DateTimeFormatter.ofPattern("EEEE d")), Mint) {
                day.forEach { o ->
                    val s = data.status(o, now)
                    val end = when (s) { Status.TAKEN -> "done"; Status.SKIPPED -> "skipped"; Status.MISSED -> "log late"; null -> "tap" }
                    Pill(o.reminder.name, o.sub(), end, open = s == null || s == Status.MISSED) {
                        val next = if (s == Status.TAKEN || s == Status.SKIPPED) null else Status.TAKEN
                        change(if (next == null) "Marked not done" else "Logged") { it.mark(listOf(o.key), next, System.currentTimeMillis()) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Slot(states: List<Status?>, modifier: Modifier) {
    val shape = RoundedCornerShape(19.dp)
    val m = modifier.height(38.dp)
    when {
        states.isEmpty() -> Spacer(m)
        Status.MISSED in states -> Box(m.background(Color.White, shape).outline(dashed = true))
        states.all { it == Status.TAKEN } -> Box(m.background(Ink, shape))
        null in states -> Box(m.background(Color.White.copy(alpha = 0.6f), shape))
        else -> Box(m.background(Color.White, shape).outline(), Alignment.Center) { T("–", 16, FontWeight.ExtraBold) }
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
                .fold({ "Backup saved." }, { "Could not save the backup." })
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { restore = it }
    fun open(intent: Intent) = runCatching { activity.startActivity(intent) }.onFailure { message = "Not available on this phone." }

    Page("Settings", "Privacy and backup", back = { go("today") }) {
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
        Compartment("Alerts", Sun) {
            Pill("Test notification", "Check that alerts arrive", "send") {
                if (Build.VERSION.SDK_INT >= 33 && !NotificationManagerCompat.from(activity).areNotificationsEnabled()) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                else Alarms.test(activity)
            }
            if (!Alarms.canBeExact(activity) && Build.VERSION.SDK_INT >= 31) {
                Pill("Allow exact alarms", "Without this, alerts can be late", "fix") {
                    open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${activity.packageName}")))
                }
            }
            Pill("Battery settings", "Set Nudge to unrestricted if alerts are late", "open") {
                open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}")))
            }
        }
        Compartment("Your data", Mint) {
            Pill("Back up to a file", "The file is not encrypted", "save") { save.launch("nudge-backup-${LocalDate.now()}.json") }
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
