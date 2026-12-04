package uz.ttpu.roomnotes.data

import androidx.lifecycle.LiveData
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {
    @Insert suspend fun insert(note: Note): Long

    @Insert suspend fun insertAll(notes: List<Note>): List<Long>

    @Update suspend fun update(note: Note): Int

    @Delete suspend fun delete(note: Note): Int

    @Query("DELETE FROM note WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("UPDATE note SET pinned = NOT pinned WHERE id = :id")
    suspend fun togglePinned(id: Long): Int

    @Upsert suspend fun upsert(note: Note)

    @Query("SELECT * FROM note ORDER BY created_at DESC, id DESC")
    suspend fun getAll(): List<Note>

    @Query("SELECT * FROM note ORDER BY created_at DESC, id DESC")
    fun observeAll(): Flow<List<Note>>

    @Query("SELECT * FROM note ORDER BY created_at DESC, id DESC")
    fun getAllBlocking(): List<Note>

    @Query("SELECT * FROM note WHERE id = :id")
    suspend fun findById(id: Long): Note?

    @Query("SELECT * FROM note WHERE title LIKE '%' || :q || '%' ORDER BY created_at DESC, id DESC")
    fun search(q: String): Flow<List<Note>>

    @Query("SELECT COUNT(*) FROM note")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM note")
    fun observeCount(): LiveData<Int>

    @Query("SELECT * FROM note WHERE created_at > :timestamp ORDER BY created_at DESC")
    suspend fun createdAfter(timestamp: Long): List<Note>

    @Transaction
    @Query("SELECT * FROM note WHERE id = :id")
    suspend fun withTags(id: Long): NoteWithTags?
}

@Dao
interface NotebookDao {
    @Insert suspend fun insert(notebook: Notebook): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replaceForLab(notebook: Notebook): Long

    @Upsert suspend fun upsert(notebook: Notebook)

    @Query("DELETE FROM notebook WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Transaction
    @Query("SELECT * FROM notebook ORDER BY name COLLATE NOCASE, id")
    fun observeWithNotes(): Flow<List<NotebookWithNotes>>
}

@Dao
interface TagDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(tag: Tag): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun link(ref: NoteTagCrossRef)

    @Query("SELECT id FROM tag WHERE name = :name")
    suspend fun findId(name: String): Long?

    @Transaction
    @Query("SELECT * FROM tag ORDER BY name COLLATE NOCASE, id")
    fun observeWithNotes(): Flow<List<TagWithNotes>>
}

@Dao
interface ContactDao {
    @Insert suspend fun insert(contact: Contact): Long

    @Query("SELECT * FROM contact WHERE id = :id")
    suspend fun findById(id: Long): Contact?
}

@Dao
interface UserDao {
    @Query("SELECT * FROM github_user ORDER BY login COLLATE NOCASE, id")
    fun observeAll(): Flow<List<UserEntity>>

    @Insert suspend fun insertAll(users: List<UserEntity>)

    @Query("DELETE FROM github_user")
    suspend fun clear()
}
