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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import com.thatone.vision.TrackingGate
import com.thatone.vision.UnitPoint
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import org.opencv.android.OpenCVLoader
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat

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
    var display by remember { mutableStateOf(TrackingDisplay()) }
    var takePhoto by remember { mutableStateOf<(() -> Unit)?>(null) }
    var gate by remember { mutableStateOf(TrackingGate()) }
    val geometry = previewGeometry(view)

    LaunchedEffect(view) {
        while (true) {
            delay(50)
            display = gate.current(SystemClock.elapsedRealtime())
        }
    }

    if (geometry != null) DisposableEffect(view, owner, reference, selected, geometry) {
        gate = TrackingGate()
        display = TrackingDisplay()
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
            generation,
            report = { result, frameGeometry, observedAt, frameGeneration, analysisMs ->
                main.execute {
                    if (active.get() && generation.get() == frameGeneration &&
                        owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                    ) {
                        val mapped = if (result is FrameMatch.Accepted && frameGeometry != null) {
                            view.sensorToViewTransform?.let {
                                frameGeometry.toPreviewPoint(result.point, it, view.width, view.height)
                            }?.let(FrameMatch::Accepted) ?: FrameMatch.Rejected(Rejection.OutsideView)
                        } else result
                        val now = SystemClock.elapsedRealtime()
                        display = gate.update(mapped, observedAt, now)
                        if (Log.isLoggable(VISION_LOG_TAG, Log.DEBUG)) {
                            val decision = (mapped as? FrameMatch.Rejected)?.reason?.name ?: "Accepted"
                            Log.d(VISION_LOG_TAG, "$decision,${now - observedAt},${display.state},$analysisMs,${LIVE_MATCHER.name}")
                        }
                    }
                }
            },
            onError = { message -> main.execute {
                if (active.get()) {
                    gate = TrackingGate()
                    display = TrackingDisplay()
                    onCurrentError(message)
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
                gate = TrackingGate()
                display = TrackingDisplay()
                onCurrentError("Camera interrupted. Go back and reopen the camera.")
            }
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                generation.incrementAndGet()
                gate = TrackingGate()
                display = TrackingDisplay()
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
            owner.lifecycle.removeObserver(lifecycleObserver)
            camera?.cameraInfo?.cameraState?.removeObserver(observer)
            boundAnalysis?.clearAnalyzer()
            provider?.unbind(*useCases)
            if (analysis != null) worker.execute(analysis::close)
            worker.shutdown()
        }
    }

    Box(modifier) {
        AndroidView({ view }, Modifier.fillMaxSize())
        val point = display.point?.takeIf { error == null }
        if (point != null) {
            val markerColor = MaterialTheme.colorScheme.primary
            Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Selected point marker" }) {
                val center = Offset((point.x * size.width).toFloat(), (point.y * size.height).toFloat())
                drawReticle(center, 22.dp.toPx(), markerColor)
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (tracking && error == null) TrackingBadge(display.state)
            if (error != null) CameraNotice(error)
            if (!tracking) Button(
                onClick = {
                    onRetry()
                    takePhoto?.invoke()
                },
                enabled = takePhoto != null && !saving,
            ) { Text(if (saving) "Saving photo…" else "Take photo") }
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
    private val generation: AtomicInteger,
    private val report: (FrameMatch, FrameGeometry?, Long, Int, Long) -> Unit,
    private val onError: (String) -> Unit,
) : ImageAnalysis.Analyzer, AutoCloseable {
    private var engine: Relocator? = null
    private var lastAt: Long? = null
    private var previousGeneration: Int? = null
    private var failed = false
    private var pixels = ByteArray(0)

    override fun analyze(image: ImageProxy) {
        val observedAt = SystemClock.elapsedRealtime()
        val frameGeneration = generation.get()
        try {
            if (failed || lastAt?.let { observedAt - it < 75 } == true) return
            val relocator = engine ?: prepare() ?: return
            if (frameGeneration != previousGeneration || lastAt?.let { observedAt - it > 250 } == true) {
                relocator.resetTracking()
            }
            previousGeneration = frameGeneration
            val startedAt = SystemClock.elapsedRealtime()
            lastAt = startedAt
            val rotation = image.imageInfo.rotationDegrees
            val size = image.cropRect.width() * image.cropRect.height() * 4
            if (pixels.size != size) pixels = ByteArray(size)
            val outcome = matchFrame(relocator, image, rotation, pixels)
            val geometry = if (outcome is FrameMatch.Accepted) FrameGeometry(
                rotation, Rect(image.cropRect), Matrix(image.imageInfo.sensorToBufferTransformMatrix),
            ) else null
            report(outcome, geometry, observedAt, frameGeneration, SystemClock.elapsedRealtime() - startedAt)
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
    }

}

private fun matchFrame(relocator: Relocator, image: ImageProxy, rotation: Int, bytes: ByteArray): FrameMatch {
    val plane = image.planes.first()
    val buffer = plane.buffer.duplicate()
    val start = buffer.position()
    val crop = image.cropRect
    val width = crop.width()
    val height = crop.height()
    require(plane.pixelStride == 4)
    for (row in 0 until height) {
        buffer.position(start + (crop.top + row) * plane.rowStride + crop.left * 4)
        buffer.get(bytes, row * width * 4, width * 4)
    }
    val rgba = Mat(height, width, CvType.CV_8UC4)
    val raw = Mat(height, width, CvType.CV_8UC1)
    val rotated = Mat()
    try {
        rgba.put(0, 0, bytes)
        org.opencv.imgproc.Imgproc.cvtColor(rgba, raw, org.opencv.imgproc.Imgproc.COLOR_RGBA2GRAY)
        val turn = when (rotation) {
            90 -> Core.ROTATE_90_CLOCKWISE
            180 -> Core.ROTATE_180
            270 -> Core.ROTATE_90_COUNTERCLOCKWISE
            else -> return relocator.match(raw)
        }
        Core.rotate(raw, rotated, turn)
        return relocator.match(rotated)
    } finally {
        raw.release()
        rgba.release()
        rotated.release()
    }
}
