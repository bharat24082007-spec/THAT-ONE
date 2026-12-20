package com.thatone.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.thatone.vision.TrackingState
import com.thatone.vision.UnitPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val model: ReferenceModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            MaterialTheme(colorScheme = ThatOneColors) {
                WorkspaceScreen(model)
            }
        }
    }

    @Composable
    private fun WorkspaceScreen(model: ReferenceModel) {
        val workspace by model.workspace.collectAsStateWithLifecycle()
        var pendingCamera by rememberSaveable { mutableStateOf<Page?>(null) }
        var permissionDenied by rememberSaveable { mutableStateOf(false) }
        var confirmDelete by rememberSaveable { mutableStateOf(false) }
        var confirmShare by remember { mutableStateOf(false) }
        var linkCopied by remember(workspace.shareLink) { mutableStateOf(false) }
        val loopbackEnabled = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        val remoteEnabled = SenderAuth.configured
        val sharingEnabled = loopbackEnabled || remoteEnabled
        var localShare by remember { mutableStateOf(!remoteEnabled) }
        val authLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == RESULT_OK) it.data?.let(model::finishSignIn)
        }
        val signIn: () -> Unit = {
            lifecycleScope.launch {
                try {
                    authLauncher.launch(model.signInIntent())
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    model.cameraError("Couldn’t open sender sign-in. Check the staging connection.")
                }
            }
        }
        if (sharingEnabled && (workspace.shareOpen || workspace.sharePendingDeletion)) {
            LaunchedEffect(model) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    while (true) {
                        model.refreshShare()
                        delay(if (workspace.shareRemote) 4000 else 1600)
                    }
                }
            }
        }
        if (confirmShare) {
            var setupKey by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { confirmShare = false },
                title = { Text("Share this photo?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Anyone with the link who can reach the staging service can view or copy this photo " +
                            "and send one point. The link expires in 10 minutes. You can revoke it at any time.")
                        if (localShare) {
                            OutlinedTextField(setupKey, { setupKey = it }, singleLine = true,
                                label = { Text("Private setup key") }, visualTransformation = PasswordVisualTransformation())
                        } else if (workspace.senderSignedIn) {
                            TextButton(onClick = model::signOut, enabled = !workspace.loading) { Text("Sign out on this phone") }
                        }
                        if (loopbackEnabled && remoteEnabled) {
                            TextButton(onClick = { localShare = !localShare }) {
                                Text(if (localShare) "Use HTTPS staging" else "Use USB development service")
                            }
                        }
                        if (!localShare && workspace.error != null) Text(checkNotNull(workspace.error))
                    }
                },
                confirmButton = { TextButton(onClick = {
                    if (!localShare && !workspace.senderSignedIn) signIn()
                    else {
                        confirmShare = false
                        if (localShare) model.shareReference(setupKey) else model.shareRemoteReference()
                    }
                }, enabled = !workspace.loading && (!localShare || setupKey.isNotBlank())) {
                    Text(if (!localShare && !workspace.senderSignedIn) "Sign in to share" else "Share photo")
                } },
                dismissButton = { TextButton(onClick = { confirmShare = false }) { Text("Cancel") } },
            )
        }
        if (confirmDelete) AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete saved photo?") },
            text = { Text("This clears the photo and point and revokes any private link when the service is reachable.") },
            confirmButton = { TextButton(onClick = {
                confirmDelete = false
                model.deleteReference()
            }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val destination = pendingCamera
            pendingCamera = null
            permissionDenied = !granted
            if (granted && destination != null) model.openCamera(destination)
        }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) model.import(uri)
        }
        val openCamera: (Page) -> Unit = { destination ->
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                permissionDenied = false
                model.openCamera(destination)
            } else {
                pendingCamera = destination
                permission.launch(Manifest.permission.CAMERA)
            }
        }

        BackHandler(workspace.page != Page.Home, onBack = model::back)
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp)) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 64.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Wordmark()
                    if (workspace.page == Page.Capture || workspace.page == Page.Locate) {
                        TextButton(onClick = {
                            permissionDenied = false
                            model.back()
                        }, enabled = !workspace.loading) { Text("Back") }
                    } else if (workspace.page == Page.Select || workspace.restoreFailed && !workspace.loading) {
                        TextButton(onClick = { confirmDelete = true }, enabled = !workspace.loading) {
                            Text("Delete photo")
                        }
                    }
                }

                if (permissionDenied) {
                    Text("Camera permission is needed to take a photo or locate a point.")
                    if (!shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
                        TextButton(onClick = {
                            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ("package:" + packageName).toUri()))
                        }) { Text("Open settings") }
                    }
                }

                if (workspace.page == Page.Home && workspace.shareStatus != null) {
                    Text(checkNotNull(workspace.shareStatus), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (workspace.shareRemote && !workspace.senderSignedIn && workspace.sharePendingDeletion && remoteEnabled) {
                        TextButton(onClick = signIn) { Text("Sign in") }
                    }
                }
                key(workspace.page) {
                    when (workspace.page) {
                        Page.Home -> Home(
                            workspace.loading,
                            workspace.restoreFailed,
                            workspace.error,
                            capture = { openCamera(Page.Capture) },
                            importPhoto = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        )
                        Page.Capture, Page.Locate -> {
                            val locate = workspace.page == Page.Locate
                            Text(
                                if (locate) "Find the point" else "Frame the scene",
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.padding(bottom = 12.dp),
                            )
                            LiveCamera(
                                reference = workspace.reference.takeIf { locate },
                                selected = workspace.selection.takeIf { locate },
                                error = workspace.error,
                                saving = workspace.loading,
                                onCaptured = model::captured,
                                onError = model::cameraError,
                                onRetry = { model.clearError() },
                                modifier = Modifier.weight(1f).fillMaxWidth()
                                    .padding(bottom = 16.dp).clip(RoundedCornerShape(22.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                            )
                        }
                        Page.Select -> {
                            Text(if (workspace.pointReceived) "Point received" else "Reference photo",
                                style = MaterialTheme.typography.headlineMedium)
                            Text(
                                when {
                                    workspace.pointReceived -> "Open the camera and aim at the original scene."
                                    workspace.shareOpen -> "The recipient can tap a detail in the photo."
                                    sharingEnabled -> "Share the photo or tap a detail yourself."
                                    else -> "Tap a detail in the photo."
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                            )
                            ReferencePhoto(checkNotNull(workspace.reference),
                                workspace.selection.takeUnless { workspace.shareOpen && !workspace.pointReceived },
                                model::select, Modifier.weight(1f))
                            if (!workspace.pointReceived || workspace.sharePendingDeletion) workspace.shareStatus?.let {
                                Text(it, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (workspace.shareRemote && !workspace.pointReceived) workspace.shareExpiresAt?.let {
                                val expiry = android.text.format.DateFormat.getTimeFormat(this@MainActivity).format(it)
                                Text("Link expires at $expiry", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            workspace.uploadProgress?.let { progress ->
                                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                                Text(if (progress >= 1f) "Waiting for the service…" else "Uploading photo…")
                                TextButton(onClick = model::cancelUpload) { Text("Cancel upload") }
                            }
                            if (workspace.error != null) CameraNotice(checkNotNull(workspace.error))
                            if (sharingEnabled) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!workspace.pointReceived || workspace.sharePendingDeletion &&
                                        workspace.shareRemote && !workspace.senderSignedIn) OutlinedButton(
                                        onClick = {
                                            val link = workspace.shareLink
                                            if (workspace.shareRemote && !workspace.senderSignedIn) signIn()
                                            else if (link != null && workspace.shareRemote) {
                                                val send = Intent(Intent.ACTION_SEND).apply {
                                                    type = "text/plain"
                                                    putExtra(Intent.EXTRA_TEXT, link)
                                                }
                                                startActivity(Intent.createChooser(send, "Share photo link"))
                                            } else if (link != null) {
                                                val clip = ClipData.newPlainText("THAT ONE link", link)
                                                clip.description.extras = android.os.PersistableBundle().apply {
                                                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                                                }
                                                getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                                                linkCopied = true
                                            } else if (workspace.shareOpen) {
                                                if (workspace.shareRemote) model.shareRemoteReference() else model.shareReference("")
                                            }
                                            else confirmShare = true
                                        },
                                        enabled = !workspace.loading && (!workspace.sharePendingDeletion ||
                                            workspace.shareRemote && !workspace.senderSignedIn && remoteEnabled),
                                        modifier = Modifier.weight(1f),
                                    ) { Text(if (workspace.shareRemote && !workspace.senderSignedIn) "Sign in"
                                    else if (workspace.shareLink != null) {
                                        if (workspace.shareRemote) "Share link" else if (linkCopied) "Link copied" else "Copy link"
                                    } else if (workspace.shareOpen) "Retry link" else "Share") }
                                    if (workspace.shareOpen) {
                                        TextButton(onClick = model::revokeShare, enabled = !workspace.loading) { Text("Revoke link") }
                                    }
                                }
                            }
                            Button(
                                onClick = { openCamera(Page.Locate) },
                                enabled = workspace.selection != null && !workspace.loading && workspace.error == null &&
                                    (!workspace.shareOpen || workspace.pointReceived),
                                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp).heightIn(min = 50.dp),
                            ) { Text("Find") }
                        }
                    }
                }
            }
        }
    }
}

private val ThatOneColors = darkColorScheme(
    primary = Color(0xFFDEF78A),
    onPrimary = Color(0xFF222B09),
    surface = Color(0xFF121510),
    onSurface = Color(0xFFF5F7EB),
    surfaceVariant = Color(0xFF21271A),
    onSurfaceVariant = Color(0xFFBBC4AC),
    outline = Color(0xFF818C73),
    error = Color(0xFFFFB7A9),
)

@Composable
private fun Wordmark() {
    val accent = MaterialTheme.colorScheme.primary
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Canvas(Modifier.size(22.dp)) { drawReticle(center, size.minDimension * 0.38f, accent) }
        Text("THAT ONE", fontSize = 15.sp, letterSpacing = 3.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Home(loading: Boolean, restoreFailed: Boolean, error: String?, capture: () -> Unit, importPhoto: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 16.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "Point from\nanywhere.",
            fontSize = 52.sp,
            lineHeight = 52.sp,
            letterSpacing = (-2).sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            "Choose a detail in a photo, then find it again through your camera.",
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
        )
        Canvas(
            Modifier.fillMaxWidth().height(186.dp).clip(RoundedCornerShape(22.dp))
                .background(colors.surfaceVariant),
        ) {
            val unit = 26.dp.toPx()
            for (x in 1..(size.width / unit).toInt()) {
                for (y in 1..(size.height / unit).toInt()) {
                    drawCircle(colors.onSurfaceVariant.copy(alpha = 0.25f), 1.dp.toPx(), Offset(x * unit, y * unit))
                }
            }
            drawCircle(colors.primary.copy(alpha = 0.14f), 60.dp.toPx(), style = Stroke(1.dp.toPx()))
            drawCircle(colors.primary.copy(alpha = 0.24f), 44.dp.toPx(), style = Stroke(1.dp.toPx()))
            drawReticle(center, 26.dp.toPx(), colors.primary)
        }
        Spacer(Modifier.height(2.dp))
        if (error != null) Text(error, color = colors.error)
        Button(capture, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !loading && !restoreFailed) {
            Text("Capture")
        }
        OutlinedButton(importPhoto, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !loading && !restoreFailed) {
            Text(if (loading) "Opening photo…" else "Import photo")
        }
    }
}

@Composable
private fun ReferencePhoto(bitmap: Bitmap, selection: UnitPoint?, select: (UnitPoint) -> Unit, modifier: Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    BoxWithConstraints(
        modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val aspect = bitmap.width.toFloat() / bitmap.height
        val width = minOf(maxWidth, maxHeight * aspect)
        val height = width / aspect
        Box(
            Modifier.size(width, height).testTag("reference-photo")
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction("Select center") { select(UnitPoint(0.5, 0.5)); true },
                    )
                }
                .pointerInput(bitmap) {
                    detectTapGestures { tap ->
                        if (size.width > 0 && size.height > 0) {
                            select(UnitPoint(tap.x.toDouble() / size.width, tap.y.toDouble() / size.height))
                        }
                    }
                },
        ) {
            Image(bitmap.asImageBitmap(), "Reference photo", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            if (selection != null) Canvas(Modifier.fillMaxSize()) {
                val position = Offset((selection.x * size.width).toFloat(), (selection.y * size.height).toFloat())
                drawReticle(position, 18.dp.toPx(), accent)
            }
        }
    }
}

internal fun DrawScope.drawReticle(point: Offset, radius: Float, color: Color) {
    drawCircle(Color.Black.copy(alpha = 0.8f), radius, point, style = Stroke(radius * 0.21f))
    drawCircle(color, radius, point, style = Stroke(radius * 0.095f))
    drawCircle(Color.Black.copy(alpha = 0.8f), radius * 0.22f, point)
    drawCircle(color, radius * 0.11f, point)
}

@Composable
internal fun TrackingBadge(state: TrackingState) {
    val colors = MaterialTheme.colorScheme
    val title = when (state) {
        TrackingState.Searching -> "Searching"
        TrackingState.Matched -> "Visual match found"
        TrackingState.Uncertain -> "Checking match"
        TrackingState.Ambiguous -> "Ambiguous match"
        TrackingState.Lost -> "Target lost"
    }
    val description = when (state) {
        TrackingState.Searching -> "Aim at the reference scene"
        TrackingState.Matched -> "Selected point located"
        TrackingState.Uncertain -> "Hold steady and include more detail"
        TrackingState.Ambiguous -> "Include more of the original surroundings"
        TrackingState.Lost -> "Return to the reference scene"
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.surface,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(title, color = if (state == TrackingState.Matched) colors.primary else colors.onSurface,
                fontWeight = FontWeight.Bold)
            Text(description, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun CameraNotice(message: String) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface) {
        Text(message, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error)
    }
}
