# Phase 3 verification

`v0.3.0-dev` is a controlled experimental prototype. The sender uses a debug APK and a private loopback service. The recipient uses a browser. A confirmed exchange proves that the selected coordinate reached the correct saved reference. The camera must independently relocalize the point.

## Phase 2 live-camera reproduction

Reinstalled the published `bc48b39` APK on the API 37 x86_64 emulator, captured the virtual room, and selected near the TV edge. Phase 2 had recorded 7 accepted frames in a 105-frame sample, with zero confirmations in that interval. In this fresh run the emulator accepted 21/150 frames, produced 11 Matched updates, and was back in Checking match at inspection. Of 129 rejected frames, 54 lacked a scene anchor and 61 lacked enough local support. Worker p50 was 93 ms. This reproduces intermittent availability, including extended losses. The exact counts vary with selection and the TV scene's moving pattern.

Matching both use cases to the same 1280 × 960 analysis stream makes the crop, rotation, sampling, and color conversion consistent. Both streams use the Android CameraX viewport; the live transform still maps from the analysis crop into the camera sensor and then into the preview. The emulator reported automatic exposure converged and autofocus inactive in one camera-service snapshot. Only a rear-camera device can establish focus hunting, exposure response, motion, and thermal behavior. The sampled processing times omit sensor-to-display latency. [CameraX output transforms](https://developer.android.com/media/camera/camerax/transform-output) · [Analysis output formats](https://developer.android.com/reference/androidx/camera/core/ImageAnalysis#OUTPUT_IMAGE_FORMAT_RGBA_8888)

The experiment with spatially balanced ORB keypoint allocation preserves the existing descriptor distance, scene coverage, competing-hypothesis, local appearance, and three-frame confirmation checks. It caps the number of selected features per 5 × 5 grid cell before descriptor computation. This reserves some keypoint budget for the surroundings even when the view contains a dense repeated pattern. The experiment had zero or intermittent confirmations near the TV edge, but reached Matched on 126/126 processed frames in a later stationary bookshelf sample. These different selections and capture runs do not isolate a causative feature-extraction improvement.

| Virtual camera sample | Accepted frames | Updates in Matched | Worker p50 / p95 |
| --- | ---: | ---: | ---: |
| Phase 2 rerun, TV edge | 21/150 | 11/150 | 93 / 176 ms |
| Same-stream YUV with Phase 2 matcher, TV edge | 19/129 | 9/129 | 108 / 196 ms |
| Same-stream RGBA with distributed experiment, new capture, TV edge | 0/132 | 0/132 | 98 / 267 ms |
| Same-stream RGBA with distributed experiment, bookshelf | 126/126 | 126/126 | 109 / 191 ms |
| Release build, browser-selected bookshelf point | 88/108 | 53/108 | 125.5 / 262 ms |

The release produced actual live marker updates after the browser selected a bookshelf point. It still dropped the marker when evidence was weak and was back in Checking match at the end of the run. Admission-to-main latency for this run was 141 ms p50 and 321 ms p95. These short samples are descriptive counts at processed frame times. They do not measure continuous uptime, and the Phase 2 TV selection remains unresolved. [Phase 2 camera rerun](data/phase3-camera-phase2-rerun.csv) · [Release camera decisions](data/phase3-camera-release.csv)

## Vision regression checks

The release keeps the Phase 2 adaptive scene-anchored matcher. The spatially distributed experiment gave fewer correct marker frames on the historical shelves and had a much higher p95 on the larger shelf set. The frozen thresholds and three-frame gate remain in use. Both methods reject the historical moved-duplicate failure clips. Pixel-identical replacement remains an observability limitation.

| Metric | Phase 2 adaptive, retained in Phase 3 | Phase 3 distributed experiment |
| --- | ---: | ---: |
| Synthetic localizations / marker frames | 216/240 / 162/240 | 216/240 / 162/240 |
| Legacy shelf localization / marker frames | 146/171 / 92/171 | 136/171 / 80/171 |
| Legacy negative clips with false highlights | 0/15 | 0/15 |
| Phase 2 held-out shelf localization / marker frames | 398/468 / 305/468 | 396/468 / 313/468 |
| Phase 2 held-out negative clips with false highlights | 0/20 | 0/20 |
| Phase 2 held-out shelf matcher p50 / p95, same run | 30.52 / 44.24 ms | 45.26 / 97.25 ms |
| Phase 2 held-out reacquisition, simulated cadence | 4/4 at 200 ms | 4/4 at 200 ms |
| Indistinguishable replacements, marker frames | 40/48 | 40/48 |

This is a regression run on previously used renders. No physical clips are in the benchmark. Build and install the vision instrumentation APK and run `tools/run-phase3-benchmarks.ps1 -Device emulator-5554`. [Synthetic experiment](data/phase3-synthetic-api37.csv) · [Legacy shelves](data/phase3-shelves-legacy-api37.csv) · [Phase 2 held-out shelves](data/phase3-shelves-heldout-api37.csv)

## Real browser and Android exchange

| Browser viewport | Input | Result |
| --- | --- | --- |
| 390 × 844 | Chromium touch | Captured image opened from Android's link. A revised point was confirmed. Android accepted and persisted the same x and y. |
| 1190 × 730 | Chromium mouse | A second link for the same immutable reference opened the same image. Android accepted and persisted the new point. |

The test compared the served PNG's compressed image data with the canonical photo saved by Android, and compared the coordinates in the real confirmation request with Android's saved point to better than 1e-8 in normalized units. The exact numbers and photo were kept local. The earlier link was revoked from Android before creating the next. A third exchange selected the bookshelf point on the installed release APK and opened the camera. The browser suite separately tests desktop zoom, layout resizing, touch mapping, letterbox exclusion, keyboard adjustment, expiry, revocation, and retry after server commit with a dropped response.

The HTTP suite uses real requests and tests setup authorization, recipient and sender capability separation, malformed photos and points, stale UUIDs and dimensions, interrupted uploads, one-winner concurrent confirmation, exact idempotency, removal of the photo after confirmation, and expiry. The server is scoped to loopback and holds data in memory. It works with ADB reverse transport for the debug APK. [Private exchange setup and lifecycle](PRIVATE-EXCHANGE.md)

Deleting the reference from the installed app removed the local photo and share record. An authenticated request using the prior recipient capability then returned HTTP 410 with `revoked`.

## Development checks

- Six JVM tests and thirteen emulator instrumentation tests passed, including both historical moved-duplicate failures and persisted pending revocation. Android lint reported zero errors (twelve app warnings and one vision warning).
- Two HTTP integration tests and two Chromium tests passed. The Node runtime service uses standard libraries. The Playwright development dependency audit reported zero advisories. The OSV Maven query returned zero advisories for 89 resolved Android runtime coordinates. Embedded OpenCV native components remain outside the Maven query. [OSV API](https://google.github.io/osv.dev/api/) · [Native dependency review](RESEARCH.md)
- APK Signature Scheme v2 and 16 KiB ZIP alignment passed. The build is 155,163,571 bytes. SHA-256 is `6c513a0408058ba6944ab746bb31f85bb7fe2fd0955e0d6de0ac4cd904895013`.

## Physical qualification

ADB detected only the emulator. The [physical smoke test](PHYSICAL-SMOKE-TEST.md) and [comprehensive rear-camera protocol](PHYSICAL-TEST.md) remain pending. None of the rendered or emulator cases count toward qualification.

| Physical gate | Result |
| --- | --- |
| Zero false highlights in 300 independent detectable negative clips | Pending, zero qualifying trials |
| At least 90% localization on supported positives | Pending |
| At least 70% correct marker uptime on supported positives | Pending |
| Reacquisition within 500 ms in at least 90% of applicable trials | Pending |

Phase 4 should first test rear cameras and independently built shelves across multiple ARM phones, with priority on moved duplicates and a mix of stationary textured and moving repeated regions. Use the observed scene-anchor and local-support rejection patterns to target availability work. Prototype remote transport only after consent, authentication, TLS, revocation, retention, abuse limits and security review are agreed. [Transport and storage requirements](PRIVATE-EXCHANGE.md#transport-and-lifecycle)
