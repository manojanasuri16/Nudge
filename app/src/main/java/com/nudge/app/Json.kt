package com.nudge.app

import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/* One format for the on-device file and for backups. */

fun Data.toJson(): String = JSONObject()
    .put("version", 1)
    .put("lock", lock)
    .put("hideNames", hideNames)
    .put("snoozeMinutes", snoozeMinutes)
    .put("lastBackup", lastBackup)
    .put("reminders", JSONArray(reminders.map { r ->
        JSONObject().put("id", r.id).put("kind", r.kind.name).put("name", r.name).put("detail", r.detail)
            .put("times", JSONArray(r.times)).put("repeat", r.repeat.name).put("weekdays", r.weekdays)
            .put("everyDays", r.everyDays).put("start", r.start.toString()).put("end", r.end?.toString())
            .put("paused", r.paused).put("stock", r.stock).put("since", r.since).put("alarm", r.alarm).put("custom", r.custom).put("tint", r.tint)
    }))
    .put("log", JSONArray(log.map { (k, e) -> JSONObject().put("k", k.toString()).put("s", e.status.name).put("at", e.at) }))
    .put("snoozes", JSONArray(snoozes.map { (k, t) -> JSONObject().put("k", k.toString()).put("at", t) }))
    .toString()

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

/** Throws on anything that is not a Nudge file. */
fun parseData(text: String): Data {
    val o = JSONObject(text)
    require(o.getInt("version") == 1) { "Unknown file version" }
    return Data(
        lock = o.getBoolean("lock"),
        hideNames = o.getBoolean("hideNames"),
        snoozeMinutes = o.optInt("snoozeMinutes", 15).coerceIn(1, 240),
        lastBackup = o.optLong("lastBackup"),
        reminders = o.getJSONArray("reminders").objects().map { r ->
            val times = r.getJSONArray("times")
            Reminder(
                id = r.getLong("id"), kind = Kind.valueOf(r.getString("kind")), name = r.getString("name"),
                detail = r.getString("detail"),
                times = (0 until times.length()).map { times.getInt(it).also { m -> require(m in 0..1439) } },
                repeat = Repeat.valueOf(r.getString("repeat")), weekdays = r.getInt("weekdays"),
                everyDays = r.getInt("everyDays"), start = LocalDate.parse(r.getString("start")),
                end = if (r.has("end")) LocalDate.parse(r.getString("end")) else null,
                paused = r.getBoolean("paused"), stock = if (r.has("stock")) r.getInt("stock") else null,
                since = r.getLong("since"), alarm = r.optBoolean("alarm"), custom = r.optString("custom"), tint = r.optInt("tint"),
            )
        },
        log = o.getJSONArray("log").objects().associate { Key.parse(it.getString("k")) to Entry(Status.valueOf(it.getString("s")), it.getLong("at")) },
        snoozes = o.getJSONArray("snoozes").objects().associate { Key.parse(it.getString("k")) to it.getLong("at") },
    )
}
