# Phase 4 results

`v0.4.0-dev` is an experimental Android build. It adds assisted visual comparison without changing the Phase 2 adaptive scene-anchored matcher, its ambiguity checks, or its three-frame and freshness requirements.

## Automatic camera

Reinstalled the Phase 3 APK and captured the API 37 emulator's virtual room. Compared the Phase 3 and Phase 4 apps using the retained reference, a point near the bookshelf and a point near the TV. The samples were short, sequential, and subject to emulator load and the moving pattern on the virtual TV. They describe processed frames only. They do not measure continuous uptime, camera delivery before admission, or display presentation.

| Emulator sample | Accepted | Updates in Matched | Worker p50 / p95 | Admission to main p50 / p95 |
| --- | ---: | ---: | ---: | ---: |
| Phase 3 bookshelf | 26/33 | 0/33 | 398 / 732 ms | 422 / 740 ms |
| Phase 4 bookshelf | 30/48 | 0/48 | 291.5 / 528 ms | 330 / 559 ms |
| Phase 3 TV | 0/45 | 0/45 | 304 / 459 ms | 345 / 475 ms |
| Phase 4 TV | 0/27 | 0/27 | 447 / 936 ms | 496 / 938 ms |
| Phase 4 TV after returning from comparison | 0/25 | 0/25 | 288 / 411 ms | 318 / 486 ms |

Phase 4's TV runs chiefly rejected **scene anchor** and **local support**. The first run also rejected an ambiguity. The two Phase 4 TV runs vary enough to rule out a reliable end-to-end latency improvement from these samples. The bookshelf produced individual accepted decisions but never established a three-frame lock in either sample. Processing delays sometimes passed the existing 500 ms freshness boundary. Earlier Phase 3 runs did show a live bookshelf marker. Physical and sustained camera availability remain open. [Phase 3 results](PHASE-3-RESULTS.md)

Sanitized decision records contain only enum values and timing. [Phase 3 bookshelf](data/phase4-camera-phase3-bookshelf.csv) · [Phase 4 bookshelf](data/phase4-camera-phase4-bookshelf.csv) · [Phase 3 TV](data/phase4-camera-phase3-tv.csv) · [Phase 4 TV](data/phase4-camera-phase4-tv.csv) · [Phase 4 return to automatic](data/phase4-camera-phase4-return.csv)

The change reduces input copying by converting from a strided camera plane and reusing worker-owned grayscale buffers. The timings above include the matcher and must not be used to infer conversion speed alone. The separate conversion check compares direct and packed input paths on the same byte-identical crop, and the pixel regression verifies stride, nonzero plane offset, crop, and rotation. No detector or match threshold was tuned for these emulator runs. [CameraX analysis and backpressure](https://developer.android.com/media/camera/camerax/analyze)

| Isolated conversion on the same portrait crop | p50 | p95 |
| --- | ---: | ---: |
| Borrowed direct plane | 0.377 ms | 0.630 ms |
| Packed fallback | 1.601 ms | 2.665 ms |

The conversion test alternated paths for 60 measured runs each after warm-up. It times crop access, grayscale conversion and rotation with reused native buffers. This shows lower preprocessing cost for this emulator fixture. It excludes ORB, sensor capture, and UI.

The unchanged matcher reproduced Phase 2's development shelf results, with 97/114 correct localizations, 60/114 correct marker frames, and 0/10 detectable negative clips with a false highlight. The two historical moved-duplicate failure scenes also passed their dedicated regression test. The synthetic shelf runs provide continuity with Phase 2 and contribute no physical trials. [Phase 4 shelf regression rows](data/phase4-adaptive-shelf-smoke-api37.csv) · [Phase 2 results](PHASE-2-RESULTS.md)

## Assisted recovery

On the installed app, an uncertain TV view offered **Compare photo**. The panel showed the original upright photo and magnified saved point beside a continuing live preview. Visual inspection showed rings on both reference tiles with a clean live preview. A nine-second observation yielded zero automatic decision rows while the panel was open. The panel survived a trip to Home and return. System Back returned to automatic matching, which resumed analysis and stayed unconfirmed near that TV point. The panel is a visual cue for the operator. This run did not score a person's ability to find a physical object. [Assisted decision capture](data/phase4-camera-phase4-assisted.csv)

Unit tests verify that mode switches and lifecycle stops discard in-flight results, assisted mode cannot show a live marker, and three new automatic observations are necessary after resuming. They also cover stale and ambiguous evidence and the magnified region geometry for upright portrait and landscape references. The existing historical moved-duplicate instrumentation remains part of the regression suite.

## Development checks

Ten JVM tests and 15 emulator instrumentation tests passed. The existing clean-start app assertion initially saw the saved smoke-test reference and failed. All nine app instrumentation tests passed once rerun on a fresh install. Both lint checks reported zero errors, with 12 app warnings and one vision warning. Two HTTP tests and two real Chromium tests passed. The Node development-dependency audit reported zero advisories.

The debug APK passed v2 signature verification and 16 KiB ZIP alignment. SHA-256 is `145339958783d687c699009e5752dadff1e674f4b9fe6c825d6195cde5cb34c8`.

## Physical verification

No authorized physical phone was connected. Only the API 37 emulator was used. The [ten-minute smoke test](PHYSICAL-SMOKE-TEST.md) and [structured physical trials](PHYSICAL-TEST.md) remain pending. Emulator frames make no contribution to these denominators.

| Physical qualification gate | Status |
| --- | --- |
| Zero false highlights over at least 300 independent detectable negative clips | Pending, zero qualifying trials |
| At least 90% correct localization on supported positives | Pending |
| At least 70% correct marker uptime on supported positives | Pending |
| Reacquisition within 500 ms in at least 90% of applicable trials | Pending |

## Remote transport and Phase 5

The existing local exchange remains the development path. The new design specifies HTTPS, authenticated sender access, scoped recipient capabilities, storage and rate limits, authoritative expiry and revocation, deletion, monitoring without private payloads, and abuse controls. It includes a two-device USB rehearsal and a separate private HTTPS pilot pending transport and security review. [Remote transport design and two-device plan](REMOTE-TRANSPORT.md)

Phase 5 should run automatic and assisted tasks separately on authorized ARM phones. Start with real supermarket-style shelves, repeated packaging, small print, low light and autofocus changes. Measure worker latency and camera-to-screen timing independently and track loss by rejection reason before considering matcher changes. Use the two-device rehearsal to check point exchange and revocation while the private HTTPS pilot is reviewed.
