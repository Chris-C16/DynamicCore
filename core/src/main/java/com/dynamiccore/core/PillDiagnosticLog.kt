package com.dynamiccore.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PillDiagnosticLog {
    private const val MAX_LINES = 120
    private val lock = Any()
    private val lines = ArrayDeque<String>(MAX_LINES)
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun log(tag: String, msg: String) {
        synchronized(lock) {
            val ts = timeFormat.format(Date())
            lines.addLast("[$ts] [$tag] $msg")
            while (lines.size > MAX_LINES) {
                lines.removeFirst()
            }
        }
    }

    fun dump(): String = synchronized(lock) {
        lines.joinToString("\n")
    }

    fun clear() {
        synchronized(lock) {
            lines.clear()
        }
    }
}
