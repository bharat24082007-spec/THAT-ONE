# Phase 2 results

`v0.2.0-dev` is an experimental Android build. The visual marker describes correspondence with the selected point and its surroundings. Two physically different objects that yield identical observations remain indistinguishable.

## Reproducing Phase 1

Before changing the matcher, built and ran checkout `that-one-phase-1` at `6bdab21` on the API 37 x86_64 emulator. Phase 1 reproduced 216/240 correct synthetic localizations, 149/171 legacy shelf localizations, 89/171 correct shelf marker frames and false highlights in 2/15 detectable negative shelf clips. On legacy scene 382 the marker went to the moved duplicate in one frame, and on scene 731 it did so in four frames. The detected points clustered near normalized x=0.82–0.84. The local appearance and neighboring tiles agreed at that destination even though it was away from the original carton.

Phase 0 remains selectable as `ORB` and Phase 1 as `ORB_CONTEXT`. The tags retain the original fixtures, code and harness. [Reproduced synthetic rows](data/phase1-rerun-for-phase2-synthetic-api37.csv) · [Reproduced shelf rows](data/phase1-rerun-for-phase2-shelves-api37.csv) · [Phase 1 benchmark](PHASE-1-RESULTS.md) · [Phase 0 benchmark](BENCHMARK.md)

## Candidate decision

The app uses adaptive scene-anchored ORB. The scene fit uses features outside the point's neighborhood. The local and scene projections must agree, and another widely supported scene projection can force abstention. With the independent scene check in place, the matcher can validate a point using scene-constrained local matches and additional blur-compatible templates. Appearance still needs to agree, and the marker still requires three fresh compatible frames. See the [architecture](ARCHITECTURE.md) for the evidence requirements.

This model abstains when a displacement could mean either genuine movement or a substituted copy. Large parallax, changes to the scene, a weak anchor, or overlapping lookalikes near the original position remain important physical tests.

| Development shelf method | Localized | Correct marker frames | Negative clips with a false highlight | Matcher p95 |
| --- | ---: | ---: | ---: | ---: |
| Phase 0 ORB | 106/114 | 66/114 | 4/10 | 38.29 ms |
| Phase 1 ORB context | 94/114 | 58/114 | 2/10 | 37.64 ms |
| Strict scene anchor | 93/114 | 56/114 | 0/10 | 44.36 ms |
| Adaptive scene anchor | 97/114 | 60/114 | 0/10 | 46.28 ms |
| Adaptive with flow proposals | 97/114 | 60/114 | 0/10 | 43.88 ms |

The flow experiment matched the adaptive counts on development and the legacy set. The app uses the adaptive matcher without flow. [Development rows](data/phase2-shelves-development-api37.csv)

## Frozen fixtures

| Texture fixture metric | Phase 0 | Phase 1 | Phase 2 |
| --- | ---: | ---: | ---: |
| Correct localizations | 204/240 | 216/240 | 216/240 |
| Correct marker frames | 152/240 | 162/240 | 162/240 |
| Detectable negatives with a displayed marker | 0/120 frames | 0/120 frames | 0/120 frames |
| Identical replacement marker frames | 18/24 | 18/24 | 18/24 |
| Rejected frames, all classes | 156/384 | 144/384 | 144/384 |
| Matcher p50 / p95 | 24.32 / 33.32 ms | 31.41 / 41.19 ms | 33.75 / 58.60 ms |

Phase 0 and Phase 1 timings here are archived checkpoint timings. CPU load varies across those runs. [Phase 2 texture rows](data/phase2-synthetic-api37.csv)

| Legacy shelf metric | Phase 0 | Phase 1 | Phase 2 |
| --- | ---: | ---: | ---: |
| Correct localizations | 161/171 | 149/171 | 146/171 |
| Correct marker frames | 101/171 | 89/171 | 92/171 |
| Detectable negative clips with a false highlight | 4/15 | 2/15 | 0/15 |
| Wrong displayed frames outside identical replacement | 13/273 | 5/273 | 0/273 |
| Identical replacement marker frames | 12/18 | 12/18 | 12/18 |
| Rejected frames, all classes | 87/291 | 113/291 | 126/291 |
| Error / jitter p95 | 0.41 / 0.54 px | 0.40 / 0.50 px | 0.54 / 0.61 px |
| Reacquisition within 500 ms, simulated cadence | 3/3 | 3/3 | 3/3 |
| Matcher p50 / p95 | 22.93 / 33.20 ms | 26.58 / 36.53 ms | 31.28 / 45.80 ms |

The two Phase 1 moved-duplicate failures were rejected throughout. Phase 2 increased motion-blur marker frames from 0/18 to 5/18, and rejected all 18 rearranged-positive frames, down from 9/18 correct localizations and 3/18 correct marker frames in Phase 1. It also increased latency and worsened p95 localization error and jitter. Every method reacquired 200 ms after reappearance on the three simulated legacy clips. The historical shelf scenes are regression cases because Phase 1's failure cases were known before this iteration. [Legacy shelf rows](data/phase2-shelves-legacy-api37.csv)

## New held-out renderings

Four previously unused seeds have altered shelf heights, prop widths and label positions. The benchmark includes longer 12-frame clips, a 13-frame occlusion clip, and a scene with both the original and the copy present. The method and thresholds were selected on development results before examining this set. These are independently reserved renderer scenes, with shared procedural construction. They contribute zero trials to the physical gates.

| New shelf metric | Phase 0 | Phase 1 | Phase 2 |
| --- | ---: | ---: | ---: |
| Correct localizations | 409/468 | 379/468 | 398/468 |
| Correct marker frames | 301/468 | 283/468 | 305/468 |
| Detectable negative clips with a false highlight | 6/20 | 4/20 | 0/20 |
| Wrong displayed frames outside identical replacement | 58/724 | 35/724 | 0/724 |
| Identical replacement marker frames | 40/48 | 40/48 | 40/48 |
| Rejected frames, all classes | 243/772 | 300/772 | 324/772 |
| Error / jitter p95 | 0.49 / 0.72 px | 0.44 / 0.59 px | 0.56 / 0.82 px |
| Reacquisition within 500 ms, simulated cadence | 4/4 | 4/4 | 4/4 |
| Matcher p50 / p95 | 24.24 / 36.46 ms | 23.77 / 44.90 ms | 30.56 / 52.10 ms |

Phase 2 displayed 17/48 correct motion-blur markers versus 1/48 in Phase 1. With both cartons visible and the original in place, it localized 48/48 frames and showed 40/48 correct markers. With the original rearranged, it abstained on all 48 frames. It rejected all frames of the moved-duplicate, altered-label, missing and hidden cases. Two wrong-shelf frames passed per-frame validation in distinct positions, but neither yielded a confirmed marker. The 40 identical-replacement markers are visual matches with physical identity unavailable. [New held-out rows](data/phase2-shelves-heldout-api37.csv) · [Harness memory snapshots](data/phase2-shelves-memory-api37.csv)

The matcher test process used 44.4–45.3 MiB PSS and 6.2–6.3 MiB reported native allocation at the end of the four new shelf blocks. These are process snapshots that include the fixture renderer and runner. They do not characterize a camera session or long-run memory stability.

## Installed app and development checks

The debug APK installed and launched on the API 37 emulator, requested camera access, captured the virtual room, restored its local reference after reinstalling the development build, and emitted the optional diagnostic rows. Live tracking of some stationary selections in the virtual room was intermittent or stayed in Checking match. Scene-anchor rejection was the most common reason. In a short sample of 105 processed frames for a TV edge, the matcher accepted 7 individual frames and showed no confirmed marker. A higher-resolution CameraX experiment also failed to provide a stable lock and was left out of the release. Phase 1 had a stable emulator bookshelf sample. This is an end-to-end availability regression despite the improvement on rendered benchmark clips.

Six JVM tests and twelve emulator instrumentation tests passed, including immediate marker removal in the two historical moved-duplicate cases. Both Android lint checks passed with zero errors. OSV returned no advisories for 89 resolved Maven coordinates. Embedded native dependencies are outside that Maven result, and the OpenCV native upgrade is still open. The 155,120,285-byte APK passed v2 signature verification and 16 KiB ZIP alignment. SHA-256 is `640df42d9e5cd1f4280eab90d5e4dd9fb931c90ad84653d01e5f18d01e002b8b`.

## Reproduction and metrics

On a booted test emulator, or an authorized device whose results are reported separately:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :vision:testDebugUnitTest :app:lintDebug :vision:lintDebug :vision:connectedDebugAndroidTest :app:connectedDebugAndroidTest
adb -s emulator-5554 install -r vision/build/outputs/apk/androidTest/debug/vision-debug-androidTest.apk
.\tools\run-phase2-benchmarks.ps1 -Device emulator-5554
```

Use `python tools/summarize_shelves.py --by-case <shelf-csv>` to see every scenario and `python tools/summarize_benchmark.py <synthetic-csv>` for the texture fixture report. The 640 × 480 scoring tolerance is 8 px. Each benchmark clip resets the temporal gate and any flow state. Correct marker uptime is the fraction of visible frames with a correct marker, including acquisition frames. The controlled 100 ms cadence determines simulated reacquisition. Matcher duration is measured separately and omits camera startup, delivery, and display. The benchmark ranks appearance and geometry on rendered inputs. Physical test qualification uses the actual rear camera and independent clips.

## Physical-device qualification

Only the API 37 emulator was connected. The [ten-minute smoke test](PHYSICAL-SMOKE-TEST.md), [comprehensive protocol](PHYSICAL-TEST.md), and [manifest template](physical-test-manifest.csv) are ready for the project owner. Report the following gates independently:

| Gate | Physical result |
| --- | --- |
| Zero false highlights across at least 300 independent detectable negative clips | Pending, 0 qualifying clips recorded |
| At least 90% localization on supported positive cases | Pending, no physical positive trials |
| At least 70% correct marker uptime on supported positive cases | Pending, no physical positive trials |
| Reacquisition within 500 ms in at least 90% of applicable trials | Pending, no applicable physical trials |

Prioritize similar and moved duplicate targets at different distances, especially if a copy is only slightly displaced or the original's background is re-created. Collect held-out data on multiple ARM devices before changing confirmation or qualifying the app. The [Phase 3 plan](PHASE-3-PLAN.md) defines upright reference IDs, coordinate interchange, consent, expiry, revocation and invalid-reference behavior for a future browser flow.
