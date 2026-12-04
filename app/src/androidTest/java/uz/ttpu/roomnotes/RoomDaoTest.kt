package uz.ttpu.roomnotes

import android.database.sqlite.SQLiteConstraintException
import android.util.Log
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.cash.turbine.test
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import uz.ttpu.roomnotes.data.Address
import uz.ttpu.roomnotes.data.AppDatabase
import uz.ttpu.roomnotes.data.Contact
import uz.ttpu.roomnotes.data.Note
import uz.ttpu.roomnotes.data.NoteDao
import uz.ttpu.roomnotes.data.Notebook
import uz.ttpu.roomnotes.data.Priority
import uz.ttpu.roomnotes.data.RoomNoteRepository
import java.time.Instant
import kotlin.system.measureNanoTime
import kotlin.test.assertFailsWith

@RunWith(AndroidJUnit4::class)
class RoomDaoTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var database: AppDatabase
    private lateinit var notes: NoteDao

    @Before fun setup() {
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        notes = database.noteDao()
    }

    @After fun teardown() { database.close() }

    @Test fun insertsAndReadsGeneratedIds() = runBlocking<Unit> {
        val id = notes.insert(Note(title = "One"))
        val ids = notes.insertAll(listOf(Note(title = "Two"), Note(title = "Three")))
        assertTrue(id > 0)
        assertEquals(3, (ids + id).toSet().size)
        assertEquals("One", notes.findById(id)?.title)
        Log.i("RoomLabTest", "insert=$id, insertAll=$ids")
    }

    @Test fun updateReturnsZeroWhenTheRowIsMissing() = runBlocking<Unit> {
        val id = notes.insert(Note(title = "Before"))
        val updated = notes.update(Note(id = id, title = "After"))
        val missing = notes.update(Note(id = id + 100, title = "Missing"))
        assertEquals(1, updated)
        assertEquals(0, missing)
        assertEquals("After", notes.findById(id)?.title)
        Log.i("RoomLabTest", "update=$updated, missing update=$missing")
    }

    @Test fun deletesByEntityAndId() = runBlocking<Unit> {
        val first = Note(id = notes.insert(Note(title = "First")), title = "First")
        val secondId = notes.insert(Note(title = "Second"))
        val deleted = notes.delete(first)
        assertEquals(1, deleted)
        assertEquals(0, notes.delete(first))
        assertEquals(1, notes.deleteById(secondId))
        assertEquals(0, notes.count())
        Log.i("RoomLabTest", "delete=$deleted")
    }

    @Test fun ordersByCreatedAtAndFiltersByTimestamp() = runBlocking<Unit> {
        notes.insertAll(listOf(Note(title = "Old", createdAt = 10), Note(title = "New", createdAt = 50)))
        assertEquals(listOf("New", "Old"), notes.getAll().map { it.title })
        assertEquals(listOf("New"), notes.createdAfter(10).map { it.title })
    }

    @Test fun sqliteLikeFoldsAsciiAndFollowsTheDeviceUnicodeBehavior() = runBlocking<Unit> {
        notes.insertAll(listOf(Note(title = "Salom"), Note(title = "Салом"), Note(title = "Ассалом")))
        assertEquals(listOf("Salom"), notes.search("SALOM").first().map { it.title })
        assertEquals(setOf("Салом", "Ассалом"), notes.search("алом").first().map { it.title }.toSet())
        val sqliteFoldsCyrillic = database.openHelper.writableDatabase
            .query("SELECT 'Салом' LIKE 'САЛОМ'").use { rows ->
                assertTrue(rows.moveToFirst())
                rows.getInt(0) == 1
            }
        val expected = if (sqliteFoldsCyrillic) setOf("Салом", "Ассалом") else emptySet()
        val uppercaseMatches = notes.search("САЛОМ").first().map { it.title }.toSet()
        assertEquals(expected, uppercaseMatches)
        Log.i("RoomLabTest", "LIKE: ASCII case folded; Cyrillic case folded=$sqliteFoldsCyrillic, matches=$uppercaseMatches")
    }

    @Test fun upsertUpdatesWithoutChangingId() = runBlocking<Unit> {
        val id = notes.insert(Note(title = "Before"))
        notes.upsert(Note(id = id, title = "After"))
        assertEquals(1, notes.count())
        assertEquals("After", notes.findById(id)?.title)
    }

    @Test fun duplicatePrimaryKeyThrowsSQLiteConstraintException() = runBlocking<Unit> {
        notes.insert(Note(id = 777, title = "First"))
        val failure = assertFailsWith<SQLiteConstraintException> {
            notes.insert(Note(id = 777, title = "Duplicate"))
        }
        assertEquals("First", notes.findById(777)?.title)
        Log.i("RoomLabTest", "duplicate primary key: ${failure.javaClass.name}")
    }

    @Test fun cascadeDeletesNotesAndLinksWhenNotebookIsDeleted() = runBlocking<Unit> {
        val id = database.notebookDao().insert(Notebook(name = "Class"))
        RoomNoteRepository(database).add(Note(title = "Cascade", notebookId = id), listOf("Room"))
        assertEquals(1, database.notebookDao().observeWithNotes().first().single().notes.size)
        database.notebookDao().deleteById(id)
        assertEquals(0, notes.count())
        assertTrue(database.tagDao().observeWithNotes().first().single().notes.isEmpty())
    }

    @Test fun missingParentThrowsSQLiteConstraintException() = runBlocking<Unit> {
        val failure = assertFailsWith<SQLiteConstraintException> {
            notes.insert(Note(title = "Invalid", notebookId = 999))
        }
        assertEquals(0, notes.count())
        Log.i("RoomLabTest", "unmatched foreign key: ${failure.javaClass.name}")
    }

    @Test fun restrictRejectsDeletingAParentWithChildren() = runBlocking<Unit> {
        Room.inMemoryDatabaseBuilder(context, RestrictDatabase::class.java)
            .allowMainThreadQueries().build().useRoom { restrict ->
                restrict.dao().insertParent(RestrictParent(1))
                restrict.dao().insertChild(RestrictChild(1, 1))
                val failure = assertFailsWith<SQLiteConstraintException> { restrict.dao().deleteParent(1) }
                assertEquals(1, restrict.dao().childCount())
                Log.i("RoomLabTest", "restricted delete: ${failure.javaClass.name}")
            }
    }

    @Test fun replacingTheNotebookCascadesButUpsertPreservesChildren() = runBlocking<Unit> {
        val dao = database.notebookDao()
        val id = dao.insert(Notebook(name = "Initial"))
        repeat(3) { notes.insert(Note(title = "Replace $it", notebookId = id)) }
        dao.replaceForLab(Notebook(id, "Replaced"))
        val afterReplace = notes.count()
        repeat(3) { notes.insert(Note(title = "Upsert $it", notebookId = id)) }
        dao.upsert(Notebook(id, "Updated"))
        val afterUpsert = notes.count()
        assertEquals(0, afterReplace)
        assertEquals(3, afterUpsert)
        Log.i("RoomLabTest", "notes after REPLACE=$afterReplace, after UPSERT=$afterUpsert")
    }

    @Test fun readsTagRelationshipsInBothDirections() = runBlocking<Unit> {
        val repository = RoomNoteRepository(database)
        val first = repository.add(Note(title = "Room"), listOf("android", "sqlite"))
        val second = repository.add(Note(title = "Flow"), listOf("android", "kotlin"))
        assertEquals(setOf("android", "sqlite"), notes.withTags(first)?.tags?.map { it.name }?.toSet())
        assertEquals(setOf("android", "kotlin"), notes.withTags(second)?.tags?.map { it.name }?.toSet())
        val relationships = database.tagDao().observeWithNotes().first()
        assertEquals(setOf("android", "kotlin", "sqlite"), relationships.map { it.tag.name }.toSet())
        assertEquals(setOf(first, second), relationships.first { it.tag.name == "android" }.notes.map { it.id }.toSet())
    }

    @Test fun persistsColumnsAndConverters() = runBlocking<Unit> {
        val columns = database.openHelper.writableDatabase.query("PRAGMA table_info(note)").use { cursor ->
            val nameColumn = cursor.getColumnIndexOrThrow("name")
            buildSet { while (cursor.moveToNext()) add(cursor.getString(nameColumn)) }
        }
        val indexes = database.openHelper.writableDatabase.query("PRAGMA index_list(note)").use { cursor ->
            val nameColumn = cursor.getColumnIndexOrThrow("name")
            buildSet { while (cursor.moveToNext()) add(cursor.getString(nameColumn)) }
        }
        assertTrue(columns.containsAll(setOf("id", "title", "content", "created_at", "pinned", "priority")))
        assertFalse("isSelected" in columns)
        assertTrue("index_note_created_at" in indexes)
        val contactDao = database.contactDao()
        val address = Address("Main", "Tashkent")
        val work = Address("East", "Samarqand")
        val labels = listOf("with,a comma", "a \"quote\"")
        val empty = contactDao.insert(Contact(homeAddress = address, workAddress = work))
        val filled = contactDao.insert(Contact(homeAddress = address, workAddress = work, labels = labels))
        assertEquals(emptyList<String>(), contactDao.findById(empty)?.labels)
        assertEquals(labels, contactDao.findById(filled)?.labels)
        assertEquals(work, contactDao.findById(filled)?.workAddress)
        val instant = Instant.ofEpochMilli(100_500L)
        val withoutReminder = notes.insert(Note(title = "Null instant"))
        val withReminder = notes.insert(Note(title = "Reminder", reminderAt = instant, priority = Priority.HIGH))
        assertNull(notes.findById(withoutReminder)?.reminderAt)
        assertEquals(instant, notes.findById(withReminder)?.reminderAt)
        assertEquals(Priority.HIGH, notes.findById(withReminder)?.priority)
        Log.i("RoomLabTest", "note columns=$columns, indexes=$indexes")
    }

    @Test fun observesInsertUpdateAndIgnoresAnUnrelatedTableWrite() = runBlocking<Unit> {
        notes.observeAll().test {
            assertTrue(awaitItem().isEmpty())
            val id = notes.insert(Note(title = "First"))
            assertEquals("First", awaitItem().single().title)
            notes.update(Note(id = id, title = "Updated"))
            assertEquals("Updated", awaitItem().single().title)
            database.contactDao().insert(Contact(homeAddress = Address("A", "B"), workAddress = Address("C", "D")))
            kotlinx.coroutines.delay(100)
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun plannerUsesCreatedAtIndexAfterIndexCreation() {
        val sqlite = database.openHelper.writableDatabase
        sqlite.execSQL("DROP INDEX index_note_created_at")
        sqlite.beginTransaction()
        try {
            sqlite.compileStatement("INSERT INTO note (title, content, created_at, pinned) VALUES ('Seed', '', ?, 0)").use { insert ->
                for (time in 1L..50_000L) {
                    insert.bindLong(1, time)
                    insert.executeInsert()
                }
            }
            sqlite.setTransactionSuccessful()
        } finally {
            sqlite.endTransaction()
        }
        val sql = "SELECT * FROM note WHERE created_at > 49950"
        fun plan() = sqlite.query("EXPLAIN QUERY PLAN $sql").use {
            assertTrue(it.moveToFirst())
            it.getString(it.getColumnIndexOrThrow("detail"))
        }
        fun medianMillis(): Double {
            val samples = List(5) {
                measureNanoTime { sqlite.query(sql).use { cursor -> assertEquals(50, cursor.count) } }
            }.sorted()
            return samples[2] / 1_000_000.0
        }
        val before = plan()
        val scanMs = medianMillis()
        sqlite.execSQL("CREATE INDEX index_note_created_at ON note(created_at)")
        val after = plan()
        val searchMs = medianMillis()
        assertTrue(before, before.contains("SCAN", ignoreCase = true))
        assertTrue(after, after.contains("SEARCH", ignoreCase = true) && after.contains("index_note_created_at"))
        Log.i("RoomLabTest", "50,000 notes: $before ($scanMs ms); $after ($searchMs ms)")
    }
}

@Entity
data class RestrictParent(@PrimaryKey val id: Int)

@Entity(
    foreignKeys = [ForeignKey(
        entity = RestrictParent::class,
        parentColumns = ["id"],
        childColumns = ["parentId"],
        onDelete = ForeignKey.RESTRICT
    )],
    indices = [Index("parentId")]
)
data class RestrictChild(@PrimaryKey val id: Int, val parentId: Int)

@Dao
interface RestrictDao {
    @Insert suspend fun insertParent(parent: RestrictParent)
    @Insert suspend fun insertChild(child: RestrictChild)

    @Query("DELETE FROM RestrictParent WHERE id = :id")
    suspend fun deleteParent(id: Int)

    @Query("SELECT COUNT(*) FROM RestrictChild")
    suspend fun childCount(): Int
}

@Database(entities = [RestrictParent::class, RestrictChild::class], version = 1, exportSchema = false)
abstract class RestrictDatabase : RoomDatabase() {
    abstract fun dao(): RestrictDao
}
