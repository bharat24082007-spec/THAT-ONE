# Architecture

| Module | Responsibility |
| --- | --- |
| `:app` | Compose screens, Android photo picker, permission prompts, CameraX session, preview mapping, and UI state. |
| `:vision` | OpenCV reference preparation, frame matching, geometric and appearance checks, and the temporal gate. |
| `exchange/` | Workstation-only in-memory HTTP rehearsal and the shared recipient browser page. |
| `staging/` | Private HTTPS exchange with OIDC sender authentication, SQLite retention and the same recipient page. |

```mermaid
flowchart LR
    P[Photo picker] --> R[Upright reference]
    C[CameraX analysis capture] --> R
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

`ReferenceModel` owns screen state and serializes operations through the workspace's busy state. URI import applies EXIF orientation, including reflection. Camera capture uses an analysis frame with the buffer crop and reported clockwise rotation. A single atomic record in `noBackupFilesDir` contains a version, immutable UUID, optional normalized point and upright PNG with source metadata removed. A new process restores the selection screen. Deletion removes the app's copy and point. The app requests camera access and uses a URI grant from the system picker.

CameraX binds a rear-camera Preview and ImageAnalysis to the screen’s lifecycle owner. The use cases share the PreviewView viewport. Capture and relocation request the same RGBA stream size and use the same upright crop. The analysis worker converts directly from a strided RGBA crop when the camera supplies a direct buffer, and keeps a reusable packed-copy path for other buffers. Grayscale and rotation buffers remain worker-owned and are reused. The strided input borrows camera memory until conversion ends. Keep-only-latest backpressure and a 75 ms minimum admission interval keep processing off the UI thread. Disposal unbinds the use cases and releases cached matcher data on the analysis executor.

The upright viewport crop defines the analyzer's normalized coordinate system. Overlay mapping reverses analysis rotation, offsets into the full buffer, inverts CameraX's sensor-to-buffer matrix and maps through the preview's current sensor-to-view transform on the main thread. When the preview transform is unavailable or the result lies outside the view, the gate receives a rejection. Resizing or changing display rotation rebinds the camera and drops pending results for the prior geometry.

**Compare photo** leaves that preview bound and stops admitting matcher work. Its full-image and detail rings use the saved normalized point projected into their own reference-image rectangles. The automatic gate issues a new session ticket after mode changes, lifecycle starts, or a camera rebind. Results from prior tickets cannot draw an overlay. Stopping, switching modes, and camera failures clear the current overlay. Returning to automatic matching requires three fresh, nearby results.

In a configured sharing build, sharing writes a separate private record so the sender can retry an interrupted upload or revocation after restarting. A confirmed browser point passes reference ID, dimensions and point-quality validation before the app enables the live workflow. The server clears its photo after submission, revocation or expiry. See the [private exchange setup](PRIVATE-EXCHANGE.md).

## Phase 2 match acceptance

The live matcher uses reciprocal ORB correspondence on the full viewport crop with contrast-limited adaptive histogram equalization. A homography from features outside the selected neighborhood predicts the target location independently. Its inliers must cover at least three quadrants in both images and surround the point in the reference. A second sufficiently supported scene homography that predicts a different point triggers abstention.

A point-local pose or scene-projected pose must agree with the scene anchor within 2.8% of the short analysis edge, with a 5 px floor. The adaptive path can use scene-constrained local keypoints with coverage around the point when a separate local fit lacks support. It checks center and surrounding appearance, with stricter correlations against a small blur template bank when the original template's stronger check fails. The original appearance must still pass a coarse check for a blur-assisted match. Outer appearance tiles must agree with the local projection or the scene's independent warp.

The gate confirms three fresh nearby frames and hides the marker immediately on rejection, ambiguity, stale evidence, or a large jump. The optical-flow experiment gives the gate no separate source of evidence. It proposes a local warp for at most two frames, using forward/backward consistency from the latest descriptor-verified keyframe. It still requires a fresh scene solution and sharp reference appearance, and the live tuning uses descriptor matching without flow.

## Phase 0 and Phase 1 benchmarks

Frames and references are reduced to at most 768 pixels on their long edge. Phase 1 uses contrast-limited adaptive histogram equalization and up to 1,400 ORB features. Its reference features are limited to a circle centered on the selected point with radius 28% of the short image edge. The app still checks region brightness, saturation, texture, sharpness and whether the live matcher can prepare the reference.

1. Match binary descriptors by Hamming distance. Use a two-neighbor ratio of 0.78 and maximum distance 66 in both directions, and keep reciprocal matches.
2. Fit a homography with RANSAC at a 3 px threshold. Require at least 14 inliers, a 60% inlier fraction, and median inlier reprojection error of at most 2.4 px. Reject flips, a projective horizon near the selection, and extreme scale or distortion of the local quadrilateral.
3. Require at least seven inliers within 21% of the short reference edge around the selection. Check local hull area and require the selected point to fall inside the hull or within 3 px of its boundary.
4. Check zero-mean normalized correlation of a center tile and four surrounding tiles in the warped live frame. The ORB baseline requires 0.65 at the center and two surrounding tiles at 0.55. The Phase 1 context variant requires 0.78 at the center and agreement in two additional textured tiles sampled at 21% of the short edge from the selected point. These outer tiles can reject discrepancies between a target and its surroundings.
5. Confirm three fresh accepted points with successive displacements at most 9% in normalized view coordinates. Remove the overlay on the first rejection or large jump. After four misses following a lock, display Lost. A result expires 500 ms from analysis admission, with a 50 ms UI freshness check. Freshness measures analyzer admission and completion. Camera sensor-to-display time requires separate instrumentation.

The gate runs on the main thread after the worker submits a result. Its display model carries an optional point only in the Matched state. The vision module has no camera or UI dependency. The same matching path runs in instrumentation and the live camera session. The Phase 0 feature settings are available through `FeatureMethod.ORB` and the original checkpoint tag.
