package com.thatone.vision

import android.os.Debug
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.opencv.android.OpenCVLoader
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

@RunWith(AndroidJUnit4::class)
class ShelfBenchmark {
    @Test fun compareMethodsOnTheSameClips() {
        assertTrue(OpenCVLoader.initLocal())
        val options = InstrumentationRegistry.getArguments()
        val split = options.getString("shelfSplit", "development")
        val seeds = when (split) {
            "development" -> listOf(18, 55)
            "heldout" -> listOf(109, 382, 731)
            else -> error("Unknown shelf split")
        }
        Log.i(TAG, "split,method,scene,clip,frame,negative,prepared,truth_x,truth_y,match_x,match_y," +
            "reason,marker_x,marker_y,matcher_us")
        for (method in FeatureMethod.entries) {
            for (seed in seeds) {
                val scene = ShelfFixture(seed)
                val reference = scene.reference()
                try {
                    Relocator(method).use { engine ->
                        val prepared = engine.prepare(reference, scene.selection)
                        repeat(6) { engine.match(reference) }
                        val started = System.nanoTime()
                        for (case in ShelfCase.entries) {
                            val gate = TrackingGate()
                            repeat(if (case == ShelfCase.Reacquire) 13 else 6) { index ->
                                val (image, truth) = scene.render(case, index)
                                try {
                                    Core.setRNGSeed(seed + index)
                                    val start = System.nanoTime()
                                    val result = engine.match(image)
                                    val us = (System.nanoTime() - start) / 1_000
                                    val point = (result as? FrameMatch.Accepted)?.point
                                    val display = gate.update(result, index * 100L)
                                    val negative = when {
                                        case == ShelfCase.IdenticalReplacement -> "indistinguishable"
                                        truth == null -> "detectable"
                                        else -> ""
                                    }
                                    Log.i(TAG, listOf(split, method, seed, case, index, negative, prepared,
                                        truth?.x, truth?.y, point?.x, point?.y, (result as? FrameMatch.Rejected)?.reason,
                                        display.point?.x, display.point?.y, us).joinToString(",") { it?.toString() ?: "" })
                                } finally {
                                    image.release()
                                }
                            }
                        }
                        val memory = Debug.MemoryInfo().apply { Debug.getMemoryInfo(this) }
                        Log.i("ThatOneShelfMem", "$split,$method,$seed,${(System.nanoTime() - started) / 1_000_000}," +
                            "${memory.totalPss},${Debug.getNativeHeapAllocatedSize() / 1024}")
                    }
                } finally {
                    reference.release()
                }
            }
        }
    }

    @Test fun referenceQualityDistinguishesCommonFailureModes() {
        assertTrue(OpenCVLoader.initLocal())
        val center = UnitPoint(0.5, 0.5)
        val image = Mat(480, 640, CvType.CV_8UC1, Scalar(14.0))
        try {
            assertEquals(ReferenceIssue.Edge, assessNeighborhood(image, UnitPoint(0.01, 0.01)))
            assertEquals(ReferenceIssue.Dark, assessNeighborhood(image, center))
            image.setTo(Scalar(130.0))
            assertEquals(ReferenceIssue.Texture, assessNeighborhood(image, center))
            image.setTo(Scalar(254.0))
            assertEquals(ReferenceIssue.Glare, assessNeighborhood(image, center))
            val row = ByteArray(640) { (40 + it / 3).toByte() }
            for (i in 0 until 480) image.put(i, 0, row)
            Imgproc.GaussianBlur(image, image, Size(11.0, 11.0), 3.0)
            assertEquals(ReferenceIssue.Blur, assessNeighborhood(image, center))
        } finally {
            image.release()
        }
    }

    private companion object {
        const val TAG = "ThatOneShelf"
    }
}
