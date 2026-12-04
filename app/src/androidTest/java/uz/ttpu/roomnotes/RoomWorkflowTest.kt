package uz.ttpu.roomnotes

import android.util.Log
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import uz.ttpu.roomnotes.data.AppDatabase
import uz.ttpu.roomnotes.data.RoomNoteRepository
import uz.ttpu.roomnotes.ui.NoteViewModel
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertFailsWith

@RunWith(AndroidJUnit4::class)
class RoomWorkflowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun blockingReadOnMainFailsAndSuspendReadWorks() {
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().useRoom { database ->
            val notes = database.noteDao()
            val failure = AtomicReference<IllegalStateException>()
            instrumentation.runOnMainSync {
                failure.set(assertFailsWith<IllegalStateException> { notes.getAllBlocking() })
            }
            assertTrue(failure.get().message.orEmpty().contains("main thread"))
            Log.i("RoomLabTest", "Blocking read on main: ${failure.get()}")
            // Invoke a suspend read from the main dispatcher. Room runs the query off it.
            runBlocking(kotlinx.coroutines.Dispatchers.Main) { assertTrue(notes.getAll().isEmpty()) }
        }

        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build().useRoom { database ->
                instrumentation.runOnMainSync { assertTrue(database.noteDao().getAllBlocking().isEmpty()) }
            }
    }

    @OptIn(FlowPreview::class)
    @Test fun measuresRoomSqlWithAndWithoutDebouncing() = runBlocking<Unit> {
        val searchArguments = CopyOnWriteArrayList<String>()
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .setQueryCallback({ sql, args ->
                if (sql.contains("WHERE title LIKE", ignoreCase = true)) {
                    searchArguments.add(args.single().toString())
                    Log.i("RoomLabTest", "Search SQL: $sql | $args")
                }
            }, Executor { command -> command.run() })
            .build().useRoom { database ->
                val dao = database.noteDao()
                val inputs = listOf("S", "Sa", "Sal", "Salo", "Salom")
                for (input in inputs) dao.search(input).first()
                val withoutDebounce = searchArguments.toList()
                assertEquals(inputs, withoutDebounce)
                searchArguments.clear()
                val typing = Channel<String>(Channel.UNLIMITED)
                val collector = launch {
                    typing.receiveAsFlow().debounce(300).take(1).collect { dao.search(it).first() }
                }
                for (input in inputs) typing.send(input)
                withTimeout(5_000) { collector.join() }
                typing.close()
                assertEquals(listOf("Salom"), searchArguments.toList())
                Log.i("RoomLabTest", "Query counts: without=${withoutDebounce.size}, with=${searchArguments.size}")
            }
    }

    @Test fun factoryKeepsTheViewModelAcrossActivityRecreation() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var managedBefore: NoteViewModel
            lateinit var manualBefore: NoteViewModel
            scenario.onActivity { activity ->
                managedBefore = ViewModelProvider(activity, NoteViewModel.Factory)[NoteViewModel::class.java]
                manualBefore = NoteViewModel(RoomNoteRepository(AppDatabase.get(activity)))
                managedBefore.updateTitle("Draft retained")
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                val managedAfter = ViewModelProvider(activity, NoteViewModel.Factory)[NoteViewModel::class.java]
                val manualAfter = NoteViewModel(RoomNoteRepository(AppDatabase.get(activity)))
                try {
                    assertSame(managedBefore, managedAfter)
                    assertNotSame(manualBefore, manualAfter)
                    assertEquals("Draft retained", managedAfter.draft.value.title)
                    Log.i("RoomLabTest", "Recreation: manual ${manualBefore.hashCode()} → ${manualAfter.hashCode()}, factory ${managedBefore.hashCode()} → ${managedAfter.hashCode()}")
                } finally {
                    manualBefore.viewModelScope.cancel()
                    manualAfter.viewModelScope.cancel()
                }
            }
        }
    }
}
