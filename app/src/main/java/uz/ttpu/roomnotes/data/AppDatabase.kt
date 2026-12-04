package uz.ttpu.roomnotes.data

import android.content.Context
import android.util.Log
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import java.util.concurrent.Executors
import uz.ttpu.roomnotes.BuildConfig

@Database(
    // Schema 4 preserves the former note.archived flag as an ArchivedNote row.
    entities = [
        Note::class, Notebook::class, Tag::class, NoteTagCrossRef::class,
        ArchivedNote::class, Contact::class, UserEntity::class
    ],
    version = 4,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 2, to = 3, spec = RenameNoteBody::class)]
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao
    abstract fun notebookDao(): NotebookDao
    abstract fun tagDao(): TagDao
    abstract fun contactDao(): ContactDao
    abstract fun userDao(): UserDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "notes.db"
            ).addMigrations(MIGRATION_1_2, MIGRATION_3_4).apply {
                if (BuildConfig.DEBUG) {
                    setQueryCallback({ sql, args -> Log.d("RoomSql", "$sql | $args") }, Executors.newSingleThreadExecutor())
                }
            }.build().also { instance = it }
        }
    }
}
