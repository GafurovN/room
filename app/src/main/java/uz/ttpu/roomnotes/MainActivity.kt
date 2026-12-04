package uz.ttpu.roomnotes

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import uz.ttpu.roomnotes.ui.RoomLabViewModel
import uz.ttpu.roomnotes.ui.GitHubUsersViewModel
import uz.ttpu.roomnotes.ui.NoteViewModel
import uz.ttpu.roomnotes.ui.NotebookUi
import uz.ttpu.roomnotes.ui.SortOrder

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(
                colorScheme = if (isSystemInDarkTheme()) {
                    darkColorScheme(primary = Color(0xFFABCFC3))
                } else {
                    lightColorScheme(primary = Color(0xFF306458), surface = Color(0xFFF8FAF6))
                }
            ) {
                RoomNotesApp()
            }
        }
    }
}

private enum class Page(val label: String) {
    Notes("Notes"), Notebooks("Notebooks"), Tags("Tags"), Users("GitHub"), Lab("Room lab")
}

@Composable
private fun RoomNotesApp() {
    val notes: NoteViewModel = viewModel(factory = NoteViewModel.Factory)
    var page by rememberSaveable { mutableStateOf(Page.Notes) }
    LaunchedEffect(notes) {
        if (BuildConfig.DEBUG) Log.d("RoomNotes", "NoteViewModel = ${notes.hashCode()}")
    }

    Scaffold { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            Text(
                "Room Notes",
                modifier = Modifier.padding(start = 20.dp, top = 16.dp, end = 20.dp),
                style = MaterialTheme.typography.headlineLarge
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (destination in Page.entries) {
                    if (destination != Page.Lab || BuildConfig.DEBUG) {
                        FilterChip(
                            selected = page == destination,
                            onClick = { page = destination },
                            label = { Text(destination.label) }
                        )
                    }
                }
            }
            when (page) {
                Page.Notes -> NoteScreen(notes)
                Page.Notebooks -> NotebookScreen(notes) {
                    notes.selectNotebook(it)
                    page = Page.Notes
                }
                Page.Tags -> TagScreen(notes)
                Page.Users -> UserScreen(viewModel(factory = GitHubUsersViewModel.Factory))
                Page.Lab -> if (BuildConfig.DEBUG) RoomLabScreen(viewModel(factory = RoomLabViewModel.Factory))
            }
        }
    }
}

@Composable
internal fun NoteScreen(viewModel: NoteViewModel) {
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    val search by viewModel.searchText.collectAsStateWithLifecycle()
    val sort by viewModel.sortOrder.collectAsStateWithLifecycle()
    val notebooks by viewModel.notebooks.collectAsStateWithLifecycle()
    val selected by viewModel.selectedNotebook.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val saving by viewModel.isSaving.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "search") {
            OutlinedTextField(
                value = search,
                onValueChange = viewModel::updateSearch,
                label = { Text("Search titles") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val choices = listOf("Newest" to SortOrder.Newest, "Title" to SortOrder.Title, "Pinned first" to SortOrder.PinnedFirst)
                for ((label, option) in choices) {
                    FilterChip(selected = sort == option, onClick = { viewModel.changeSort(option) }, label = { Text(label) })
                }
            }
            if (notebooks.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = selected == null, onClick = { viewModel.selectNotebook(null) }, label = { Text("All notes") })
                    for (notebook in notebooks) {
                        FilterChip(
                            selected = selected == notebook.id,
                            onClick = { viewModel.selectNotebook(notebook.id) },
                            label = { Text(notebook.name, maxLines = 1) }
                        )
                    }
                }
            }
        }
        item(key = "draft") {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("New note", style = MaterialTheme.typography.titleLarge)
                    OutlinedTextField(
                        value = draft.title,
                        onValueChange = viewModel::updateTitle,
                        label = { Text("Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = draft.body,
                        onValueChange = viewModel::updateBody,
                        label = { Text("Body") },
                        minLines = 2,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = draft.tags,
                        onValueChange = viewModel::updateTags,
                        label = { Text("Tags, separated by commas") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Button(onClick = viewModel::addNote, enabled = !saving) { Text("Add note") }
                }
            }
        }
        if (notes.isEmpty()) {
            item(key = "empty") { Text(if (search.isBlank()) "No notes yet." else "No matching notes.") }
        }
        items(notes, key = { it.id }) { note ->
            var expanded by rememberSaveable { mutableStateOf(false) }
            Card(
                onClick = { expanded = !expanded },
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(note.title, style = MaterialTheme.typography.titleLarge)
                    Text(note.dateText, style = MaterialTheme.typography.bodySmall)
                    val contents = if (expanded) note.body else note.preview
                    if (contents.isNotEmpty()) {
                        Text(contents, maxLines = if (expanded) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row {
                        TextButton(onClick = { viewModel.pin(note.id) }) { Text(if (note.pinned) "Unpin" else "Pin") }
                        TextButton(onClick = { viewModel.deleteNote(note.id) }) { Text("Delete") }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotebookScreen(viewModel: NoteViewModel, onOpen: (Long) -> Unit) {
    val notebooks by viewModel.notebooks.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf("") }
    var pending by remember { mutableStateOf<NotebookUi?>(null) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            OutlinedTextField(name, { name = it }, label = { Text("Notebook name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(onClick = { viewModel.createNotebook(name); name = "" }, enabled = name.isNotBlank()) { Text("Create notebook") }
            message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        if (notebooks.isEmpty()) item { Text("No notebooks yet.") }
        items(notebooks, key = { it.id }) { notebook ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(notebook.name, style = MaterialTheme.typography.titleLarge)
                    Text(if (notebook.noteCount == 1) "1 note" else "${notebook.noteCount} notes")
                    if (notebook.noteTitles.isNotEmpty()) {
                        Text(notebook.noteTitles.take(3).joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Row {
                        TextButton(onClick = { onOpen(notebook.id) }) { Text("Open") }
                        TextButton(onClick = { pending = notebook }) { Text("Delete notebook") }
                    }
                }
            }
        }
    }
    pending?.let { notebook ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Delete ${notebook.name}?") },
            text = { Text("Notes in this notebook will be deleted too.") },
            confirmButton = { TextButton(onClick = { viewModel.deleteNotebook(notebook.id); pending = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun TagScreen(viewModel: NoteViewModel) {
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    val notesToTags = tags.flatMap { tag -> tag.notes.map { note -> note to tag.name } }
        .groupBy(keySelector = { it.first }, valueTransform = { it.second })
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (tags.isEmpty()) item { Text("Add tags when creating a note to see its links here.") }
        if (tags.isNotEmpty()) {
            item { Text("Notes by tag", style = MaterialTheme.typography.titleLarge) }
            items(tags, key = { it.name }) { tag ->
                Text("${tag.name}: ${tag.notes.joinToString { it.title }.ifEmpty { "No notes" }}")
            }
            item { Text("Tags by note", style = MaterialTheme.typography.titleLarge) }
            for ((note, names) in notesToTags) item(key = "note-${note.id}") { Text("${note.title}: ${names.joinToString()}") }
        }
    }
}

@Composable
private fun UserScreen(viewModel: GitHubUsersViewModel) {
    val users by viewModel.users.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val error by viewModel.refreshError.collectAsStateWithLifecycle()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("GitHub users", style = MaterialTheme.typography.titleLarge)
            Button(onClick = viewModel::refresh, enabled = !refreshing) { Text("Refresh") }
            if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (users.isEmpty() && !refreshing) Text("No saved users yet.")
        }
        items(users, key = { it.id }) { Text(it.login) }
    }
}

@Composable
private fun RoomLabScreen(viewModel: RoomLabViewModel) {
    val result by viewModel.result.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(onClick = viewModel::tryBlockingRead) { Text("Try a blocking read") }
        Button(onClick = viewModel::tryTestOverride) { Text("Try a test-only override") }
        Button(onClick = viewModel::trySuspendRead) { Text("Try a suspend read") }
        Button(onClick = viewModel::inspectSchema) { Text("Inspect local schema") }
        if (result.isNotEmpty()) Text(result)
    }
}
