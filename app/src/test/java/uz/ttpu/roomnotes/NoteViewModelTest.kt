package uz.ttpu.roomnotes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import androidx.lifecycle.viewModelScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import uz.ttpu.roomnotes.data.Note
import uz.ttpu.roomnotes.data.NoteRepository
import uz.ttpu.roomnotes.data.NotebookWithNotes
import uz.ttpu.roomnotes.data.TagWithNotes
import uz.ttpu.roomnotes.ui.NoteViewModel
import uz.ttpu.roomnotes.ui.SortOrder

@OptIn(ExperimentalCoroutinesApi::class)
class NoteViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeNoteRepository
    private lateinit var viewModel: NoteViewModel

    @Before fun setup() {
        Dispatchers.setMain(dispatcher)
        repository = FakeNoteRepository()
        viewModel = NoteViewModel(repository)
    }

    @After fun teardown() {
        viewModel.viewModelScope.cancel()
        Dispatchers.resetMain()
    }

    @Test fun loadsNotesAndReflectsADecisionToDelete() = runTest(dispatcher) {
        collectNotes()
        assertTrue(viewModel.notes.value.isEmpty())
        repository.rows.value = listOf(Note(7, "Saved note"))
        runCurrent()
        assertEquals(listOf("Saved note"), viewModel.notes.value.map { it.title })
        viewModel.deleteNote(7)
        runCurrent()
        assertTrue(viewModel.notes.value.isEmpty())
    }

    @Test fun rejectsBlankTitle() = runTest(dispatcher) {
        viewModel.updateTitle(" \t ")
        viewModel.addNote()
        runCurrent()
        assertTrue(repository.rows.value.isEmpty())
        assertEquals("Enter a note title.", viewModel.message.value)
    }

    @Test fun trimsTitleAndAddsNoteWithTags() = runTest(dispatcher) {
        collectNotes()
        viewModel.updateTitle("  Salom  ")
        viewModel.updateBody("A note body")
        viewModel.updateTags(" room, kotlin, room ")
        viewModel.addNote()
        runCurrent()
        assertEquals("Salom", repository.rows.value.single().title)
        assertEquals(listOf("room", "kotlin"), repository.lastTags)
        assertEquals("A note body", viewModel.notes.value.single().preview)
        assertEquals("", viewModel.draft.value.title)
    }

    @Test fun rejectsTitlesOverTheLimitAndAcceptsTheBoundary() = runTest(dispatcher) {
        viewModel.updateTitle("A".repeat(101))
        viewModel.addNote()
        runCurrent()
        assertTrue(repository.rows.value.isEmpty())
        assertEquals("Use 100 characters or fewer for the title.", viewModel.message.value)
        viewModel.updateTitle(" " + "A".repeat(100) + " ")
        viewModel.addNote()
        runCurrent()
        assertEquals(100, repository.rows.value.single().title.length)
    }

    @Test fun sortsFiveNotesIncludingEqualTitles() = runTest(dispatcher) {
        repository.rows.value = listOf(
            Note(1, "Delta", createdAt = 10, pinned = true),
            Note(2, "Alpha", createdAt = 20),
            Note(3, "Alpha", createdAt = 30, pinned = true),
            Note(4, "Beta", createdAt = 40),
            Note(5, "Echo", createdAt = 50)
        )
        collectNotes()
        assertIds(5, 4, 3, 2, 1)
        viewModel.changeSort(SortOrder.Title)
        runCurrent()
        assertIds(3, 2, 4, 1, 5)
        viewModel.changeSort(SortOrder.PinnedFirst)
        runCurrent()
        assertIds(3, 1, 5, 4, 2)
    }

    @Test fun onlySearchesOnceWhileTypingWithinTheDebounceWindow() = runTest(dispatcher) {
        collectNotes()
        for (text in listOf("S", "Sa", "Sal", "Salo", "Salom")) {
            viewModel.updateSearch(text)
            runCurrent()
            assertTrue(repository.searchCalls.isEmpty())
        }
        advanceTimeBy(299)
        runCurrent()
        assertTrue(repository.searchCalls.isEmpty())
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("Salom"), repository.searchCalls)
    }

    private fun TestScope.collectNotes() {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.notes.collect {} }
        runCurrent()
    }

    private fun assertIds(vararg ids: Long) {
        assertEquals(ids.toList(), viewModel.notes.value.map { it.id })
    }
}

private class FakeNoteRepository : NoteRepository {
    val rows = MutableStateFlow<List<Note>>(emptyList())
    val searchCalls = mutableListOf<String>()
    var lastTags = emptyList<String>()
        private set
    private var nextId = 100L

    override fun observeAll() = rows
    override fun search(query: String) = rows.map { items -> items.filter { it.title.contains(query, ignoreCase = true) } }
        .also { searchCalls.add(query) }

    override fun notebooks() = MutableStateFlow(emptyList<NotebookWithNotes>())
    override fun tags() = MutableStateFlow(emptyList<TagWithNotes>())

    override suspend fun add(note: Note, tags: List<String>): Long {
        val id = nextId++
        lastTags = tags
        rows.value = rows.value + note.copy(id = id)
        return id
    }

    override suspend fun delete(id: Long) {
        rows.value = rows.value.filterNot { it.id == id }
    }

    override suspend fun addNotebook(name: String) = Unit
    override suspend fun deleteNotebook(id: Long) = Unit
    override suspend fun togglePinned(id: Long) = Unit
}
