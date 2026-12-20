package com.thatone.app

import android.app.Application
import android.content.Intent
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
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
    val shareLink: String? = null,
    val shareStatus: String? = null,
    val shareOpen: Boolean = false,
    val sharePendingDeletion: Boolean = false,
    val pointReceived: Boolean = false,
    val pointSubmitted: Boolean = false,
    val shareRemote: Boolean = false,
    val shareExpiresAt: Long? = null,
    val uploadProgress: Float? = null,
    val senderSignedIn: Boolean = false,
)

class ReferenceModel(application: Application) : AndroidViewModel(application) {
    private val store = ReferenceStore(application)
    private val shareStore = ShareStore(application)
    private val exchange = PointExchange()
    private val senderAuth = SenderAuth(application)
    private val remoteExchange = RemoteExchange(senderAuth)
    private var senderSubject: String? = null
    private var upload: Job? = null
    private var share: ShareSession? = null
    private val state = MutableStateFlow(Workspace(loading = true))
    private var restoring = true
    private var pendingImport: Uri? = null
    private var pendingCamera: Page? = null
    val workspace = state.asStateFlow()

    init {
        state.update { it.copy(restoreFailed = true) }
        runOperation("Couldn’t restore the saved photo. Delete it to start over.") {
            val (restored, savedShare) = try {
                withContext(Dispatchers.IO) { store.read() to shareStore.read() }
            } finally {
                restoring = false
            }
            share = savedShare
            if (share?.referenceId != restored?.id) share = share?.copy(revoking = true, link = null)
            state.value = restored?.toWorkspace() ?: Workspace()
            if (SenderAuth.configured) senderSubject = runCatching { senderAuth.signedInSubject() }.getOrNull()
            showShare()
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
        if (page == Page.Locate && (current.page != Page.Select || current.selection == null ||
                current.error != null || share?.let { it.referenceId == current.referenceId && it.operation == null && !it.revoking } == true)
        ) return
        if (page == Page.Capture && current.page != Page.Home) return
        state.update { it.copy(page = page, error = null) }
    }

    fun back() {
        if (state.value.loading) return
        when (state.value.page) {
            Page.Locate -> state.update { it.copy(page = Page.Select, error = null) }
            Page.Capture -> state.update { it.copy(page = Page.Home, error = null) }
            Page.Select, Page.Home -> Unit
        }
    }

    fun select(point: UnitPoint) {
        val current = state.value
        if (current.page != Page.Select || current.loading || current.shareOpen || !point.inBounds()) return
        val reference = SavedReference(checkNotNull(current.referenceId), checkNotNull(current.reference), point)
        runOperation("Couldn’t save the point. Tap to try again.") {
            val issue = quality(reference.bitmap, point)
            if (issue == null) {
                withContext(Dispatchers.IO) { store.write(reference) }
                state.value = reference.toWorkspace()
                showShare()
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
            val pending = share?.copy(revoking = true, link = null)
            withContext(Dispatchers.IO) {
                if (pending != null) shareStore.write(pending)
                store.delete()
            }
            share = pending
            state.value = Workspace()
            showShare()
        }
    }

    fun shareReference(setupKey: String) {
        val current = state.value
        val bitmap = current.reference ?: return
        val referenceId = current.referenceId ?: return
        val previous = share
        if (current.loading || previous?.revoking == true || previous?.link != null || previous?.remote == true) return
        if (previous != null && System.currentTimeMillis() >= previous.expiresAt) {
            revokeShare()
            return
        }
        val existing = previous?.takeIf { it.referenceId == referenceId && setupKey.isBlank() }
        if (existing == null && !setupKey.trim().matches(Regex("[A-Za-z0-9_-]{24}"))) {
            state.update { it.copy(error = "Enter the private setup key shown by the development service.") }
            return
        }
        if (previous != null && existing == null) return
        val pending = existing ?: ShareSession.create(referenceId, setupKey.trim())
        runOperation("Couldn’t reach the private service. Retry or revoke this link.") {
            withContext(Dispatchers.IO) { shareStore.write(pending) }
            share = pending
            showShare()
            try {
                val published = withContext(Dispatchers.IO) {
                    exchange.publish(pending, bitmap).also(shareStore::write)
                }
                share = published
                state.update { it.copy(loading = false) }
                showShare()
            } catch (error: ExchangeFailure) {
                if (error.status !in setOf(400, 403, 410, 413, 415)) throw error
                withContext(Dispatchers.IO) { shareStore.write(null) }
                share = null
                state.update { it.copy(loading = false, error = if (error.status == 403) "That setup key was rejected."
                    else "The private service couldn’t share this photo. Start a new link.") }
                showShare()
            }
        }
    }

    suspend fun signInIntent() = senderAuth.signInIntent()

    fun finishSignIn(result: Intent) {
        if (state.value.loading) return
        runOperation("Couldn’t sign in. Check the connection and use the sender account for this link.") {
            senderSubject = senderAuth.finish(result, share?.remoteOwner)
            state.update { it.copy(loading = false) }
            showShare()
        }
    }

    fun signOut() {
        if (state.value.loading || share?.remote == true) return
        runOperation("Couldn’t clear the sender session. Try again.") {
            senderAuth.signOut()
            senderSubject = null
            state.update { it.copy(loading = false) }
            showShare()
        }
    }

    fun shareRemoteReference() {
        val current = state.value
        val bitmap = current.reference ?: return
        val referenceId = current.referenceId ?: return
        val subject = senderSubject ?: return
        val previous = share
        if (current.loading || (previous != null && (!previous.remote || previous.revoking ||
                previous.link != null || previous.referenceId != referenceId))) return
        val now = System.currentTimeMillis()
        if (previous != null && now >= previous.startedAt + 600_000) {
            revokeShare()
            return
        }
        val pending = previous ?: ShareSession(UUID.randomUUID(), referenceId, "", remoteOwner = subject,
            remoteOrigin = BuildConfig.STAGING_ORIGIN, startedAt = now)
        state.update { it.copy(uploadProgress = 0f) }
        upload = runOperation("Upload interrupted. Retry the link or revoke it.") {
            try {
                withContext(Dispatchers.IO) { shareStore.write(pending) }
                share = pending
                showShare()
                val published = remoteExchange.publish(pending, bitmap) { progress ->
                    state.update { if (it.uploadProgress == null) it else it.copy(uploadProgress = progress) }
                }
                withContext(Dispatchers.IO) { shareStore.write(published) }
                share = published
                showShare()
            } catch (_: SenderSignInRequired) {
                senderSubject = null
                showShare()
                state.update { it.copy(shareStatus = "Sign in again to retry the link.") }
            } catch (error: ExchangeFailure) {
                val message = when (error.status) {
                    401 -> "Sender access unavailable. Check your staging account."
                    410 -> "Link expired or the phone clock differs from the service. Revoke it to start again."
                    413, 415 -> "The service couldn’t accept this photo. Revoke the link to start again."
                    429, 503 -> "The service is busy or the share limit is reached. Try again later."
                    else -> "Couldn’t set up the link. Retry or revoke it."
                }
                state.update { it.copy(shareStatus = message) }
            } catch (_: javax.net.ssl.SSLException) {
                state.update { it.copy(shareStatus = "The staging certificate couldn’t be verified.") }
            } finally {
                state.update { it.copy(loading = false, uploadProgress = null) }
            }
        }
    }

    fun cancelUpload() {
        val active = upload?.takeIf { it.isActive } ?: return
        upload = null
        viewModelScope.launch {
            active.cancelAndJoin()
            // A cancelled write may already have reached disk or the service.
            try {
                share = withContext(Dispatchers.IO) { shareStore.read() }
                if (share != null) revokeShare() else showShare()
            } catch (_: Exception) {
                state.update { it.copy(shareStatus = "Couldn’t reload the saved link. Retry or revoke it.") }
            }
        }
    }

    fun revokeShare() {
        if (state.value.loading) return
        val pending = share?.copy(revoking = true, link = null) ?: return
        runOperation("Couldn’t mark the link for revocation. Try again.") {
            withContext(Dispatchers.IO) { shareStore.write(pending) }
            share = pending
            state.update { it.copy(loading = false) }
            showShare()
        }
    }

    suspend fun refreshShare() {
        val session = share ?: return
        val current = state.value
        if (current.loading) return
        if (session.revoking) {
            try {
                if (session.remote) remoteExchange.revoke(session)
                else withContext(Dispatchers.IO) { exchange.revoke(session) }
                if (share == session && !state.value.loading) forgetShare("Link revoked.")
            } catch (_: SenderSignInRequired) {
                senderSubject = null
                if (share == session) state.update {
                    it.copy(senderSignedIn = false, shareStatus = "Sign in again to finish revoking the link.")
                }
            } catch (error: ExchangeFailure) {
                if (error.status == 401 && share == session) {
                    senderSubject = null
                    state.update { it.copy(senderSignedIn = false, shareStatus = "Sign in again to finish revoking the link.") }
                }
            } catch (_: IOException) {
                // Keep the sender capability on disk so revocation is retryable after reconnecting.
            }
            return
        }
        if (!session.remote && session.link == null && System.currentTimeMillis() >= session.expiresAt) {
            revokeShare()
            return
        }
        if (session.link == null || session.operation != null || current.page != Page.Select ||
            current.referenceId != session.referenceId || current.reference == null) return
        val response = try {
            if (session.remote) remoteExchange.point(session, current.reference)
            else withContext(Dispatchers.IO) { exchange.point(session, current.reference) }
        } catch (_: SenderSignInRequired) {
            senderSubject = null
            if (share == session) state.update {
                it.copy(senderSignedIn = false, shareStatus = "Sign in again to check for a point.")
            }
            return
        } catch (error: ExchangeFailure) {
            if (share == session && !state.value.loading && (error.status == 410 || error.status == 404)) {
                forgetShare(when (error.reason) {
                    "expired" -> "Link expired."
                    "revoked" -> "Link revoked."
                    else -> "Link unavailable."
                })
            }
            if (share == session && error.status == 401) {
                senderSubject = null
                state.update { it.copy(senderSignedIn = false, shareStatus = "Sender access unavailable. Sign in again.") }
            }
            return
        } catch (_: javax.net.ssl.SSLException) {
            if (share == session) state.update { it.copy(shareStatus = "The staging certificate couldn’t be verified.") }
            return
        } catch (_: IOException) {
            if (share == session && !state.value.loading) state.update { it.copy(shareStatus = "Waiting for the private service…") }
            return
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            if (share == session) state.update { it.copy(shareStatus = "Point didn’t match this photo.") }
            return
        }
        if (share != session || state.value.loading || state.value.referenceId != session.referenceId ||
            state.value.page != Page.Select) return
        if (response == null) {
            showShare()
            return
        }
        val (operation, point) = response
        runOperation("Couldn’t apply the received point. Checking again…") {
            val issue = quality(current.reference, point)
            val completed = session.copy(operation = operation)
            withContext(Dispatchers.IO) {
                store.write(SavedReference(session.referenceId, current.reference, point.takeIf { issue == null }))
                shareStore.write(completed.copy(link = if (completed.remote) null else completed.link))
            }
            share = completed.copy(link = if (completed.remote) null else completed.link)
            state.update { it.copy(selection = point.takeIf { issue == null }, loading = false, error = issue?.message()) }
            showShare()
        }
    }

    private fun forgetShare(message: String) = runOperation("Couldn’t update the saved link. Retrying…") {
        withContext(Dispatchers.IO) { shareStore.write(null) }
        share = null
        showShare()
        state.update { it.copy(loading = false, shareStatus = message) }
    }

    private fun showShare() {
        val session = share
        state.update {
            it.copy(
                shareLink = session?.link,
                shareOpen = session != null && !session.revoking,
                sharePendingDeletion = session?.revoking == true,
                shareRemote = session?.remote == true,
                shareExpiresAt = session?.takeIf { it.link != null }?.expiresAt,
                senderSignedIn = senderSubject != null,
                pointReceived = session?.operation != null && it.selection != null,
                pointSubmitted = session?.operation != null,
                shareStatus = when {
                    session == null -> null
                    session.revoking -> "Link revocation pending."
                    session.operation != null -> if (it.selection == null) "Choose a different point with a new link." else "Point received."
                    session.link == null -> "Link setup interrupted."
                    else -> "Waiting for a point…"
                },
            )
        }
    }

    private suspend fun quality(bitmap: Bitmap, point: UnitPoint) = withContext(Dispatchers.Default) {
        check(OpenCVLoader.initLocal())
        assessReference(bitmap, point)
    }

    private suspend fun save(bitmap: Bitmap) {
        val reference = SavedReference(UUID.randomUUID(), bitmap)
        withContext(Dispatchers.IO) { store.write(reference) }
        state.value = reference.toWorkspace()
        showShare()
    }

    private fun SavedReference.toWorkspace() = Workspace(Page.Select, bitmap, selection, referenceId = id)

    private fun runOperation(message: String, operation: suspend () -> Unit): Job {
        state.update { it.copy(loading = true, error = null) }
        return viewModelScope.launch {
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
    return orientReference(bitmap, region, rotation, flipHorizontally)
}

internal fun orientReference(bitmap: Bitmap, crop: Rect, rotation: Int, flip: Boolean = false): Bitmap {
    val matrix = Matrix().apply {
        if (flip) setScale(-1f, 1f)
        postRotate(rotation.toFloat())
    }
    return try {
        Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width(), crop.height(), matrix, true)
            .also { if (it !== bitmap) bitmap.recycle() }
    } catch (error: Exception) {
        bitmap.recycle()
        throw error
    }
}
