package com.nudge.app

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.time.LocalDate

/* ponytail: one small JSON file, read and written on the main thread (UI and receivers both run there).
   Move to Room if the file ever gets big enough to stutter. */
object Store {
    var data by mutableStateOf(Data())
        private set
    private var loaded = false

    private fun file(c: Context) = AtomicFile(File(c.filesDir, "nudge.json"))

    fun load(c: Context): Data {
        if (!loaded) {
            val f = file(c)
            if (f.baseFile.exists()) {
                runCatching { data = parseData(f.readFully().decodeToString()) }.onFailure {
                    // Keep the unreadable file: the next save must not destroy it.
                    Log.e("Nudge", "Unreadable data file", it)
                    f.baseFile.copyTo(File(c.filesDir, "nudge-damaged-${System.currentTimeMillis()}.json"))
                }
            }
            loaded = true
        }
        return data
    }

    /** Saves, then re-arms the alarm and tidies notifications. */
    fun update(c: Context, change: (Data) -> Data) {
        val next = change(load(c))
        val cutoff = LocalDate.now().minusDays(400)
        data = next.copy(log = next.log.filterKeys { it.date >= cutoff })
        val f = file(c)
        val out = f.startWrite()
        runCatching { out.write(data.toJson().toByteArray()) }
            .onSuccess { f.finishWrite(out) }
            .onFailure { f.failWrite(out); throw it }
        Alarms.refresh(c)
    }
}
