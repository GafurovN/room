package uz.ttpu.roomnotes.ui

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uz.ttpu.roomnotes.data.AppDatabase
import uz.ttpu.roomnotes.data.GitHubApi
import uz.ttpu.roomnotes.data.GitHubUserRepository
import uz.ttpu.roomnotes.data.Note
import uz.ttpu.roomnotes.data.NoteRepository
import uz.ttpu.roomnotes.data.RoomNoteRepository
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

sealed interface SortOrder {
    data object Newest : SortOrder
    data object Title : SortOrder
    data object PinnedFirst : SortOrder
}

data class NoteUi(
    val id: Long,
    val title: String,
    val preview: String,
    val dateText: String,
    val pinned: Boolean,
    val body: String
)
data class NotebookUi(val id: Long, val name: String, val noteCount: Int, val noteTitles: List<String>)
data class TaggedNoteUi(val id: Long, val title: String)
data class TagUi(val name: String, val notes: List<TaggedNoteUi>)
data class Draft(val title: String = "", val body: String = "", val tags: String = "")

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class NoteViewModel(private val repository: NoteRepository) : ViewModel() {
    private val sharing = SharingStarted.WhileSubscribed(5_000)
    private val dateFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy").withZone(ZoneId.systemDefault())
    private val newestFirst = compareByDescending<Note> { it.createdAt }.thenByDescending { it.id }

    private val query = MutableStateFlow("")
    private val order = MutableStateFlow<SortOrder>(SortOrder.Newest)
    private val notebook = MutableStateFlow<Long?>(null)
    private val editor = MutableStateFlow(Draft())
    private val status = MutableStateFlow<String?>(null)
    private val saving = MutableStateFlow(false)

    val searchText = query.asStateFlow()
    val sortOrder = order.asStateFlow()
    val selectedNotebook = notebook.asStateFlow()
    val draft = editor.asStateFlow()
    val message = status.asStateFlow()
    val isSaving = saving.asStateFlow()

    private val matchingNotes = query.map(String::trim).debounce { if (it.isEmpty()) 0L else 300L }
        .distinctUntilChanged()
        .flatMapLatest { if (it.isEmpty()) repository.observeAll() else repository.search(it) }

    val notes = combine(matchingNotes, order, notebook) { items, sort, selected ->
        val visible = if (selected == null) items else items.filter { it.notebookId == selected }
        val comparator = when (sort) {
            SortOrder.Newest -> newestFirst
            SortOrder.Title -> compareBy<Note> { it.title.lowercase() }.then(newestFirst)
            SortOrder.PinnedFirst -> compareByDescending<Note> { it.pinned }.then(newestFirst)
        }
        visible.sortedWith(comparator).map {
            val body = it.body.trim().lineSequence().firstOrNull().orEmpty()
            NoteUi(it.id, it.title, body, dateFormatter.format(Instant.ofEpochMilli(it.createdAt)), it.pinned, it.body)
        }
    }.stateIn(viewModelScope, sharing, emptyList())

    val notebooks = repository.notebooks().map { rows ->
        rows.map { NotebookUi(it.notebook.id, it.notebook.name, it.notes.size, it.notes.sortedWith(newestFirst).map(Note::title)) }
    }.stateIn(viewModelScope, sharing, emptyList())

    val tags = repository.tags().map { rows ->
        rows.map { row ->
            TagUi(row.tag.name, row.notes.sortedWith(newestFirst).map { TaggedNoteUi(it.id, it.title) })
        }
    }.stateIn(viewModelScope, sharing, emptyList())

    fun updateSearch(text: String) { query.value = text }
    fun changeSort(sort: SortOrder) { order.value = sort }
    fun selectNotebook(id: Long?) { notebook.value = id }
    fun updateTitle(text: String) { editor.update { it.copy(title = text) } }
    fun updateBody(text: String) { editor.update { it.copy(body = text) } }
    fun updateTags(text: String) { editor.update { it.copy(tags = text) } }

    fun addNote() {
        val current = editor.value
        val title = current.title.trim()
        when {
            title.isEmpty() -> { status.value = "Enter a note title."; return }
            title.length > 100 -> { status.value = "Use 100 characters or fewer for the title."; return }
        }
        if (!saving.compareAndSet(expect = false, update = true)) return
        status.value = null
        val notebookId = notebook.value
        viewModelScope.launch {
            try {
                val names = current.tags.split(',').map(String::trim).filter(String::isNotEmpty).distinct()
                repository.add(Note(title = title, body = current.body, notebookId = notebookId), names)
                editor.compareAndSet(current, Draft())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                status.value = "Couldn’t save the note."
            } finally {
                saving.value = false
            }
        }
    }

    fun createNotebook(name: String) {
        val trimmed = name.trim()
        if (trimmed.isNotEmpty()) write { repository.addNotebook(trimmed) }
    }

    fun deleteNote(id: Long) = write { repository.delete(id) }

    fun deleteNotebook(id: Long) = write {
        repository.deleteNotebook(id)
        notebook.compareAndSet(id, null)
    }

    fun pin(id: Long) = write { repository.togglePinned(id) }

    private fun write(operation: suspend () -> Unit) = viewModelScope.launch {
        try {
            operation()
            status.value = null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            status.value = "Couldn’t update the notes."
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application: Application = checkNotNull(this[APPLICATION_KEY])
                NoteViewModel(RoomNoteRepository(AppDatabase.get(application)))
            }
        }
    }
}

class GitHubUsersViewModel(private val repository: GitHubUserRepository) : ViewModel() {
    val users = repository.users.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val loading = MutableStateFlow(false)
    private val error = MutableStateFlow<String?>(null)
    val refreshing = loading.asStateFlow()
    val refreshError = error.asStateFlow()

    init { refresh() }

    fun refresh() {
        if (!loading.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            error.value = null
            try {
                repository.refresh()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error.value = "Refresh failed. Saved users are still available."
            } finally {
                loading.value = false
            }
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = checkNotNull(this[APPLICATION_KEY])
                GitHubUsersViewModel(GitHubUserRepository(AppDatabase.get(application), GitHubApi.create()))
            }
        }
    }
}
