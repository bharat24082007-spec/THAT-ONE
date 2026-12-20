package com.thatone.app

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.view.Surface
import android.view.View
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.thatone.vision.FrameMatch
import com.thatone.vision.LIVE_MATCHER
import com.thatone.vision.Rejection
import com.thatone.vision.Relocator
import com.thatone.vision.TrackingDisplay
import com.thatone.vision.TrackingState
import com.thatone.vision.UnitPoint
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import org.opencv.android.OpenCVLoader

private const val VISION_LOG_TAG = "ThatOneVision"

@Composable
internal fun LiveCamera(
    reference: Bitmap?,
    selected: UnitPoint?,
    error: String?,
    saving: Boolean,
    onCaptured: (Bitmap) -> Unit,
    onError: (String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val onCurrentError by rememberUpdatedState(onError)
    val onCurrentCapture by rememberUpdatedState(onCaptured)
    val view = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    val tracking = reference != null && selected != null
    val cameraTracking = remember(reference, selected) { CameraTracking() }
    var assisted by rememberSaveable { mutableStateOf(false) }
    var display by remember(cameraTracking) { mutableStateOf(TrackingDisplay()) }
    var matcherError by remember(cameraTracking) { mutableStateOf<String?>(null) }
    var takePhoto by remember { mutableStateOf<(() -> Unit)?>(null) }
    val geometry = previewGeometry(view)

    fun comparePhoto(value: Boolean) {
        assisted = value
        display = cameraTracking.setAssisted(value)
    }
    BackHandler(tracking && assisted) { comparePhoto(false) }

    if (tracking && !assisted) LaunchedEffect(cameraTracking) {
        while (true) {
            delay(50)
            display = cameraTracking.current(SystemClock.elapsedRealtime())
        }
    }

    if (geometry != null) DisposableEffect(view, owner, reference, selected, geometry) {
        cameraTracking.setRunning(false)
        display = cameraTracking.setAssisted(assisted)
        matcherError = null
        takePhoto = null
        val active = AtomicBoolean(true)
        val generation = AtomicInteger()
        val main = ContextCompat.getMainExecutor(context)
        val worker = Executors.newSingleThreadExecutor()
        val future = ProcessCameraProvider.getInstance(context)
        val captureRequest = AtomicReference<Int?>(null)
        val analysis = if (tracking) CameraAnalyzer(
            checkNotNull(reference),
            checkNotNull(selected),
            cameraTracking,
            report = { result, frameGeometry, observedAt, frameTicket, analysisMs, conversionUs ->
                main.execute {
                    if (active.get() && cameraTracking.ticket == frameTicket &&
                        owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                    ) {
                        val mapped = if (result is FrameMatch.Accepted && frameGeometry != null) {
                            view.sensorToViewTransform?.let {
                                frameGeometry.toPreviewPoint(result.point, it, view.width, view.height)
                            }?.let(FrameMatch::Accepted) ?: FrameMatch.Rejected(Rejection.OutsideView)
                        } else result
                        val now = SystemClock.elapsedRealtime()
                        val next = cameraTracking.deliver(frameTicket, mapped, observedAt, now)
                            ?: return@execute
                        display = next
                        if (Log.isLoggable(VISION_LOG_TAG, Log.DEBUG)) {
                            val decision = (mapped as? FrameMatch.Rejected)?.reason?.name ?: "Accepted"
                            Log.d(VISION_LOG_TAG,
                                "$decision,${now - observedAt},${next.state},$analysisMs,${LIVE_MATCHER.name},$conversionUs")
                        }
                    }
                }
            },
            onError = { message -> main.execute {
                if (active.get()) {
                    display = cameraTracking.setRunning(false)
                    matcherError = message
                }
            } },
        ) else null
        var provider: ProcessCameraProvider? = null
        var useCases: Array<UseCase> = emptyArray()
        var boundAnalysis: ImageAnalysis? = null
        var camera: Camera? = null
        val observer = Observer<androidx.camera.core.CameraState> { state ->
            if (active.get() && state.error != null) {
                generation.incrementAndGet()
                display = cameraTracking.setRunning(false)
                onCurrentError("Camera interrupted. Go back and reopen the camera.")
            }
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> display = cameraTracking.setRunning(matcherError == null)
                Lifecycle.Event.ON_STOP -> {
                    generation.incrementAndGet()
                    display = cameraTracking.setRunning(false)
                }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(lifecycleObserver)

        future.addListener({
            if (active.get()) {
                try {
                    val cameraProvider = future.get()
                    provider = cameraProvider
                    val viewport = checkNotNull(view.viewPort)
                    val rotation = geometry.rotation
                    val preview = Preview.Builder().setTargetRotation(rotation).build()
                    preview.surfaceProvider = view.surfaceProvider
                    // Capture and relocation use the same stream size, sensor crop and rotation.
                    val secondary = ImageAnalysis.Builder()
                        .setTargetRotation(rotation)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
                            ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER),
                        ).build())
                        .build()
                    boundAnalysis = secondary
                    if (analysis != null) secondary.setAnalyzer(worker, analysis)
                    else {
                        fun capture() {
                            takePhoto = null
                            captureRequest.set(generation.get())
                        }
                        secondary.setAnalyzer(worker) { image ->
                            val requested = captureRequest.getAndSet(null)
                            if (requested == null || !active.get()) {
                                image.close()
                            } else {
                                val outcome = runCatching { image.use(::decodeCapture) }
                                main.execute {
                                    if (!active.get()) outcome.getOrNull()?.recycle()
                                    else {
                                        takePhoto = ::capture
                                        if (generation.get() != requested) {
                                            outcome.getOrNull()?.recycle()
                                            onCurrentError("Capture interrupted. Try taking it again.")
                                        } else {
                                            outcome.fold(onCurrentCapture) { onCurrentError("Couldn’t take the photo. Try again.") }
                                        }
                                    }
                                }
                            }
                        }
                        takePhoto = ::capture
                    }
                    useCases = arrayOf(preview, secondary)
                    val group = UseCaseGroup.Builder().setViewPort(viewport)
                        .addUseCase(preview).addUseCase(secondary).build()
                    check(cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA))
                    val boundCamera = cameraProvider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, group)
                    camera = boundCamera
                    boundCamera.cameraInfo.cameraState.observe(owner, observer)
                } catch (_: Exception) {
                    if (active.get()) onCurrentError("Back camera unavailable. Go back to select or import a photo.")
                }
            }
        }, main)

        onDispose {
            active.set(false)
            cameraTracking.setRunning(false)
            owner.lifecycle.removeObserver(lifecycleObserver)
            camera?.cameraInfo?.cameraState?.removeObserver(observer)
            boundAnalysis?.clearAnalyzer()
            provider?.unbind(*useCases)
            if (analysis != null) worker.execute(analysis::close)
            worker.shutdown()
        }
    }

    BoxWithConstraints(modifier) {
        val wide = maxWidth >= 580.dp
        val point = display.point?.takeIf { !assisted && error == null && matcherError == null }
        val preview: @Composable (Modifier) -> Unit = { bounds ->
            Box(bounds.clip(RoundedCornerShape(17.dp)).background(PhotoMat)) {
                AndroidView({ view }, Modifier.fillMaxSize().semantics { contentDescription = "Live camera preview" })
                if (point != null) {
                    Canvas(Modifier.fillMaxSize()) {
                        val center = Offset((point.x * size.width).toFloat(), (point.y * size.height).toFloat())
                        drawReticle(center, 22.dp.toPx(), MarkerColor)
                    }
                }
            }
        }
        val controls: @Composable (Modifier) -> Unit = { bounds ->
            Column(bounds.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (tracking && assisted) {
                    AssistedRecovery(checkNotNull(reference), checkNotNull(selected), { comparePhoto(false) },
                        cameraError = error, compact = true)
                } else if (tracking) {
                    ScreenHeading("Find the point", "")
                    val failure = error ?: matcherError
                    if (failure == null) TrackingBadge(display.state) else StatusCard(failure, error = true)
                    if (display.state != TrackingState.Matched || failure != null) {
                        OutlinedButton(onClick = { comparePhoto(true) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text("Compare photo")
                        }
                    }
                } else {
                    ScreenHeading("Frame the scene", "")
                    if (error != null) StatusCard(error, error = true)
                    ActionButton(
                        if (saving) "Saving photo…" else "Take photo",
                        { onRetry(); takePhoto?.invoke() },
                        Modifier.fillMaxWidth(),
                        enabled = takePhoto != null && !saving,
                    )
                }
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                preview(Modifier.weight(1.6f).fillMaxHeight())
                controls(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            val controlsHeight = (maxHeight * .38f).coerceAtMost(266.dp)
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                preview(Modifier.weight(1f).fillMaxWidth())
                controls(Modifier.fillMaxWidth().height(controlsHeight))
            }
        }
    }
}

private data class PreviewGeometry(val width: Int, val height: Int, val rotation: Int)

@Composable
private fun previewGeometry(view: PreviewView): PreviewGeometry? {
    var geometry by remember(view) { mutableStateOf<PreviewGeometry?>(null) }
    DisposableEffect(view) {
        fun update() {
            geometry = if (view.width > 0 && view.height > 0) {
                PreviewGeometry(view.width, view.height, view.display?.rotation ?: Surface.ROTATION_0)
            } else null
        }

        val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> update() }
        val displays = view.context.getSystemService(DisplayManager::class.java)
        val displayListener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (view.display?.displayId == displayId) update()
            }
        }
        view.addOnLayoutChangeListener(layoutListener)
        displays.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
        update()
        onDispose {
            view.removeOnLayoutChangeListener(layoutListener)
            displays.unregisterDisplayListener(displayListener)
        }
    }
    return geometry
}

private fun decodeCapture(image: ImageProxy): Bitmap {
    val bitmap = image.toBitmap()
    if (bitmap.width != image.width || bitmap.height != image.height) {
        bitmap.recycle()
        error("Capture dimensions did not match the analysis buffer")
    }
    val upright = orientReference(bitmap, image.cropRect, image.imageInfo.rotationDegrees)
    val longer = maxOf(upright.width, upright.height)
    if (longer <= 1440) return upright
    return try {
        Bitmap.createScaledBitmap(upright, maxOf(1, upright.width * 1440 / longer),
            maxOf(1, upright.height * 1440 / longer), true)
    } finally {
        upright.recycle()
    }
}

private class CameraAnalyzer(
    private val bitmap: Bitmap,
    private val selected: UnitPoint,
    private val tracking: CameraTracking,
    private val report: (FrameMatch, FrameGeometry?, Long, Long, Long, Long) -> Unit,
    private val onError: (String) -> Unit,
) : ImageAnalysis.Analyzer, AutoCloseable {
    private var engine: Relocator? = null
    private var lastAt: Long? = null
    private var previousTicket: Long? = null
    private var failed = false
    private val frame = lazy(::CameraFrame)

    override fun analyze(image: ImageProxy) {
        val observedAt = SystemClock.elapsedRealtime()
        try {
            val ticket = tracking.ticket ?: return
            if (failed || previousTicket == ticket && lastAt?.let { observedAt - it < 75 } == true) return
            val relocator = engine ?: prepare() ?: return
            if (ticket != previousTicket || lastAt?.let { observedAt - it > 250 } == true) {
                relocator.resetTracking()
            }
            previousTicket = ticket
            val startedAt = SystemClock.elapsedRealtime()
            lastAt = startedAt
            val rotation = image.imageInfo.rotationDegrees
            val conversionStart = System.nanoTime()
            val plane = image.planes.first()
            val gray = frame.value.gray(plane.buffer, plane.rowStride, plane.pixelStride, image.cropRect, rotation)
            val conversionUs = (System.nanoTime() - conversionStart) / 1000
            val outcome = relocator.match(gray)
            val geometry = if (outcome is FrameMatch.Accepted) FrameGeometry(
                rotation, Rect(image.cropRect), Matrix(image.imageInfo.sensorToBufferTransformMatrix),
            ) else null
            report(outcome, geometry, observedAt, ticket, SystemClock.elapsedRealtime() - startedAt, conversionUs)
        } catch (_: Exception) {
            fail("Live matching stopped. Go back and try again.")
        } catch (_: LinkageError) {
            fail("OpenCV couldn’t start on this device.")
        } finally {
            image.close()
        }
    }

    private fun prepare(): Relocator? {
        if (!OpenCVLoader.initLocal()) {
            fail("OpenCV couldn’t start on this device.")
            return null
        }
        val relocator = Relocator(LIVE_MATCHER)
        engine = relocator
        if (!relocator.prepare(bitmap, selected)) {
            fail("Choose a point with more visible detail, away from the photo’s edge.")
            return null
        }
        return relocator
    }

    private fun fail(message: String) {
        failed = true
        onError(message)
    }

    override fun close() {
        engine?.close()
        if (frame.isInitialized()) frame.value.close()
    }

}
