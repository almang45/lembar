package org.coepoe.app.lembar.log

import android.util.Log
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

class JsonFileTreeTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val ts = Instant.parse("2026-12-20T01:02:03.456Z")

    private fun parse(line: String): JsonObject {
        assertTrue("line must end with a single newline", line.endsWith("\n"))
        assertFalse("line must not contain a raw newline", line.dropLast(1).contains('\n'))
        return Json.parseToJsonElement(line).jsonObject
    }

    private fun JsonObject.str(key: String) = getValue(key).jsonPrimitive.content

    // Real control characters are the point here, so no raw string.
    @Suppress("StringShouldBeRawString")
    @Test
    fun lineHasRequiredFieldsAndEscapesSpecialCharacters() {
        val msg = "quote \" backslash \\ newline \n tab \t unicode é"
        val json = parse(formatLogLine(ts, Log.INFO, "Tag", msg, "main", null))

        assertEquals(setOf("ts", "level", "tag", "msg", "thread", "error"), json.keys)
        assertEquals("2026-12-20T01:02:03.456Z", json.str("ts"))
        assertEquals("INFO", json.str("level"))
        assertEquals("Tag", json.str("tag"))
        assertEquals(msg, json.str("msg"))
        assertEquals("main", json.str("thread"))
        assertEquals(JsonNull, json["error"])
    }

    @Test
    fun errorHasClassMessageAndStackWithoutDuplicatingItInMsg() {
        val error = IllegalStateException("boom")
        // Timber hands log() the message with the stack trace appended.
        val timberMessage = "failed\n" + error.stackTraceToString()
        val json = parse(formatLogLine(ts, Log.ERROR, null, timberMessage, "io", error))

        assertEquals("failed", json.str("msg"))
        assertEquals(JsonNull, json["tag"])
        val err = json.getValue("error").jsonObject
        assertEquals("java.lang.IllegalStateException", err.str("class"))
        assertEquals("boom", err.str("message"))
        assertTrue(err.str("stack").startsWith("java.lang.IllegalStateException: boom"))
    }

    @Test
    fun treeWritesLoggableLevelsOnly() {
        val file = RollingLogFile(File(tmp.root, "logs"), maxBytes = 1L shl 20)
        val tree = JsonFileTree(file, minPriority = Log.INFO, executor = { it.run() })

        tree.d("hidden")
        tree.i("shown")
        tree.e(IllegalArgumentException("bad"), "oops")

        val lines = file.current.readLines()
        assertEquals(listOf("INFO", "ERROR"), lines.map { parse(it + "\n").str("level") })
        assertEquals("oops", parse(lines[1] + "\n").str("msg"))
    }

    @Test
    fun rotatesWhenNextLineWouldExceedLimitAndKeepsOneBackup() {
        val file = RollingLogFile(File(tmp.root, "logs"), maxBytes = 25)
        val line = "0123456789\n" // 11 bytes

        file.append(line)
        file.append(line)
        assertFalse(file.rotated.exists())
        assertEquals(22, file.current.length())

        file.append("second\n")
        assertEquals(line + line, file.rotated.readText())
        assertEquals("second\n", file.current.readText())

        file.append("third-line-long-enough\n")
        assertEquals("second\n", file.rotated.readText())
        assertEquals("third-line-long-enough\n", file.current.readText())
        assertEquals(setOf("lembar.log", "lembar.log.1"), File(tmp.root, "logs").list()?.toSet())
    }

    @Test
    fun unwritableDirectoryDoesNotThrow() {
        val blocker = tmp.newFile("not-a-dir")
        RollingLogFile(File(blocker, "logs"), maxBytes = 100).append("x\n")
    }
}
