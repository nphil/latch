package net.nateshome.rootmanager.adapter.magisk

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.SuAction
import net.nateshome.rootmanager.core.engine.SuLogEntry
import net.nateshome.rootmanager.core.shell.FakeShell
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
class SuLogReaderTest {
    @get:Rule val tmp = TemporaryFolder()
    private val shell = FakeShell()

    private fun engine() = MagiskEngine(shell, suLogDir = tmp.newFolder("work"))

    private fun fixtureDb(rows: Int, command: String = "id"): String {
        val f = tmp.newFile("fixture.db").also { it.delete() }
        SQLiteDatabase.openOrCreateDatabase(f, null).use { db ->
            db.execSQL(
                "CREATE TABLE logs (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, fromUid INTEGER NOT NULL, " +
                    "toUid INTEGER NOT NULL, fromPid INTEGER NOT NULL, packageName TEXT NOT NULL, appName TEXT NOT NULL, " +
                    "command TEXT NOT NULL, action INTEGER NOT NULL, target INTEGER NOT NULL, context TEXT NOT NULL, " +
                    "gids TEXT NOT NULL, time INTEGER NOT NULL)",
            )
            for (i in 1..rows) db.insert(
                "logs", null,
                ContentValues().apply {
                    put("fromUid", 10000 + i); put("toUid", 0); put("fromPid", 100 + i)
                    put("packageName", "com.example.a$i"); put("appName", "App $i"); put("command", command)
                    put("action", if (i % 2 == 0) 1 else 2); put("target", -1)
                    put("context", "u:r:untrusted_app:s0"); put("gids", "3003"); put("time", 1_000L * i)
                },
            )
        }
        return "#\n" + Base64.getMimeEncoder().encodeToString(f.readBytes()) + "\n"
    }

    private fun Outcome<List<SuLogEntry>>.ok() = (this as Outcome.Ok).value
    private fun Outcome<List<SuLogEntry>>.err() = (this as Outcome.Err).error

    @Test fun rowsComeBackNewestFirstWithDecisionsAndRedactedCommand() = runBlocking {
        shell.reply(SuLogReader.COPY_COMMAND, fixtureDb(3, "sh -c 'x' --password hunter2 API_TOKEN=abc"))
        val rows = engine().suLog().ok()
        assertEquals(listOf(3, 2, 1), rows.map { it.fromUid - 10000 })
        assertEquals(listOf(SuAction.ALLOW, SuAction.DENY, SuAction.ALLOW), rows.map { it.action })
        assertEquals("com.example.a3", rows[0].packageName)
        assertEquals(103, rows[0].fromPid)
        assertEquals("sh -c 'x' --password *** API_TOKEN=***", rows[0].command)
        assertTrue(tmp.root.resolve("work").listFiles()!!.isEmpty()) // the copy is deleted
    }

    @Test fun historyIsBoundedAndPreviewShort() = runBlocking {
        shell.reply(SuLogReader.COPY_COMMAND, fixtureDb(SuLogReader.MAX_ROWS + 20, "x".repeat(300)))
        val rows = engine().suLog().ok()
        assertEquals(SuLogReader.MAX_ROWS, rows.size)
        assertEquals(81, rows[0].command.length)
    }

    @Test fun recorderMissingUnreadableAndEmptyAreThreeDifferentStates() = runBlocking {
        val e = engine()
        shell.reply(SuLogReader.COPY_COMMAND, "", exitCode = 66)
        assertEquals(OpError.Unavailable("Recorder"), e.suLog().err())
        shell.reply(SuLogReader.COPY_COMMAND, "#\nbm90IGEgZGF0YWJhc2U=\n")
        assertEquals("History could not be read", (e.suLog().err() as OpError.CommandFailed).stderr)
        shell.reply(SuLogReader.COPY_COMMAND, "", exitCode = 67)
        assertEquals("History could not be read", (e.suLog().err() as OpError.CommandFailed).stderr)
        shell.reply(SuLogReader.COPY_COMMAND, fixtureDb(0))
        assertEquals(emptyList<SuLogEntry>(), e.suLog().ok())
    }

    @Test fun neverWritesToTheOriginalAndClearIsUnsupported() = runBlocking {
        val e = engine()
        assertTrue(e.clearSuLog() is Outcome.Err)
        assertTrue(shell.commands.none { it.contains("DELETE") })
    }

    @Test fun previewHidesSecretsAndShortens() {
        assertEquals("curl -H Bearer ***", SuLogReader.preview("curl  -H\nBearer abc123"))
        assertEquals("run pass=***", SuLogReader.preview("run pass=pw"))
        assertEquals("ls -la", SuLogReader.preview(" ls -la "))
    }
}
