package uz.ttpu.roomnotes

import android.util.Log
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import uz.ttpu.roomnotes.data.AppDatabase
import uz.ttpu.roomnotes.data.MIGRATION_1_2
import uz.ttpu.roomnotes.data.MIGRATION_3_4
import java.util.UUID
import kotlin.test.assertFailsWith

@RunWith(AndroidJUnit4::class)
class RoomMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val databaseName = "room-migration-${UUID.randomUUID()}.db"

    @get:Rule
    val helper = MigrationTestHelper(instrumentation, AppDatabase::class.java)

    @After fun deleteDatabase() { context.deleteDatabase(databaseName) }

    @Test fun addsPriorityAndKeepsBothExistingRows() {
        helper.createDatabase(databaseName, 1).use { it.seed("body") }
        helper.runMigrationsAndValidate(databaseName, 2, true, MIGRATION_1_2).use { db ->
            db.query("SELECT id, priority FROM note ORDER BY id").use { rows ->
                assertEquals(2, rows.count)
                assertTrue(rows.moveToNext())
                assertEquals(3L, rows.getLong(0))
                assertEquals("NORMAL", rows.getString(1))
                assertTrue(rows.moveToNext())
                assertEquals(9L, rows.getLong(0))
                assertEquals("NORMAL", rows.getString(1))
            }
        }
    }

    @Test fun detectsAnIncorrectManualMigration() {
        helper.createDatabase(databaseName, 1).use { it.seed("body") }
        val broken = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE note ADD COLUMN priority INTEGER NOT NULL DEFAULT 0")
            }
        }
        val failure = assertFailsWith<IllegalStateException> {
            helper.runMigrationsAndValidate(databaseName, 2, true, broken).close()
        }
        assertTrue(failure.message.orEmpty().contains("note"))
        Log.i("RoomLabTest", "Broken migration: ${failure.message}")
    }

    @Test fun autoMigrationRenamesBodyWithoutLosingValues() {
        helper.createDatabase(databaseName, 2).use { it.seed("body") }
        helper.runMigrationsAndValidate(databaseName, 3, true).use { db ->
            assertEquals("Saved text", db.firstString("SELECT content FROM note WHERE id = 3"))
            assertEquals("NORMAL", db.firstString("SELECT priority FROM note WHERE id = 3"))
        }
    }

    @Test fun rebuildPreservesNotesLinksAndTheIdSequence() {
        helper.createDatabase(databaseName, 3).use { db ->
            db.seed("content")
            db.execSQL("INSERT INTO note (id, title, content, created_at, pinned) VALUES (120, 'Deleted', '', 3, 0)")
            db.execSQL("DELETE FROM note WHERE id = 120")
            db.execSQL("UPDATE note SET priority = 'HIGH', archived = 1 WHERE id = 3")
        }
        helper.runMigrationsAndValidate(databaseName, 4, true, MIGRATION_3_4).use { db ->
            assertEquals("3", db.firstString("SELECT noteId FROM archived_note"))
            assertEquals("Saved text", db.firstString("SELECT content FROM note WHERE id = 3"))
            assertEquals("HIGH", db.firstString("SELECT priority FROM note WHERE id = 3"))
            assertEquals("7", db.firstString("SELECT tagId FROM note_tag WHERE noteId = 3"))
            assertEquals("2", db.firstString("SELECT COUNT(*) FROM note"))
            assertEquals("120", db.firstString("SELECT seq FROM sqlite_sequence WHERE name = 'note'"))
            db.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
        }
    }

    @Test fun fullUpgradeFromVersionOneCanBeOpenedByTheLatestApp() {
        helper.createDatabase(databaseName, 1).use { it.seed("body") }
        Room.databaseBuilder(context, AppDatabase::class.java, databaseName)
            .addMigrations(MIGRATION_1_2, MIGRATION_3_4).build().useRoom { room ->
                val sqlite = room.openHelper.writableDatabase
                assertEquals("Saved text", sqlite.firstString("SELECT content FROM note WHERE id = 3"))
                assertEquals("7", sqlite.firstString("SELECT tagId FROM note_tag WHERE noteId = 3"))
            }
    }

    @Test fun missingMigrationFailsWhileTestOnlyDestructiveFallbackDropsRows() {
        helper.createDatabase(databaseName, 2).use { it.seed("body") }
        Room.databaseBuilder(context, AppDatabase::class.java, databaseName).build().useRoom { room ->
            val failure = assertFailsWith<IllegalStateException> { room.openHelper.writableDatabase }
            assertTrue(failure.message.orEmpty().contains("migration", ignoreCase = true))
            Log.i("RoomLabTest", "Missing migration: ${failure.message}")
        }
        Room.databaseBuilder(context, AppDatabase::class.java, databaseName)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build().useRoom { room ->
                assertEquals("0", room.openHelper.writableDatabase.firstString("SELECT COUNT(*) FROM note"))
            }
    }

    private fun SupportSQLiteDatabase.seed(bodyColumn: String) {
        execSQL("INSERT INTO notebook (id, name) VALUES (1, 'Class')")
        execSQL("INSERT INTO note (id, title, $bodyColumn, created_at, pinned, notebookId) VALUES (3, 'First', 'Saved text', 1, 0, 1)")
        execSQL("INSERT INTO note (id, title, $bodyColumn, created_at, pinned) VALUES (9, 'Second', 'Another note', 2, 1)")
        execSQL("INSERT INTO tag (id, name) VALUES (7, 'sqlite')")
        execSQL("INSERT INTO note_tag (noteId, tagId) VALUES (3, 7)")
    }

    private fun SupportSQLiteDatabase.firstString(sql: String): String = query(sql).use { rows ->
        assertTrue(rows.moveToFirst())
        rows.getString(0)
    }
}
