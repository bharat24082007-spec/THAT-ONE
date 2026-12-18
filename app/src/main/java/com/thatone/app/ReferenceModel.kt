package com.thatone.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.thatone.vision.UnitPoint
import java.io.InputStream
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Page { Home, Capture, Select, Locate }

data class Workspace(
    val page: Page = Page.Home,
    val reference: Bitmap? = null,
    val selection: UnitPoint? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

class ReferenceModel(application: Application) : AndroidViewModel(application) {
    private var importJob: Job? = null
    private val state = MutableStateFlow(Workspace())
    val workspace = state.asStateFlow()

    fun openCamera(page: Page) {
        require(page == Page.Capture || page == Page.Locate)
        if (page == Page.Locate && (state.value.selection == null || state.value.reference == null)) return
        state.update { it.copy(page = page, error = null) }
    }

    fun back() {
        if (state.value.page == Page.Locate) {
            state.update { it.copy(page = Page.Select, error = null) }
        } else {
            importJob?.cancel()
            state.value = Workspace()
        }
    }

    fun select(point: UnitPoint) = state.update { it.copy(selection = point, error = null) }

    fun cameraError(message: String) = state.update { it.copy(error = message) }

    fun captured(bitmap: Bitmap) {
        if (state.value.page == Page.Capture) state.value = Workspace(Page.Select, bitmap)
    }

    fun import(uri: Uri) {
        importJob?.cancel()
        state.update { it.copy(loading = true, error = null) }
        importJob = viewModelScope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    val open = { checkNotNull(resolver.openInputStream(uri)) }
                    val exif = try {
                        open().use(::ExifInterface)
                    } catch (_: IOException) {
                        null
                    }
                    decodeReference(open, exif?.rotationDegrees ?: 0, exif?.isFlipped == true)
                }
                state.value = Workspace(Page.Select, bitmap)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                state.update { it.copy(loading = false, error = "Couldn’t open this image. Choose another photo.") }
            }
        }
    }
}

internal fun decodeReference(
    open: () -> InputStream,
    rotation: Int,
    flipHorizontally: Boolean = false,
): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, bounds) }
    require(bounds.outWidth > 0 && bounds.outHeight > 0)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1440) sample *= 2
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val bitmap = checkNotNull(open().use { BitmapFactory.decodeStream(it, null, options) })
    if (rotation == 0 && !flipHorizontally) return bitmap
    val matrix = Matrix()
    if (flipHorizontally) matrix.setScale(-1f, 1f)
    matrix.postRotate(rotation.toFloat())
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true).also {
        if (it !== bitmap) bitmap.recycle()
    }
}
