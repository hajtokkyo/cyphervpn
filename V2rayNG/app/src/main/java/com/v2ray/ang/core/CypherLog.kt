package com.v2ray.ang.core

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Cypher: the on-device diagnostic log. Every step of a connection that matters for
 * finding out why it failed is appended here with a timestamp — app-entry provisioning
 * (WARP key fetch, profile build, the SNI rolled for this entry), each connection
 * attempt, the exit-IP check with its per-endpoint answers, the Psiphon toggle, and any
 * error — so the owner can open the Logs screen after a failed connect and send the
 * file instead of guessing.
 *
 * One plain-text file in the app-private files dir, newest last, capped at [MAX_LINES]
 * lines. The UI process (provisioner, home screen) and the daemon process (the warm-up
 * job in [CoreServiceManager]) both write to it, so every append takes an exclusive
 * file lock and never throws: a diagnostic log must never break the app. Lines are
 * written by one single-thread executor per process, fire-and-forget, so callers on
 * the main thread stay unblocked. [clear] truncates synchronously on the calling
 * thread — call it off the main thread; a line appended concurrently may reappear
 * afterwards, which is honest behaviour.
 */
object CypherLog {
    /** The log keeps at most this many lines; older lines are dropped on trim. */
    const val MAX_LINES = 500

    private const val DIR_NAME = "cypher-log"
    private const val FILE_NAME = "cypher.log"

    /** The file is trimmed back to [MAX_LINES] lines once it grows past this size. */
    private const val TRIM_BYTES = 96 * 1024L

    private val timeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
    private val writer = Executors.newSingleThreadExecutor()

    /** Appends [message] with the current local time. Never throws. */
    fun append(context: Context, message: String) {
        val appContext = context.applicationContext
        val line = formatLine(LocalDateTime.now().format(timeFormatter), message)
        writer.execute { writeLine(appContext, line) }
    }

    /** The file the log lives in. */
    fun logFile(context: Context): File = File(File(context.filesDir, DIR_NAME), FILE_NAME)

    /** Every line of the log, oldest first; empty when there is no log yet. Never throws. */
    fun readAll(context: Context): List<String> {
        val file = logFile(context)
        if (!file.exists()) return emptyList()
        return try {
            RandomAccessFile(file, "r").use { raf ->
                raf.channel.lock(0L, Long.MAX_VALUE, true).use {
                    val bytes = ByteArray(raf.length().toInt())
                    raf.readFully(bytes)
                    String(bytes, StandardCharsets.UTF_8).lines().filter { it.isNotEmpty() }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Empties the log. Runs on the calling thread; call it off the main thread. */
    fun clear(context: Context) {
        try {
            val file = logFile(context.applicationContext)
            if (!file.exists()) return
            RandomAccessFile(file, "rw").use { raf ->
                raf.channel.lock().use { raf.setLength(0) }
            }
        } catch (_: Exception) {
            // The diagnostic log must never break the app.
        }
    }

    /** `"[2026-12-11 16:40:02] message"`. Pure, so the unit test can assert it. */
    internal fun formatLine(timestamp: String, message: String): String = "[$timestamp] $message"

    /** The last [max] lines of [lines], in order. Pure, so the unit test can assert it. */
    internal fun trimLines(lines: List<String>, max: Int): List<String> =
        if (lines.size <= max) lines else lines.takeLast(max)

    private fun writeLine(context: Context, line: String) {
        try {
            val file = logFile(context).apply { parentFile?.mkdirs() }
            RandomAccessFile(file, "rw").use { raf ->
                raf.channel.lock().use {
                    raf.seek(raf.length())
                    raf.write((line + "\n").toByteArray(StandardCharsets.UTF_8))
                    if (raf.length() > TRIM_BYTES) {
                        raf.seek(0)
                        val bytes = ByteArray(raf.length().toInt())
                        raf.readFully(bytes)
                        val kept = trimLines(
                            String(bytes, StandardCharsets.UTF_8).lines().filter { it.isNotEmpty() },
                            MAX_LINES,
                        )
                        raf.setLength(0)
                        raf.seek(0)
                        raf.write((kept.joinToString("\n") + "\n").toByteArray(StandardCharsets.UTF_8))
                    }
                }
            }
        } catch (_: Exception) {
            // The diagnostic log must never break the app.
        }
    }
}
