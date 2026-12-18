# THAT ONE

**Point from anywhere.** · 0.3.0-dev · Controlled experimental prototype

[Download the Phase 3 debug APK](https://github.com/bharat24082007-spec/THAT-ONE/releases/download/v0.3.0-dev/THAT-ONE-0.3.0-dev.apk) · [SHA-256 checksum](https://github.com/bharat24082007-spec/THAT-ONE/releases/download/v0.3.0-dev/THAT-ONE-0.3.0-dev.apk)

Capture or import a reference photo, tap a distinctive point, and aim the rear camera at the scene. A ring marks the point when successive frames agree. The ring disappears as soon as a processed frame fails validation, when tracking expires, or when the camera pauses.

The debug build can also share the reference with a browser via a private loopback service. The recipient chooses a point and confirms it. Android verifies the returned point against the saved reference before opening the camera. [Private exchange setup](docs/PRIVATE-EXCHANGE.md)

| State | What you’ll see |
| --- | --- |
| Searching | The app is looking for a usable alignment. |
| Visual match found | The point and surrounding scene agree across fresh frames. The app shows a ring. |
| Checking match | The app needs more evidence and hides the ring. |
| Ambiguous match | The point and surrounding scene suggest different locations. The app hides the ring. |
| Target lost | After a match, several frames were rejected or the evidence expired. |

Start with a textured, flat subject such as a printed label. Select a distinctive corner or printed detail with visible surroundings, away from the image edge. The app keeps one photo and point in private app storage. Use **Delete photo** to clear the session and start again. OpenCV runs on the device without ARCore. A match indicates visual correspondence. An identical replacement can produce the same pixels as the original object.

## Build and install

Install the Android SDK Platform 37, Build Tools 36.0.0, and Platform Tools. The checked-in Gradle 9.7.1 wrapper verifies its distribution checksum. This checkpoint used JDK 25 to run Gradle and targets JVM 17 bytecode. The prototype targets Android 16 and can be installed on API 24 or later. The universal debug build bundles ARM and x86 OpenCV libraries. Use a rear camera for capture and relocation.

```powershell
.\gradlew.bat :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
.\gradlew.bat :app:testDebugUnitTest :vision:testDebugUnitTest :app:lintDebug :vision:lintDebug
.\gradlew.bat :vision:connectedDebugAndroidTest :app:connectedDebugAndroidTest
```

On macOS or Linux, use `./gradlew` in place of `.\gradlew.bat`. Connected tests require a booted emulator or authorized device. The signed debug APK is for sideloading.

## Project records

- [Architecture](docs/ARCHITECTURE.md)
- [Research and dependency review](docs/RESEARCH.md)
- [Phase 3 verification and outstanding issues](docs/PHASE-3-RESULTS.md)
- [Phase 2 comparison and verification](docs/PHASE-2-RESULTS.md)
- [Phase 1 experiments and verification](docs/PHASE-1-RESULTS.md)
- [Phase 0 benchmarks](docs/BENCHMARK.md)
- [Ten-minute physical smoke test](docs/PHYSICAL-SMOKE-TEST.md)
- [Comprehensive rear-camera protocol](docs/PHYSICAL-TEST.md)
- [Phase 3 reference and point exchange plan](docs/PHASE-3-PLAN.md)
- [Third-party notices](app/src/main/assets/notices/THIRD-PARTY-NOTICES.txt)

Physical-device verification and the independent 300-clip reliability gate are pending.
