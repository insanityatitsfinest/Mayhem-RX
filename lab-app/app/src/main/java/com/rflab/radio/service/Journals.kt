package com.rflab.radio.service

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import com.rflab.radio.test.Ended
import com.rflab.radio.test.Journal
import java.io.File

/** The results of tests, one small file each, in the app's private storage. */
object Journals {
    private const val KEPT = 50
    private fun folder(c: Context) = File(c.filesDir, "tests").apply { mkdirs() }

    @Synchronized fun save(c: Context, j: Journal) {
        runCatching {
            val f = File(folder(c), "${j.id}.json")
            val tmp = File(folder(c), "${j.id}.part")
            tmp.writeText(j.toJson())
            if (!tmp.renameTo(f)) tmp.delete()
        }
    }

    /** Newest first. */
    @Synchronized fun all(c: Context): List<Journal> =
        folder(c).listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { runCatching { Journal.fromJson(it.readText()) }.getOrNull() }.sortedByDescending { it.startedMs }

    /** Call once when the app's process starts, before any test: a test that still says it is running was cut off with the last process. */
    fun tidy(c: Context) {
        val all = all(c)
        all.filter { it.ended == Ended.RUNNING }.forEach { save(c, it.copy(ended = Ended.KILLED, why = reason(c, it.startedMs))) }
        all.drop(KEPT).forEach { File(folder(c), "${it.id}.json").delete() }
    }

    private fun reason(c: Context, since: Long): String {
        if (Build.VERSION.SDK_INT < 30) return ""
        val e = runCatching { c.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 10) }.getOrNull()?.lastOrNull { it.timestamp >= since } ?: return ""
        return when (e.reason) {
            ApplicationExitInfo.REASON_LOW_MEMORY -> "The phone ran low on memory."
            ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE -> "The app crashed."
            ApplicationExitInfo.REASON_ANR -> "The app stopped answering."
            ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED -> "It was closed by hand."
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Android said it used too much."
            ApplicationExitInfo.REASON_SIGNALED -> "Android ended it (signal ${e.status})."
            else -> "Android's reason: ${e.description ?: "number ${e.reason}"}."
        }
    }
}
