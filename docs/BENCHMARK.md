# Phase 0 benchmark

## Synthetic fixtures on Android x86_64

The native Android OpenCV pipeline processed 16 scenarios, 3 generated textures per scenario, and 8 frames per texture. The host was Windows 11 on an Intel Core Ultra 5 225H. The guest was the x86_64 API 37 Medium Phone AVD using 4 KB pages. The benchmark uses 640 × 480 grayscale input and six warm-up matches per reference. Timings cover `Relocator.match()`, including feature extraction, matching, and validation. Camera delivery, reference preparation, orientation conversion, and overlay rendering are outside this measurement.

The matcher’s frame-level figures and the temporal gate’s displayed-marker figures answer different questions. A correct frame-level match or marker is within 8 pixels of a visible, identity-labeled point. An acceptance or marker on an absent or hidden point, or outside that distance, is incorrect. Rejections include all frames without an accepted candidate. Three confirmations take two frames at the start of a clean clip. The state-change count sums changes within clips, including initial acquisition. Jitter is the p95 change in the signed location error between consecutive correct markers, excluding the known motion. Percentiles use nearest rank except for the median. The script emits a dash wherever a scenario has no eligible sample for that metric.

- **Near / Far** change scale from 1.30× to 1.55× and 0.73× to 0.625× respectively. **Viewpoint** uses a perspective warp. **Rotation** uses 18° to 67° of in-plane rotation. **Dim / Bright** apply gain and offset, including clipping.
- **PartialOcclusion** covers the patch to the right of the still-visible point. **Missing** replaces a region around the point. **WrongReference** uses another seed. **LowTexture** uses a uniform live image. The native regression also tests rejection of a flat reference.
- **TwoIdentical** copies the selected region elsewhere while leaving the correct target and original context visible. **SimilarReplacement** and **DuplicateReplacement** remove the selected instance and add a near-copy or copy elsewhere. **IndistinguishableReplacement** gives an alternate identity to identical pixels occupying the same pose, an intentionally unobservable negative. **Rearranged** keeps the object identity but moves the selected patch to a different location on the same scene.

Synthetic motion is planar and the eight-frame clips share their respective reference. The sample measures the behavior of this fixture set. Real-world rates require independent scenes, devices, and camera captures.

## Synthetic results

| Scenario | Frames | Correct | Incorrect | Rejected | Correct markers | Incorrect markers | State changes | Error p95 px | Jitter p95 px | p50 ms | p95 ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Identity | 24 | 24 | 0 | 0 (0%) | 18 | 0 | 3 | 0.00 | 0.00 | 33.53 | 43.51 |
| Near | 24 | 24 | 0 | 0 (0%) | 18 | 0 | 3 | 0.54 | 0.42 | 31.49 | 38.64 |
| Far | 24 | 24 | 0 | 0 (0%) | 18 | 0 | 3 | 0.42 | 0.67 | 31.22 | 40.66 |
| Viewpoint | 24 | 24 | 0 | 0 (0%) | 18 | 0 | 3 | 0.40 | 0.42 | 31.21 | 36.93 |
| Rotation | 24 | 24 | 0 | 0 (0%) | 18 | 0 | 3 | 0.61 | 0.51 | 31.49 | 37.18 |
| Dim | 24 | 12 | 0 | 12 (50%) | 8 | 0 | 4 | 0.44 | 0.55 | 28.85 | 36.21 |
| Bright | 24 | 24 | 0 | 0 (0%) | 18 | 0 | 3 | 0.37 | 0.69 | 30.60 | 36.70 |
| PartialOcclusion | 24 | 24 | 0 | 0 (0%) | 18 | 0 | 3 | 0.26 | 0.45 | 29.86 | 38.48 |
| TwoIdentical | 24 | 24 | 0 | 0 (0%) | 18 | 0 | 3 | 0.00 | 0.00 | 29.50 | 37.79 |
| SimilarReplacement | 24 | 0 | 0 | 24 (100%) | 0 | 0 | 0 | — | — | 24.08 | 30.39 |
| DuplicateReplacement | 24 | 0 | 0 | 24 (100%) | 0 | 0 | 0 | — | — | 26.15 | 41.89 |
| IndistinguishableReplacement | 24 | 0 | 24 | 0 (0%) | 0 | 18 | 3 | — | — | 33.66 | 43.58 |
| Rearranged | 24 | 0 | 0 | 24 (100%) | 0 | 0 | 0 | — | — | 23.77 | 28.38 |
| Missing | 24 | 0 | 0 | 24 (100%) | 0 | 0 | 0 | — | — | 29.32 | 32.38 |
| WrongReference | 24 | 0 | 0 | 24 (100%) | 0 | 0 | 0 | — | — | 23.15 | 26.61 |
| LowTexture | 24 | 0 | 0 | 24 (100%) | 0 | 0 | 0 | — | — | 1.92 | 3.68 |

Across 240 visible frames, the matcher localized 204 points within 8 px and rejected 36. It showed 152 correct markers after confirmation. Of 144 negative frames, it rejected 120 and accepted all 24 pixel-identical impostor frames, producing 18 incorrect displayed markers. The dark fixture lost half its frames. The rearranged target was rejected throughout. Across all scenarios, matcher processing took 29.05 ms at p50 and 39.14 ms at p95.

## Emulator camera workflow

- Denied the camera permission and verified the recovery UI. Granted permission on retry, captured a fresh frame from CameraX's virtual rear camera, and selected the vase on the bookshelf.
- The app projected the ring onto the vase in the live PreviewView. Earlier trials with a larger reference neighborhood dropped the marker intermittently in the stationary virtual scene. The final reference neighborhood radius was reduced from 38% to 28% of the short edge to limit the influence of surrounding features. In one 100-frame stationary sample from the final build, all 100 processed frames passed validation. Analysis through viewport mapping took 70 ms at p50 and 117 ms at p95. This interval excludes preview rendering and frames skipped by CameraX or the analyzer.
- Turned the emulator camera 80° away using the virtual device's physical model. The UI showed Lost without a ring. Returning the camera to its prior pose restored Matched with a ring. Backgrounding the app stopped processing during the observed interval and restoring it reacquired the vase.
- Imported a generated image through the system photo picker, selected a point, and opened the camera against the unrelated virtual room. The app showed Searching without a ring. Uncertain was observed while the camera had insufficient alignment evidence.

## Build and verification

- Six JVM tests passed across camera geometry and the temporal gate. Five on-device instrumentation tests passed on the emulator, covering native matching, synthetic evaluation, occlusion and reacquisition, the initial workspace, and reference rotation.
- Two earlier app instrumentation runs failed in the test harness on API 37. The first hit Espresso's reflective `InputManager.getInstance` call. The second collided with an already-registered UI automation service. The passing suite uses ActivityScenario and model assertions. The separate camera and picker checks used the installed app.
- Both debug lint tasks passed with zero errors. The app had 11 warnings covering target SDK and upgrades, plus backup configuration. The vision module had one newer OpenCV version warning.
- The debug APK installed and launched on the emulator. APK Signature Scheme v2 verification and 16 KiB ZIP alignment passed. ELF LOAD segments were at least 16 KiB aligned for arm64-v8a and x86_64. The bundled 32-bit OpenCV and libc++ libraries have 4 KiB ELF alignment. Actual 16 KiB execution remains pending.
- APK SHA-256 is `43998296e1406f514bddd43dfc559c853f4bb4da6e9392d4b22ec244cfc10f58`.

## Reproduction

Run the two connected suites on a booted test device. The native suite logs labeled frame rows to `ThatOneBench`. Extract the rows from the last run so older runs in the same log do not get mixed in.

```powershell
.\gradlew.bat :vision:connectedDebugAndroidTest :app:connectedDebugAndroidTest
$rows = @(adb logcat -d -v raw -s 'ThatOneBench:I' '*:S' |
    Where-Object { $_ -match '^version,scenario,|^1,[A-Za-z]+,' })
$start = [Array]::FindLastIndex([string[]]$rows, [Predicate[string]]{ param($row) $row.StartsWith('version,') })
if ($start -lt 0 -or $rows.Count - $start -ne 385) { throw 'Expected 384 measured frames' }
$rows[$start..($rows.Count - 1)] | Set-Content -Encoding utf8NoBOM synthetic-run.csv
python tools/summarize_benchmark.py synthetic-run.csv
```

The checked-in [frame data](data/synthetic-orb-api37.csv) contains synthetic coordinates, decisions, and timings. The optional Android log tag `ThatOneVision`, enabled with `adb shell setprop log.tag.ThatOneVision DEBUG`, emits only a frame decision and processing milliseconds from analysis admission through viewport mapping.

## Physical Android devices

No physical Android device was connected. Installation on ARM, API 24 behavior, 16 KB runtime behavior, autofocus, exposure changes, lens differences, actual parallax, walking motion, end-to-end camera latency, sustained CPU and temperature, and field reliability are pending. There is no physical-device accuracy estimate. See the [Phase 1 evaluation plan](PHASE-1.md).
