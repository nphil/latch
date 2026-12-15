package net.nateshome.rootmanager.adapter.magisk

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class SuLogDropTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var drop: File
    private lateinit var work: File
    private val now = 1_000_000_000L

    @Before fun setUp() {
        drop = tmp.newFolder("drop")
        work = tmp.newFolder("work")
        val db = File(drop, "sulogs.db")
        SQLiteDatabase.openOrCreateDatabase(db, null).use {
            it.execSQL(
                "CREATE TABLE logs (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, fromUid INTEGER NOT NULL, " +
                    "toUid INTEGER NOT NULL, fromPid INTEGER NOT NULL, packageName TEXT NOT NULL, appName TEXT NOT NULL, " +
                    "command TEXT NOT NULL, action INTEGER NOT NULL, target INTEGER NOT NULL, context TEXT NOT NULL, " +
                    "gids TEXT NOT NULL, time INTEGER NOT NULL)",
            )
            it.insert("logs", null, ContentValues().apply {
                put("fromUid", 10350); put("toUid", 0); put("fromPid", 1); put("packageName", "com.termux"); put("appName", "Termux")
                put("command", "id"); put("action", 2); put("target", -1); put("context", "c"); put("gids", ""); put("time", 5L)
            })
        }
    }

    private fun seq(atSeconds: Long) = File(drop, "seq").writeText("$atSeconds 1 2 3 4\n")
    private fun reader() = SuLogDrop(drop, work) { now * 1000 }

    @Test fun aFreshCopyIsReadWithRowIdsAndTheWorkFolderIsCleaned() {
        seq(now - 5)
        val rows = reader().read()!!
        assertEquals(listOf("Termux"), rows.map { it.appName })
        assertEquals(1L, rows.single().id)
        assertTrue(work.listFiles()!!.isEmpty())
    }

    @Test fun aStaleOrMissingMarkerOrCopyMeansNothingAndNeverRoot() {
        assertNull(reader().read())
        seq(now - 600)
        assertNull(reader().read())
        seq(now - 1)
        File(drop, "sulogs.db").delete()
        assertNull(reader().read())
    }
}
