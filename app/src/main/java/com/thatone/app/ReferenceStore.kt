package com.thatone.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import com.thatone.vision.UnitPoint
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

internal data class SavedReference(val id: UUID, val bitmap: Bitmap, val selection: UnitPoint? = null)

/** The header and upright, metadata-free image commit as one app-private file. */
internal class ReferenceStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "reference-session"))

    @Synchronized
    fun read(): SavedReference? {
        val input = try {
            file.openRead()
        } catch (_: FileNotFoundException) {
            if (!file.baseFile.exists()) return null
            throw FileNotFoundException("Saved reference cannot be opened")
        }
        return DataInputStream(input).use { data ->
            check(data.readInt() == 1)
            val id = UUID(data.readLong(), data.readLong())
            val point = if (data.readBoolean()) UnitPoint(data.readDouble(), data.readDouble()) else null
            check(point == null || point.inBounds())
            SavedReference(id, checkNotNull(BitmapFactory.decodeStream(data)), point)
        }
    }

    @Synchronized
    fun write(reference: SavedReference) {
        val stream = file.startWrite()
        try {
            val data = DataOutputStream(stream)
            data.writeInt(1)
            data.writeLong(reference.id.mostSignificantBits)
            data.writeLong(reference.id.leastSignificantBits)
            val point = reference.selection
            data.writeBoolean(point != null)
            if (point != null) {
                require(point.inBounds())
                data.writeDouble(point.x)
                data.writeDouble(point.y)
            }
            check(reference.bitmap.compress(Bitmap.CompressFormat.PNG, 100, data))
            data.flush()
            file.finishWrite(stream)
        } catch (failure: Throwable) {
            file.failWrite(stream)
            throw failure
        }
    }

    @Synchronized
    fun delete() {
        file.delete()
        check(!file.baseFile.exists())
    }
}
