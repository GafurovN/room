package uz.ttpu.roomnotes.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Ignore
import androidx.room.Index
import androidx.room.Junction
import androidx.room.PrimaryKey
import androidx.room.Relation
import androidx.room.TypeConverter
import java.time.Instant
import kotlinx.serialization.json.Json

enum class Priority { LOW, NORMAL, HIGH }

@Entity(
    tableName = "note",
    foreignKeys = [
        ForeignKey(
            entity = Notebook::class,
            parentColumns = ["id"],
            childColumns = ["notebookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("created_at"), Index("notebookId")]
)
data class Note(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    @ColumnInfo(name = "content") val body: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
    val pinned: Boolean = false,
    val notebookId: Long? = null,
    val reminderAt: Instant? = null,
    @ColumnInfo(defaultValue = "'NORMAL'") val priority: Priority = Priority.NORMAL
) {
    @Ignore var isSelected: Boolean = false
}

// Schema 4 stores archived flags here so the column can be removed without losing old values.
@Entity(
    tableName = "archived_note",
    foreignKeys = [
        ForeignKey(
            entity = Note::class,
            parentColumns = ["id"],
            childColumns = ["noteId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class ArchivedNote(@PrimaryKey val noteId: Long)

@Entity(tableName = "notebook")
data class Notebook(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String
)

data class NotebookWithNotes(
    @Embedded val notebook: Notebook,
    @Relation(parentColumn = "id", entityColumn = "notebookId") val notes: List<Note>
)

@Entity(tableName = "tag", indices = [Index(value = ["name"], unique = true)])
data class Tag(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String
)

@Entity(
    tableName = "note_tag",
    primaryKeys = ["noteId", "tagId"],
    foreignKeys = [
        ForeignKey(
            entity = Note::class,
            parentColumns = ["id"],
            childColumns = ["noteId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = Tag::class,
            parentColumns = ["id"],
            childColumns = ["tagId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("tagId")]
)
data class NoteTagCrossRef(val noteId: Long, val tagId: Long)

data class NoteWithTags(
    @Embedded val note: Note,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(NoteTagCrossRef::class, parentColumn = "noteId", entityColumn = "tagId")
    )
    val tags: List<Tag>
)

data class TagWithNotes(
    @Embedded val tag: Tag,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(NoteTagCrossRef::class, parentColumn = "tagId", entityColumn = "noteId")
    )
    val notes: List<Note>
)

data class Address(val street: String, val city: String)

@Entity(tableName = "contact")
data class Contact(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @Embedded val homeAddress: Address,
    @Embedded(prefix = "work_") val workAddress: Address,
    val labels: List<String> = emptyList()
)

@Entity(tableName = "github_user")
data class UserEntity(
    @PrimaryKey val id: Long,
    val login: String
)

class Converters {
    @TypeConverter fun instantToLong(value: Instant?): Long? = value?.toEpochMilli()

    @TypeConverter fun longToInstant(value: Long?): Instant? = value?.let(Instant::ofEpochMilli)

    @TypeConverter fun tagsToJson(value: List<String>): String = Json.encodeToString(value)

    @TypeConverter fun jsonToTags(value: String): List<String> = Json.decodeFromString(value)

    @TypeConverter fun priorityToName(value: Priority): String = value.name

    @TypeConverter fun nameToPriority(value: String): Priority = Priority.valueOf(value)
}
