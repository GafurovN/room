package uz.ttpu.roomnotes

import androidx.room.RoomDatabase

internal inline fun <D : RoomDatabase, T> D.useRoom(block: (D) -> T): T = try {
    block(this)
} finally {
    close()
}
