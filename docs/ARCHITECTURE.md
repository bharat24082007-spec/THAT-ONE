# Architecture

| Module | Responsibility |
| --- | --- |
| `:app` | Compose screens, Android photo picker, permission prompts, CameraX session, preview mapping, and UI state. |
| `:vision` | OpenCV reference preparation, frame matching, geometric and appearance checks, and the temporal gate. |

```mermaid
flowchart LR
    P[Photo picker] --> R[Upright reference]
    C[CameraX ImageCapture] --> R
    R --> S[Point selection]
    S --> O[Cached ORB reference and local patch]
    A[CameraX ImageAnalysis] --> G[Upright grayscale frame]
    G --> M[Match and validate homography]
    O --> M
    M --> V[Map to PreviewView viewport]
    V --> T[Temporal gate]
    T --> U[Compose status and marker]
```

## Reference and camera

`ReferenceModel` owns the current screen, bounded reference bitmap, and normalized point as a StateFlow. Compose collects it with lifecycle awareness. URI import runs on an I/O dispatcher and applies EXIF orientation. Capture uses an in-memory CameraX JPEG. References survive activity recreation through the ViewModel and end when the app process dies or the workspace is cleared. The production manifest requests camera access and has no internet or broad storage permission.

CameraX binds a rear-camera Preview plus ImageCapture or ImageAnalysis to the screen’s lifecycle owner. The use cases share the PreviewView viewport. The analyzer takes the luma plane, handles row padding and sensor rotation, and closes every ImageProxy in a finally block. One executor serializes OpenCV work. Keep-only-latest backpressure and a 75 ms minimum analysis interval keep expensive work off the UI thread. Disposal unbinds the screen’s use cases and releases the cached native matrices on the analysis executor. The camera screen invalidates results across lifecycle stops.

Image coordinates are normalized in the upright frame. Overlay mapping reverses the buffer rotation, accounts for the viewport crop, then rotates into PreviewView coordinates. The overlay uses the same Compose bounds as PreviewView. Points outside the displayed crop are rejected. The rear-camera-only workflow avoids front-camera mirroring.

## Match acceptance

Frames and references are reduced to at most 768 pixels on their long edge. Up to 1,400 ORB features are extracted. Reference features are limited to a circle centered on the selected point with radius 28% of the short image edge.

1. Match binary descriptors by Hamming distance. Use a two-neighbor ratio of 0.78 and maximum distance 66 in both directions, and keep reciprocal matches.
2. Fit a homography with RANSAC at a 3 px threshold. Require at least 14 inliers, a 60% inlier fraction, and median inlier reprojection error of at most 2.4 px. Reject flips, a projective horizon near the selection, and extreme scale or distortion of the local quadrilateral.
3. Require at least seven inliers within 21% of the short reference edge around the selection. Check local hull area and require the selected point to fall inside the hull or within 3 px of its boundary.
4. Check zero-mean normalized correlation of a center tile and four surrounding tiles in the warped live frame. The center must reach 0.65 and two surrounding tiles must reach 0.55. Textureless reference and live tiles offer insufficient evidence.
5. Confirm three fresh accepted points with successive displacements at most 9% in normalized view coordinates. Remove the overlay on the first rejection or large jump. After four misses following a lock, display Lost. A result expires 500 ms from analysis admission, with a 50 ms UI freshness check. Freshness measures analyzer admission and completion. Camera sensor-to-display time requires separate instrumentation.

The gate runs on the main thread after the worker submits a result. Its display model carries an optional point only in the Matched state. The vision module has no camera or UI dependency. The same matching path runs in instrumentation and the live camera session.
