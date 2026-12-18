# Phase 1 results

`v0.1.0-dev` is an experimental Android checkpoint. An accepted match indicates visual correspondence. A physically different object can produce the same pixels, including when it occupies the same pose.

## Reproduced baseline

The Phase 0 tag resolves to commit `6c20df2`. Its original Gradle build, unit tests, connected tests and debug lint completed on Windows with JDK 25 and the API 37 x86_64 emulator. The reproduced APK SHA-256 matched the Phase 0 record. The 384-frame rerun reproduced the original match and marker counts. On 240 visible frames, ORB localized 204 within 8 px and displayed 152 correct markers. On 120 detectable negative frames it displayed no markers. On 24 intentionally indistinguishable replacement frames it displayed 18.

- [Phase 0 raw rerun](data/phase0-reproduced-api37.csv)
- [Phase 0 test design and original evidence](BENCHMARK.md)

## Phase 0 texture fixtures with the Phase 1 matcher

| Metric | Reproduced ORB | Phase 1 live matcher |
| --- | ---: | ---: |
| Correct localization on visible frames | 204/240 | 216/240 |
| Correct marker uptime | 152/240 | 162/240 |
| Dim clip localizations | 12/24 | 24/24 |
| False highlights on detectable negative frames | 0/120 | 0/120 |
| Markers on indistinguishable replacement frames | 18/24 | 18/24 |
| Rejected frames, all classes | 156/384 | 144/384 |
| Matcher p50 / p95 | 24.32 / 33.32 ms | 31.41 / 41.19 ms |

The texture fixture still rejects all rearranged frames. The original synthetic distribution lacks the moved-label ambiguity seen in the more structured shelf set. See the [Phase 1 synthetic rows](data/phase1-synthetic-api37.csv).

## Candidate comparison

The shelf benchmark renders 640 × 480 views of privacy-safe shelves with fictional printed cartons, book spines, bottles, distractors, cast shadows, and a foreground occluder. The development split contains two scene seeds, and the held-out split contains three different scene seeds. Each method processes the same rendered pixels and ground truth within each scene. Clips include exposure swings, oblique perspective, blur, camera motion, occlusion, rearrangement, a moved copy, visible label modifications, and identical pixels labeled as a replacement. Foreground motion simulates some parallax. The fixtures have no physical optics, autofocus, sensor noise, rolling shutter, or unconstrained 3D motion.

All methods use the same reciprocal matching, homography, local support, and temporal confirmation structure. The ORB context variant also uses contrast normalization, a stricter center appearance check and outer context tiles. The app uses the context variant because it produced the fewest false highlights in development, at the cost of more rejected positive frames. The configuration was set before running held-out scenes.

| Development method | Correct localizations | Correct marker frames | Detectable negative clips with any marker | Matcher p95 |
| --- | ---: | ---: | ---: | ---: |
| Phase 0 ORB | 106/114 | 66/114 | 4/10 | 36.39 ms |
| ORB with contrast normalization | 108/114 | 68/114 | 3/10 | 35.56 ms |
| ORB with contrast and context | 94/114 | 58/114 | 2/10 | 37.33 ms |
| AKAZE | 101/114 | 61/114 | 3/10 | 52.97 ms |
| SIFT | 107/114 | 67/114 | 3/10 | 88.07 ms |

| Held-out method | Correct localizations | Correct marker uptime | Wrong marker frames | Detectable negative clips with any marker | Rejected | Error / jitter p95 | Matcher p50 / p95 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Phase 0 ORB | 161/171 | 101/171 | 13/273 | 4/15 | 87/291 | 0.41 / 0.54 px | 22.18 / 29.45 ms |
| ORB with contrast normalization | 160/171 | 99/171 | 10/273 | 4/15 | 89/291 | 0.46 / 0.51 px | 23.97 / 29.80 ms |
| ORB with contrast and context | 149/171 | 89/171 | 5/273 | 2/15 | 113/291 | 0.40 / 0.50 px | 28.28 / 35.80 ms |
| AKAZE | 155/171 | 94/171 | 20/273 | 6/15 | 85/291 | 0.32 / 0.32 px | 44.36 / 57.24 ms |
| SIFT | 159/171 | 98/171 | 14/273 | 5/15 | 88/291 | 0.37 / 0.39 px | 76.62 / 90.61 ms |

The Phase 1 matcher rejected every held-out altered-label frame. Both false-highlight clips involved a moved intact duplicate with changed surroundings. All five methods displayed a marker on 12 of 18 indistinguishable replacement frames and reacquired in all three held-out occlusion clips at 200 ms after the first visible frame of the simulated cadence. Phase 1 localized all 18 dim frames, 17 of 18 oblique frames, and 9 of 18 rearranged frames. The motion-blur clips yielded 6 of 18 frame localizations but no confirmed marker. All results use the x86_64 API 37 emulator, including the working-set snapshots. ORB context PSS was 45.0–52.6 MiB and reported native heap was 6.1–6.3 MiB across the two shelf splits. See the [raw memory samples](data/shelves-memory-api37.csv).

## Scoring and reproduction

Use the [shelf frame rows](data/shelves-development-api37.csv) and the [held-out frame rows](data/shelves-heldout-api37.csv) with `python tools/summarize_shelves.py docs/data/shelves-development-api37.csv docs/data/shelves-heldout-api37.csv`. Add `--by-case` to see all cases, including complete failures. Rejection counts include every attempted frame with no accepted candidate. Correct marker uptime uses all visible frames, including acquisition. Wrong markers count accepted display points more than 8 px from visible ground truth or any display point on a detectable negative frame. Jitter is the p95 change in consecutive signed residuals. Occluded frames within reacquisition clips contribute to wrong-marker counts. The simulated 100 ms cadence is independent of instrumented matcher duration and provides a controlled clock for confirmation and reacquisition. Short six-frame clips cap uptime at 4/6 because the gate requires three frames to confirm. The longer physical protocol defines the separate supported-positive usability thresholds.

Build `:vision:assembleDebugAndroidTest`, install `vision/build/outputs/apk/androidTest/debug/vision-debug-androidTest.apk` on a dedicated emulator or authorized device, then run:

```powershell
adb shell am instrument -w -e class 'com.thatone.vision.ShelfBenchmark#compareMethodsOnTheSameClips' -e shelfSplit development com.thatone.vision.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -e class 'com.thatone.vision.ShelfBenchmark#compareMethodsOnTheSameClips' -e shelfSplit heldout com.thatone.vision.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -e class 'com.thatone.vision.RelocatorBenchmark#syntheticEvaluation' -e syntheticMethod ORB_CONTEXT com.thatone.vision.test/androidx.test.runner.AndroidJUnitRunner
```

Extract the newest run per tag with `adb logcat -d -v raw -s ThatOneShelf:I '*:S'` and the `ThatOneBench` procedure in the [Phase 0 benchmark](BENCHMARK.md). Each shelf method produces 194 development rows and 291 held-out rows, for 970 and 1,455 data rows respectively. One `ThatOneShelfMem` row per scene and method records elapsed fixture-and-matcher time, process PSS and reported allocated native heap at the end of the 97-frame block. These in-process snapshots include the test runner, renderer, OpenCV and allocator caches. They do not isolate per-method peak memory.

## Installed app on the emulator

Verified permission denial and retry, CameraX capture, texture guidance on a plain wall, point storage across a force-stop, and visual alignment on a selected bookshelf detail in the virtual room. The capture and analyzer both use the viewport crop before rotation. A previous full-buffer analysis attempt on the same saved reference stayed in Searching.

Backgrounding stopped analysis during the observation window and returning to the foreground reacquired the marker. Explicit deletion survived a force-stop. The system picker imported the generated test image, and the unrelated virtual room kept the camera in Searching with no marker.

Five JVM tests, six app instrumentation tests, and five vision instrumentation tests passed. App instrumentation covers eight EXIF orientations, crop-before-rotation, sensor-to-preview mapping in both aspect ratios, restore, and deletion. Both lint tasks completed with zero errors, 11 app warnings and one vision warning.

| Stationary virtual camera sample | Result |
| --- | ---: |
| Duration | About 60 s |
| Processed frame decisions | 507 accepted |
| Gate state after processed frames | 498 Matched, 7 Uncertain, 2 Lost |
| Analysis admission to main-thread decision p50 / p95 | 107 / 208 ms |
| First 20 s p50 / p95 | 133 / 252 ms |
| Last 20 s p50 / p95 | 92 / 179 ms |
| App PSS, first / last sample | 104.0 / 108.5 MiB |
| Allocated native heap, first / last sample | 23.2 / 25.4 MiB |

The processed-frame ratio does not measure continuous marker uptime. The timers exclude camera delivery before admission and presentation to the display. The stationary emulator sample does not establish camera-to-screen latency, long-run memory stability, sustained ARM performance or thermal behavior. [Frame timing](data/emulator-camera-api37.csv) · [Memory samples](data/emulator-camera-memory-api37.csv)

The debug APK is 155,131,470 bytes versus 155,564,402 bytes for Phase 0. APK Signature Scheme v2 verification and 16 KiB ZIP alignment passed. SHA-256 is `d76f971f9f7bd1136b45788fc69b146b4ea4574f89f034a63beb1caeb67b7be0`. The APK contains arm64-v8a, armeabi-v7a, x86 and x86_64 OpenCV libraries, and requests camera permission plus AndroidX's app-scoped signature permission for non-exported dynamic receivers. No authorized physical phone was connected, and 16 KiB runtime behavior is pending.

## Reliability gate and Phase 2

The fixture trials share scene construction and references. They give regression coverage and failure examples, and do not contribute to the required count of independent detectable negative camera clips. For independent trials, 0/300 gives a one-sided 95% binomial upper bound of `1 - 0.05^(1/300)`, about 0.994% for the tested mix. Collect the [rear-camera protocol](PHYSICAL-TEST.md) on multiple ARM devices before claiming reliability or increasing release scope. Preserve the rendered failures as regression cases, then test real held-out scenes against stronger ambiguity handling and local motion refinement. Profile any XFeat or LightGlue experiment on ARM with the same scoring, checking exact model licenses and package size before inclusion. The browser recipient workflow depends on the immutable ID/point contract and will need an explicit consent, expiry and deletion design.
