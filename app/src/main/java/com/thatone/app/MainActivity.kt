package com.thatone.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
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
import androidx.compose.foundation.focusable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.onClick
import kotlin.math.roundToInt
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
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
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        setContent {
            ThatOneTheme {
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
        var confirmShare by rememberSaveable { mutableStateOf(false) }
        var linkCopied by remember(workspace.shareLink) { mutableStateOf(false) }
        val loopbackEnabled = BuildConfig.REHEARSAL
        val remoteEnabled = SenderAuth.configured
        val sharingEnabled = loopbackEnabled || remoteEnabled
        var localShare by rememberSaveable { mutableStateOf(!remoteEnabled) }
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
                    model.cameraError("Couldn’t open sender sign-in. Check your connection and try again.")
                }
            }
        }
        if (sharingEnabled && (workspace.shareOpen || workspace.sharePendingDeletion)) {
            LaunchedEffect(model, workspace.shareRemote) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    while (true) {
                        model.refreshShare()
                        delay(if (workspace.shareRemote) 4000 else 1600)
                    }
                }
            }
        }
        if (confirmDelete) AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete saved photo?") },
            text = { Text("This removes the saved photo and point. Any shared link will be turned off when the service can be reached.") },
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

        BackHandler(confirmShare || workspace.page == Page.Capture || workspace.page == Page.Locate) {
            if (confirmShare) {
                confirmShare = false
                model.clearError()
            } else model.back()
        }
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 1000.dp).fillMaxSize().padding(horizontal = 20.dp)) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 60.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Wordmark()
                        if (confirmShare) {
                            TextButton(onClick = { confirmShare = false; model.clearError() }) { Text("Back") }
                        } else if (workspace.page == Page.Capture || workspace.page == Page.Locate) {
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

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = .24f))
                    val notices: @Composable () -> Unit = {
                        if (permissionDenied) {
                            StatusCard("Allow camera access to take a photo or find a point.", error = true)
                            if (!shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
                                TextButton(onClick = {
                                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ("package:" + packageName).toUri()))
                                }) { Text("Open settings") }
                            }
                        }

                        if (workspace.page == Page.Home && workspace.shareStatus != null) {
                            StatusCard(checkNotNull(workspace.shareStatus))
                            if (workspace.shareRemote && !workspace.senderSignedIn && workspace.sharePendingDeletion && remoteEnabled) {
                                TextButton(onClick = signIn) { Text("Sign in") }
                            }
                        }
                    }
                    key(workspace.page) {
                        when (workspace.page) {
                            Page.Home -> Home(
                                workspace.loading,
                                workspace.restoreFailed,
                                workspace.error,
                                notices,
                                capture = { openCamera(Page.Capture) },
                                importPhoto = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            )
                            Page.Capture, Page.Locate -> {
                                val locate = workspace.page == Page.Locate
                                LiveCamera(
                                    reference = workspace.reference.takeIf { locate },
                                    selected = workspace.selection.takeIf { locate },
                                    error = workspace.error,
                                    saving = workspace.loading,
                                    onCaptured = model::captured,
                                    onError = model::cameraError,
                                    onRetry = { model.clearError() },
                                    modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp),
                                )
                            }
                            Page.Select -> {
                                val bitmap = checkNotNull(workspace.reference)
                                if (confirmShare) {
                                    PhotoLayout("Share this photo?",
                                        "Anyone with the link who can reach the service can view or copy this photo and send one point.",
                                        bitmap) {
                                        var setupKey by remember { mutableStateOf("") }
                                        StatusCard("The link expires after 10 minutes. You can turn it off sooner.")
                                        if (localShare) {
                                            OutlinedTextField(setupKey, { setupKey = it }, singleLine = true,
                                                label = { Text("Private setup key") }, visualTransformation = PasswordVisualTransformation(),
                                                modifier = Modifier.fillMaxWidth())
                                        } else if (workspace.senderSignedIn) {
                                            TextButton(onClick = model::signOut, enabled = !workspace.loading) { Text("Sign out") }
                                        } else {
                                            Text("Sign in to share. The person opening the link can choose a point without an account.")
                                        }
                                        if (loopbackEnabled && remoteEnabled) {
                                            TextButton(onClick = { localShare = !localShare }) {
                                                Text(if (localShare) "Use HTTPS rehearsal" else "Use USB rehearsal")
                                            }
                                        }
                                        workspace.error?.let { StatusCard(it, error = true) }
                                        ActionButton(
                                            if (!localShare && !workspace.senderSignedIn) "Sign in to share" else "Share photo",
                                            {
                                                if (!localShare && !workspace.senderSignedIn) signIn()
                                                else {
                                                    confirmShare = false
                                                    if (localShare) model.shareReference(setupKey) else model.shareRemoteReference()
                                                }
                                            },
                                            Modifier.fillMaxWidth(),
                                            !workspace.loading && (!localShare || setupKey.isNotBlank()),
                                        )
                                    }
                                } else {
                                    val waiting = workspace.shareOpen && !workspace.pointSubmitted
                                    val title = when {
                                        workspace.pointReceived -> "Point received"
                                        workspace.pointSubmitted -> "Try a different point"
                                        waiting && workspace.shareLink == null -> "Creating your link"
                                        waiting -> "Waiting for a point"
                                        workspace.selection != null -> "Point selected"
                                        else -> "Choose a detail"
                                    }
                                    val description = when {
                                        workspace.pointReceived || workspace.selection != null && !workspace.shareOpen ->
                                            "Aim the camera at the original scene to find this point."
                                        workspace.pointSubmitted -> "Turn off this link to choose a new detail or share again."
                                        waiting && workspace.shareLink == null -> "You can share the photo when the link is ready."
                                        waiting -> "Send the link so someone can tap a detail in this photo."
                                        sharingEnabled -> "Share this photo or tap a distinctive detail yourself."
                                        else -> "Tap a distinctive detail in the photo, then find it with your camera."
                                    }
                                    PhotoLayout(title, description, bitmap,
                                        workspace.selection.takeUnless { workspace.shareOpen && !workspace.pointReceived },
                                        if (!workspace.shareOpen) model::select else null) {
                                        notices()
                                        workspace.shareStatus?.takeIf {
                                            it != "Waiting for a point…" && it != "Point received."
                                        }?.let { StatusCard(it) }
                                        if (waiting) workspace.shareExpiresAt?.let {
                                            val expiry = android.text.format.DateFormat.getTimeFormat(this@MainActivity).format(it)
                                            Text("Link expires at $expiry", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        workspace.uploadProgress?.let { progress ->
                                            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                                            Text(if (progress >= 1f) "Creating link…" else "Uploading photo…")
                                            TextButton(onClick = model::cancelUpload) { Text("Cancel upload") }
                                        }
                                        workspace.error?.let { StatusCard(it, error = true) }
                                        val canFind = workspace.selection != null && !workspace.loading && workspace.error == null &&
                                            (!workspace.shareOpen || workspace.pointReceived)
                                        if (canFind) {
                                            ActionButton("Find point", { openCamera(Page.Locate) }, Modifier.fillMaxWidth())
                                        }
                                        val needsSignIn = workspace.shareRemote && !workspace.senderSignedIn
                                        if (sharingEnabled && (!workspace.pointSubmitted || workspace.sharePendingDeletion) &&
                                            (!workspace.sharePendingDeletion || needsSignIn) && workspace.uploadProgress == null) {
                                            val link = workspace.shareLink
                                            val label = when {
                                                needsSignIn -> "Sign in"
                                                link != null && workspace.shareRemote -> "Share link"
                                                link != null && linkCopied -> "Link copied"
                                                link != null -> "Copy link"
                                                workspace.shareOpen -> "Retry link"
                                                else -> "Share photo"
                                            }
                                            val shareAction: () -> Unit = {
                                                when {
                                                    needsSignIn -> signIn()
                                                    link != null && workspace.shareRemote -> {
                                                        val send = Intent(Intent.ACTION_SEND).apply {
                                                            type = "text/plain"
                                                            putExtra(Intent.EXTRA_TEXT, link)
                                                        }
                                                        startActivity(Intent.createChooser(send, "Share photo link"))
                                                    }
                                                    link != null -> {
                                                        val clip = ClipData.newPlainText("THAT ONE link", link)
                                                        clip.description.extras = android.os.PersistableBundle().apply {
                                                            putBoolean("android.content.extra.IS_SENSITIVE", true)
                                                        }
                                                        getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                                                        linkCopied = true
                                                    }
                                                    workspace.shareOpen -> {
                                                        if (workspace.shareRemote) model.shareRemoteReference() else model.shareReference("")
                                                    }
                                                    else -> {
                                                        model.clearError()
                                                        confirmShare = true
                                                    }
                                                }
                                            }
                                            if (canFind) {
                                                OutlinedButton(shareAction, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                                    enabled = !workspace.loading) { Text(label) }
                                            } else {
                                                ActionButton(label, shareAction, Modifier.fillMaxWidth(), enabled = !workspace.loading)
                                            }
                                        }
                                        if (workspace.shareOpen && workspace.uploadProgress == null) {
                                            TextButton(onClick = model::revokeShare, enabled = !workspace.loading,
                                                modifier = Modifier.heightIn(min = 48.dp)) { Text("Turn off link") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Home(
    loading: Boolean, restoreFailed: Boolean, error: String?, notices: @Composable () -> Unit,
    capture: () -> Unit, importPhoto: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 580.dp
        val imageHeight = if (wide) (maxHeight - 40.dp).coerceIn(150.dp, 420.dp)
            else (maxHeight * .41f).coerceIn(150.dp, 320.dp)
        val heading: @Composable () -> Unit = {
            ScreenHeading("Show me exactly where.",
                "Take a photo, share it for someone to point, then find that spot with your camera.", hero = true)
        }
        val photograph: @Composable (Modifier) -> Unit = {
            Image(painterResource(R.drawable.onboarding_photo), null,
                it.height(imageHeight).clip(RoundedCornerShape(19.dp)), contentScale = ContentScale.Crop)
        }
        val actions: @Composable () -> Unit = {
            notices()
            error?.let { StatusCard(it, error = true) }
            ActionButton("Take a photo", capture, Modifier.fillMaxWidth(), !loading && !restoreFailed)
            OutlinedButton(importPhoto, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !loading && !restoreFailed) {
                Text(if (loading) "Opening photo…" else "Choose a photo")
            }
        }
        val scroll = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 22.dp)
        if (wide) {
            Row(scroll, horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    heading()
                    actions()
                }
                photograph(Modifier.weight(1.1f))
            }
        } else {
            Column(scroll, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                heading()
                photograph(Modifier.fillMaxWidth())
                actions()
            }
        }
    }
}

@Composable
private fun PhotoLayout(
    title: String, description: String, bitmap: Bitmap, selection: UnitPoint? = null,
    select: ((UnitPoint) -> Unit)? = null, actions: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 580.dp) {
            Row(Modifier.fillMaxSize().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                ReferencePhoto(bitmap, selection, select, Modifier.weight(1.25f).fillMaxSize())
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ScreenHeading(title, description)
                    actions()
                }
            }
        } else {
            val photoHeight = (maxHeight * .43f).coerceIn(144.dp, 430.dp)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ScreenHeading(title, description)
                ReferencePhoto(bitmap, selection, select, Modifier.fillMaxWidth().height(photoHeight))
                actions()
            }
        }
    }
}

@Composable
private fun ReferencePhoto(bitmap: Bitmap, selection: UnitPoint?, select: ((UnitPoint) -> Unit)?, modifier: Modifier) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    BoxWithConstraints(modifier.clip(RoundedCornerShape(17.dp)).background(PhotoMat),
        contentAlignment = Alignment.Center) {
        val aspect = bitmap.width.toFloat() / bitmap.height
        val width = minOf(maxWidth, maxHeight * aspect)
        val height = width / aspect
        val center = UnitPoint(.5, .5)
        var attempted by remember(bitmap, selection) { mutableStateOf<UnitPoint?>(null) }
        val choose = { point: UnitPoint ->
            attempted = point
            checkNotNull(select)(point)
            true
        }
        val move = { dx: Double, dy: Double ->
            val origin = attempted ?: selection ?: center
            choose(UnitPoint((origin.x + dx).coerceIn(0.0, 1.0), (origin.y + dy).coerceIn(0.0, 1.0)))
        }
        val input = if (select == null) Modifier else Modifier
            .onKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (it.key) {
                    Key.Enter, Key.DirectionCenter, Key.Spacebar -> choose(attempted ?: selection ?: center)
                    Key.DirectionLeft -> move(-.04, 0.0)
                    Key.DirectionRight -> move(.04, 0.0)
                    Key.DirectionUp -> move(0.0, -.04)
                    Key.DirectionDown -> move(0.0, .04)
                    else -> false
                }
            }
            .focusable()
            .pointerInput(bitmap, select) {
                detectTapGestures { tap ->
                    if (size.width > 0 && size.height > 0) {
                        choose(UnitPoint(tap.x.toDouble() / size.width, tap.y.toDouble() / size.height))
                    }
                }
            }
        Box(Modifier.size(width, height).testTag("reference-photo").then(input).semantics {
            contentDescription = if (select != null) "Reference photo. Choose a point." else "Reference photo"
            val described = attempted.takeIf { select != null } ?: selection
            described?.let {
                val x = (it.x * 100).roundToInt()
                val y = (it.y * 100).roundToInt()
                val label = if (it != selection) "Attempted point" else "Point"
                stateDescription = "$label $x percent from left, $y percent from top"
            }
            if (select != null) {
                onClick("Select center") { choose(center) }
                customActions = listOf(
                    CustomAccessibilityAction("Move point left") { move(-.04, 0.0) },
                    CustomAccessibilityAction("Move point right") { move(.04, 0.0) },
                    CustomAccessibilityAction("Move point up") { move(0.0, -.04) },
                    CustomAccessibilityAction("Move point down") { move(0.0, .04) },
                )
            }
        }) {
            Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            if (selection != null) Canvas(Modifier.fillMaxSize()) {
                val position = Offset((selection.x * size.width).toFloat(), (selection.y * size.height).toFloat())
                drawReticle(position, 17.dp.toPx(), MarkerColor)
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
        TrackingState.Searching -> "Looking for the point"
        TrackingState.Matched -> "Point found"
        TrackingState.Uncertain -> "Hold steady"
        TrackingState.Ambiguous -> "Show more of the scene"
        TrackingState.Lost -> "Point out of view"
    }
    val description = when (state) {
        TrackingState.Searching -> "Aim at the scene in your photo."
        TrackingState.Matched -> "The ring marks the selected detail."
        TrackingState.Uncertain -> "Keep nearby details in view."
        TrackingState.Ambiguous -> "Back up to include the original surroundings."
        TrackingState.Lost -> "Aim back at the scene in your photo."
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (state == TrackingState.Matched) colors.primaryContainer else colors.surfaceVariant,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(title, color = if (state == TrackingState.Matched) colors.onPrimaryContainer else colors.onSurface,
                fontWeight = FontWeight.Bold)
            Text(description, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}
