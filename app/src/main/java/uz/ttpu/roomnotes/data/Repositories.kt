package uz.ttpu.roomnotes.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.GET

interface NoteRepository {
    fun observeAll(): Flow<List<Note>>
    fun search(query: String): Flow<List<Note>>
    fun notebooks(): Flow<List<NotebookWithNotes>>
    fun tags(): Flow<List<TagWithNotes>>
    suspend fun add(note: Note, tags: List<String>): Long
    suspend fun addNotebook(name: String)
    suspend fun delete(id: Long)
    suspend fun deleteNotebook(id: Long)
    suspend fun togglePinned(id: Long)
}

class RoomNoteRepository(private val database: AppDatabase) : NoteRepository {
    private val notes = database.noteDao()
    private val notebooks = database.notebookDao()
    private val tags = database.tagDao()

    override fun observeAll() = notes.observeAll()
    override fun search(query: String) = notes.search(query)
    override fun notebooks() = notebooks.observeWithNotes()
    override fun tags() = tags.observeWithNotes()

    override suspend fun add(note: Note, tags: List<String>): Long = database.withTransaction {
        val noteId = notes.insert(note)
        for (name in tags) {
            val insertedId = this@RoomNoteRepository.tags.insert(Tag(name = name))
            val tagId = if (insertedId != -1L) insertedId else {
                checkNotNull(this@RoomNoteRepository.tags.findId(name))
            }
            this@RoomNoteRepository.tags.link(NoteTagCrossRef(noteId, tagId))
        }
        noteId
    }

    override suspend fun addNotebook(name: String) {
        notebooks.insert(Notebook(name = name))
    }

    override suspend fun delete(id: Long) {
        notes.deleteById(id)
    }

    override suspend fun deleteNotebook(id: Long) {
        notebooks.deleteById(id)
    }

    override suspend fun togglePinned(id: Long) {
        notes.togglePinned(id)
    }
}

data class User(val id: Long, val login: String)

@Serializable
data class GitHubUserDto(val id: Long, val login: String)

interface GitHubApi {
    @GET("users")
    suspend fun users(): List<GitHubUserDto>

    companion object {
        fun create(baseUrl: String = "https://api.github.com/"): GitHubApi {
            val json = Json { ignoreUnknownKeys = true }
            return Retrofit.Builder()
                .baseUrl(baseUrl)
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(GitHubApi::class.java)
        }
    }
}

class GitHubUserRepository(private val database: AppDatabase, private val api: GitHubApi) {
    private val dao = database.userDao()
    private val refreshLock = Mutex()
    val users: Flow<List<User>> = dao.observeAll().map { rows -> rows.map { User(it.id, it.login) } }

    suspend fun refresh() = refreshLock.withLock {
        val downloaded = api.users().map { UserEntity(it.id, it.login) }
        database.withTransaction {
            dao.clear()
            dao.insertAll(downloaded)
        }
    }
}
