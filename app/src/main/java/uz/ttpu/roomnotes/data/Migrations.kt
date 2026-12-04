package uz.ttpu.roomnotes.data

import androidx.room.RenameColumn
import androidx.room.migration.AutoMigrationSpec
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE note ADD COLUMN priority TEXT NOT NULL DEFAULT 'NORMAL'")
    }
}

@RenameColumn(tableName = "note", fromColumnName = "body", toColumnName = "content")
class RenameNoteBody : AutoMigrationSpec

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // Dropping a parent table can cascade into its junction table. Save the links first.
        db.execSQL("CREATE TEMP TABLE note_tag_backup AS SELECT noteId, tagId FROM note_tag")
        db.execSQL("CREATE TEMP TABLE note_sequence_backup AS SELECT seq FROM sqlite_sequence WHERE name = 'note'")
        db.execSQL("CREATE TEMP TABLE archived_note_backup AS SELECT id FROM note WHERE archived != 0")
        db.execSQL("DROP TABLE note_tag")

        db.execSQL(
            """
            CREATE TABLE note_new (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                title TEXT NOT NULL,
                content TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                pinned INTEGER NOT NULL,
                notebookId INTEGER,
                reminderAt INTEGER,
                priority TEXT NOT NULL DEFAULT 'NORMAL',
                FOREIGN KEY(notebookId) REFERENCES notebook(id) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO note_new (id, title, content, created_at, pinned, notebookId, reminderAt, priority)
            SELECT id, title, content, created_at, pinned, notebookId, reminderAt, priority FROM note
            """.trimIndent()
        )
        db.execSQL("DROP TABLE note")
        db.execSQL("ALTER TABLE note_new RENAME TO note")
        db.execSQL("CREATE INDEX index_note_created_at ON note(created_at)")
        db.execSQL("CREATE INDEX index_note_notebookId ON note(notebookId)")

        db.execSQL(
            """
            CREATE TABLE note_tag (
                noteId INTEGER NOT NULL,
                tagId INTEGER NOT NULL,
                PRIMARY KEY(noteId, tagId),
                FOREIGN KEY(noteId) REFERENCES note(id) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(tagId) REFERENCES tag(id) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX index_note_tag_tagId ON note_tag(tagId)")
        db.execSQL("INSERT INTO note_tag (noteId, tagId) SELECT noteId, tagId FROM note_tag_backup")
        db.execSQL("DROP TABLE note_tag_backup")
        db.execSQL(
            """
            CREATE TABLE archived_note (
                noteId INTEGER PRIMARY KEY NOT NULL,
                FOREIGN KEY(noteId) REFERENCES note(id) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("INSERT INTO archived_note (noteId) SELECT id FROM archived_note_backup")
        db.execSQL("DROP TABLE archived_note_backup")
        db.execSQL(
            """
            INSERT INTO sqlite_sequence(name, seq)
            SELECT 'note', seq FROM note_sequence_backup
            WHERE NOT EXISTS (SELECT 1 FROM sqlite_sequence WHERE name = 'note')
            """.trimIndent()
        )
        db.execSQL(
            """
            UPDATE sqlite_sequence SET seq = MAX(seq, COALESCE((SELECT seq FROM note_sequence_backup), seq))
            WHERE name = 'note'
            """.trimIndent()
        )
        db.execSQL("DROP TABLE note_sequence_backup")
    }
}
