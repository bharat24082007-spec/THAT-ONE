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
    S --> O[Cached ORB reference, local patch and context]
    A[CameraX ImageAnalysis] --> G[Upright grayscale frame]
    G --> M[Match and validate homography]
    O --> M
    M --> V[Map to PreviewView viewport]
    V --> T[Temporal gate]
    T --> U[Compose status and marker]
```

## Reference and camera

`ReferenceModel` owns screen state and serializes operations through the workspace's busy state. URI import applies EXIF orientation, including reflection. In-memory CameraX JPEGs use the buffer crop and reported clockwise rotation. A single atomic record in `noBackupFilesDir` contains a version, immutable UUID, optional normalized point and upright PNG with source metadata removed. A new process restores the selection screen. Deletion removes the app's copy and point. The app requests camera access and uses a URI grant from the system picker.

CameraX binds a rear-camera Preview plus ImageCapture or ImageAnalysis to the screen’s lifecycle owner. The use cases share the PreviewView viewport. The analyzer takes the luma plane, handles row padding and sensor rotation, and closes every ImageProxy in a finally block. One executor serializes OpenCV work. Keep-only-latest backpressure and a 75 ms minimum analysis interval keep expensive work off the UI thread. Disposal unbinds the screen’s use cases and releases the cached native matrices on the analysis executor. The camera screen invalidates results across lifecycle stops.

The upright viewport crop defines the analyzer's normalized coordinate system. Analysis reads the cropped luma rows before rotating and matching. Overlay mapping reverses analysis rotation, offsets into the full buffer, inverts CameraX's sensor-to-buffer matrix and maps through the preview's current sensor-to-view transform on the main thread. When the preview transform is unavailable or the result lies outside the view, the gate receives a rejection. Resizing or changing display rotation rebinds the camera and drops pending results for the prior geometry.

## Match acceptance

Frames and references are reduced to at most 768 pixels on their long edge. The live pipeline uses contrast-limited adaptive histogram equalization and up to 1,400 ORB features. Reference features are limited to a circle centered on the selected point with radius 28% of the short image edge. Before saving a point, the app checks region brightness, saturation, texture, sharpness and whether the live matcher can prepare the reference.

1. Match binary descriptors by Hamming distance. Use a two-neighbor ratio of 0.78 and maximum distance 66 in both directions, and keep reciprocal matches.
2. Fit a homography with RANSAC at a 3 px threshold. Require at least 14 inliers, a 60% inlier fraction, and median inlier reprojection error of at most 2.4 px. Reject flips, a projective horizon near the selection, and extreme scale or distortion of the local quadrilateral.
3. Require at least seven inliers within 21% of the short reference edge around the selection. Check local hull area and require the selected point to fall inside the hull or within 3 px of its boundary.
4. Check zero-mean normalized correlation of a center tile and four surrounding tiles in the warped live frame. The ORB baseline requires 0.65 at the center and two surrounding tiles at 0.55. The live context variant requires 0.78 at the center and agreement in two additional textured tiles sampled at 21% of the short edge from the selected point. These outer tiles can reject discrepancies between a target and its surroundings.
5. Confirm three fresh accepted points with successive displacements at most 9% in normalized view coordinates. Remove the overlay on the first rejection or large jump. After four misses following a lock, display Lost. A result expires 500 ms from analysis admission, with a 50 ms UI freshness check. Freshness measures analyzer admission and completion. Camera sensor-to-display time requires separate instrumentation.

The gate runs on the main thread after the worker submits a result. Its display model carries an optional point only in the Matched state. The vision module has no camera or UI dependency. The same matching path runs in instrumentation and the live camera session. The Phase 0 feature settings are available through `FeatureMethod.ORB` and the original checkpoint tag.
