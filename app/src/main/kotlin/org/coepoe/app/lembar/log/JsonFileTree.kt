package org.coepoe.app.lembar.log

import android.util.Log
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.Instant
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executor
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

private const val QUEUE_CAPACITY = 1024

/**
 * Timber tree writing one JSON object per line to [RollingLogFile] on a background thread.
 * Never log secrets: no tokens, auth keys, headers, server URLs or passwords.
 */
class JsonFileTree(
    private val file: RollingLogFile,
    private val minPriority: Int,
    private val executor: Executor = backgroundExecutor(),
) : Timber.Tree() {
    override fun isLoggable(
        tag: String?,
        priority: Int,
    ): Boolean = priority >= minPriority

    override fun log(
        priority: Int,
        tag: String?,
        message: String,
        t: Throwable?,
    ) {
        val line = formatLogLine(Instant.now(), priority, tag, message, Thread.currentThread().name, t)
        executor.execute { file.append(line) }
    }
}

/** Formats one log entry as a single-line JSON object terminated by `\n`. */
fun formatLogLine(
    ts: Instant,
    priority: Int,
    tag: String?,
    message: String,
    thread: String,
    t: Throwable?,
): String {
    val stack = t?.stackTraceToString()
    // Timber appends the stack trace to the message; it already has its own field.
    val msg = if (stack == null) message else message.removeSuffix(stack).removeSuffix("\n")
    return buildJsonObject {
        put("ts", ts.toString())
        put("level", levelName(priority))
        put("tag", tag)
        put("msg", msg)
        put("thread", thread)
        if (t == null) {
            put("error", JsonNull)
        } else {
            putJsonObject("error") {
                put("class", t.javaClass.name)
                put("message", t.message)
                put("stack", stack)
            }
        }
    }.toString() + "\n"
}

private fun levelName(priority: Int): String =
    when (priority) {
        Log.VERBOSE -> "VERBOSE"
        Log.DEBUG -> "DEBUG"
        Log.INFO -> "INFO"
        Log.WARN -> "WARN"
        Log.ERROR -> "ERROR"
        Log.ASSERT -> "ASSERT"
        else -> priority.toString()
    }

// shortcut: a full queue drops new lines silently; add a dropped-lines counter if floods ever matter.
private fun backgroundExecutor(): Executor =
    ThreadPoolExecutor(
        1,
        1,
        0L,
        TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(QUEUE_CAPACITY),
        { r -> Thread(r, "lembar-log").apply { isDaemon = true } },
        ThreadPoolExecutor.DiscardPolicy(),
    )

/** `lembar.log` plus one rotated `lembar.log.1`, each kept under [maxBytes]. Not thread-safe: use one writer thread. */
class RollingLogFile(
    private val dir: File,
    private val maxBytes: Long,
) {
    val current = File(dir, "lembar.log")
    val rotated = File(dir, "lembar.log.1")

    fun append(line: String) {
        val bytes = line.toByteArray()
        try {
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot create $dir")
            if (current.length() > 0 && current.length() + bytes.size > maxBytes) rotate()
            FileOutputStream(current, true).use { it.write(bytes) }
        } catch (e: IOException) {
            // Disk full or unwritable: the line is lost, but logging must never crash the app or recurse into Timber.
            System.err.println("lembar-log: write failed: $e")
        }
    }

    private fun rotate() {
        if (rotated.exists() && !rotated.delete()) throw IOException("cannot delete $rotated")
        if (!current.renameTo(rotated)) throw IOException("cannot rotate $current")
    }
}
