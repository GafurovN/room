package uz.ttpu.roomnotes.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.room.Room
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uz.ttpu.roomnotes.data.AppDatabase

internal class RoomLabViewModel(private val application: Application) : ViewModel() {
    private val database = AppDatabase.get(application)
    private val output = MutableStateFlow("")
    val result = output.asStateFlow()

    fun tryBlockingRead() {
        output.value = try {
            "Blocking read: ${database.noteDao().getAllBlocking().size} notes"
        } catch (error: IllegalStateException) {
            Log.d("RoomNotes", "Blocking read rejected", error)
            "${error.javaClass.simpleName}: ${error.message}"
        }
    }

    fun tryTestOverride() {
        val database = Room.inMemoryDatabaseBuilder(application, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            output.value = "In-memory override: ${database.noteDao().getAllBlocking().size} notes"
        } finally {
            database.close()
        }
    }

    fun trySuspendRead() {
        viewModelScope.launch {
            output.value = "Suspend read: ${database.noteDao().getAll().size} notes"
        }
    }

    fun inspectSchema() {
        viewModelScope.launch {
            output.value = withContext(Dispatchers.IO) {
                val sqlite = database.openHelper.readableDatabase
                fun names(sql: String): String = sqlite.query(sql).use { cursor ->
                    val column = cursor.getColumnIndexOrThrow("name")
                    buildList { while (cursor.moveToNext()) add(cursor.getString(column)) }.joinToString()
                }
                val notes = database.noteDao().count()
                val columns = names("PRAGMA table_info(note)")
                val indexes = names("PRAGMA index_list(note)")
                val contact = names("PRAGMA table_info(contact)")
                "$notes stored notes\n\nNote columns\n$columns\n\nNote indexes\n$indexes\n\nContact columns\n$contact"
            }
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { RoomLabViewModel(checkNotNull(this[APPLICATION_KEY])) }
        }
    }
}
