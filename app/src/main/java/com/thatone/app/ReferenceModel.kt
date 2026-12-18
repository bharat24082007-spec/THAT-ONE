package com.thatone.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Rect
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.thatone.vision.UnitPoint
import com.thatone.vision.ReferenceIssue
import com.thatone.vision.assessReference
import java.io.InputStream
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader

enum class Page { Home, Capture, Select, Locate }

data class Workspace(
    val page: Page = Page.Home,
    val reference: Bitmap? = null,
    val selection: UnitPoint? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val referenceId: UUID? = null,
    val restoreFailed: Boolean = false,
)

class ReferenceModel(application: Application) : AndroidViewModel(application) {
    private val store = ReferenceStore(application)
    private val state = MutableStateFlow(Workspace(loading = true))
    private var restoring = true
    private var pendingImport: Uri? = null
    private var pendingCamera: Page? = null
    val workspace = state.asStateFlow()

    init {
        state.update { it.copy(restoreFailed = true) }
        runOperation("Couldn’t restore the saved photo. Delete it to start over.") {
            val restored = try {
                withContext(Dispatchers.IO) { store.read() }
            } finally {
                restoring = false
            }
            state.value = restored?.toWorkspace() ?: Workspace()
            val uri = pendingImport
            val destination = pendingCamera
            pendingImport = null
            pendingCamera = null
            if (uri != null) import(uri)
            else if (destination != null) openCamera(destination)
        }
    }

    fun openCamera(page: Page) {
        require(page == Page.Capture || page == Page.Locate)
        if (restoring) {
            pendingCamera = page
            return
        }
        val current = state.value
        if (current.loading || current.restoreFailed) return
        if (page == Page.Locate && (current.page != Page.Select || current.selection == null || current.error != null)) return
        if (page == Page.Capture && current.page != Page.Home) return
        state.update { it.copy(page = page, error = null) }
    }

    fun back() {
        if (state.value.loading) return
        when (state.value.page) {
            Page.Locate -> state.update { it.copy(page = Page.Select, error = null) }
            Page.Capture -> state.value = Workspace()
            Page.Select, Page.Home -> Unit
        }
    }

    fun select(point: UnitPoint) {
        val current = state.value
        if (current.page != Page.Select || current.loading || !point.inBounds()) return
        val reference = SavedReference(checkNotNull(current.referenceId), checkNotNull(current.reference), point)
        runOperation("Couldn’t save the point. Tap to try again.") {
            val issue = withContext(Dispatchers.Default) {
                check(OpenCVLoader.initLocal())
                assessReference(reference.bitmap, point)
            }
            if (issue == null) {
                withContext(Dispatchers.IO) { store.write(reference) }
                state.value = reference.toWorkspace()
            } else {
                state.update { it.copy(loading = false, error = issue.message()) }
            }
        }
    }

    fun cameraError(message: String) = state.update { if (it.loading) it else it.copy(error = message) }
    fun clearError() = state.update { it.copy(error = null) }

    fun captured(bitmap: Bitmap) {
        if (state.value.page != Page.Capture || state.value.loading) {
            bitmap.recycle()
            return
        }
        runOperation("Couldn’t save the photo. Try taking it again.") { save(bitmap) }
    }

    fun import(uri: Uri) {
        if (restoring) {
            pendingImport = uri
            return
        }
        if (state.value.page != Page.Home || state.value.loading || state.value.restoreFailed) return
        runOperation("Couldn’t open or save this image. Choose another photo.") {
            val bitmap = withContext(Dispatchers.IO) {
                val resolver = getApplication<Application>().contentResolver
                val open = { checkNotNull(resolver.openInputStream(uri)) }
                decodeImportedReference(open)
            }
            save(bitmap)
        }
    }

    fun deleteReference() {
        if (state.value.loading) return
        runOperation("Couldn’t delete the saved photo. Try again.") {
            withContext(Dispatchers.IO) { store.delete() }
            state.value = Workspace()
        }
    }

    private suspend fun save(bitmap: Bitmap) {
        val reference = SavedReference(UUID.randomUUID(), bitmap)
        withContext(Dispatchers.IO) { store.write(reference) }
        state.value = reference.toWorkspace()
    }

    private fun SavedReference.toWorkspace() = Workspace(Page.Select, bitmap, selection, referenceId = id)

    private fun runOperation(message: String, operation: suspend () -> Unit) {
        state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                operation()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                state.update { it.copy(loading = false, error = message) }
            } catch (_: LinkageError) {
                state.update { it.copy(loading = false, error = "Image processing couldn’t start on this device.") }
            }
        }
    }
}

private fun ReferenceIssue.message() = when (this) {
    ReferenceIssue.Edge -> "Tap a detail farther from the photo’s edge."
    ReferenceIssue.Dark -> "Use more even light and take another photo."
    ReferenceIssue.Glare -> "Tilt away from the reflection or use softer light."
    ReferenceIssue.Blur -> "Hold steady, let the camera focus, and retake the photo."
    ReferenceIssue.Texture -> "Tap a detail with distinct lettering, corners, or texture."
}

internal fun decodeImportedReference(open: () -> InputStream): Bitmap {
    val exif = try {
        open().use(::ExifInterface)
    } catch (_: IOException) {
        null
    }
    return decodeReference(open, exif?.rotationDegrees ?: 0, exif?.isFlipped == true)
}

internal fun decodeReference(
    open: () -> InputStream,
    rotation: Int,
    flipHorizontally: Boolean = false,
    crop: Rect? = null,
    bufferWidth: Int = 0,
    bufferHeight: Int = 0,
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
    // CameraX's crop is in raw buffer coordinates. Apply it before rotating.
    val region = if (crop == null) Rect(0, 0, bitmap.width, bitmap.height) else Rect(
        crop.left * bitmap.width / bufferWidth,
        crop.top * bitmap.height / bufferHeight,
        (crop.right * bitmap.width + bufferWidth - 1) / bufferWidth,
        (crop.bottom * bitmap.height + bufferHeight - 1) / bufferHeight,
    )
    val matrix = Matrix()
    if (flipHorizontally) matrix.setScale(-1f, 1f)
    matrix.postRotate(rotation.toFloat())
    return Bitmap.createBitmap(bitmap, region.left, region.top, region.width(), region.height(), matrix, true).also {
        if (it !== bitmap) bitmap.recycle()
    }
}
