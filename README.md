# THAT ONE

**Point from anywhere.** · 0.5.0-dev · Experimental

[Download the Phase 5 debug APK](https://github.com/bharat24082007-spec/THAT-ONE/releases/download/v0.5.0-dev/THAT-ONE-0.5.0-dev.apk) · [SHA-256 checksum](https://github.com/bharat24082007-spec/THAT-ONE/releases/download/v0.5.0-dev/THAT-ONE-0.5.0-dev.apk.sha256)

Capture or import a reference photo, tap a distinctive point, and aim the rear camera at the scene. A ring marks the point when successive frames agree. The ring disappears as soon as a processed frame fails validation, when tracking expires, or when the camera pauses.

A staging-configured build lets an authenticated sender share a temporary HTTPS link. The recipient opens it in a browser, adjusts the point, and confirms. Android checks the returned point against the saved photo and runs the normal reference quality check. The downloadable debug APK supports offline use and the USB loopback exchange. Build with your approved staging host and OIDC configuration to enable HTTPS sharing. [Staging setup](docs/STAGING.md) · [Loopback exchange](docs/PRIVATE-EXCHANGE.md)

When the camera needs more evidence, choose **Compare photo** to see the saved point and a close-up alongside the live preview. The comparison rings appear on the reference images. **Try automatic** returns to live matching with fresh confirmation.

| State | What you’ll see |
| --- | --- |
| Searching | The app is looking for a usable alignment. |
| Visual match found | The point and surrounding scene agree across fresh frames. The app shows a ring. |
| Checking match | The app needs more evidence and hides the ring. |
| Ambiguous match | The point and surrounding scene suggest different locations. The app hides the ring. |
| Target lost | After a match, several frames were rejected or the evidence expired. |

Start with a textured, flat subject such as a printed label. Select a distinctive corner or printed detail with visible surroundings, away from the image edge. The app keeps one photo and point in private app storage. Use **Delete photo** to clear the session and start again. OpenCV runs on the device without ARCore. A match indicates visual correspondence. An identical replacement can produce the same pixels as the original object.

## Build and install

Install Android SDK Platform 37, Build Tools 36.0.0, Platform Tools, and JDK 17. The checked-in Gradle 9.7.1 wrapper verifies its distribution checksum. The prototype targets Android 16 and can be installed on API 24 or later. The universal debug build bundles ARM and x86 OpenCV libraries. Use a rear camera for capture and relocation.

```powershell
.\gradlew.bat :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
.\gradlew.bat :app:testDebugUnitTest :vision:testDebugUnitTest :app:lintDebug :vision:lintDebug
.\gradlew.bat :vision:connectedDebugAndroidTest :app:connectedDebugAndroidTest
```

On macOS or Linux, use `./gradlew` in place of `.\gradlew.bat`. Connected tests require a booted emulator or authorized device. The signed debug APK is for sideloading.

## Project records

- [Architecture](docs/ARCHITECTURE.md)
- [Phase 5 exchange and security verification](docs/PHASE-5-RESULTS.md)
- [Private HTTPS staging and hosting comparison](docs/STAGING.md)
- [Research and dependency review](docs/RESEARCH.md)
- [Phase 4 camera and assisted recovery evidence](docs/PHASE-4-RESULTS.md)
- [Phase 3 verification and outstanding issues](docs/PHASE-3-RESULTS.md)
- [Phase 2 comparison and verification](docs/PHASE-2-RESULTS.md)
- [Phase 1 experiments and verification](docs/PHASE-1-RESULTS.md)
- [Phase 0 benchmarks](docs/BENCHMARK.md)
- [Ten-minute physical smoke test](docs/PHYSICAL-SMOKE-TEST.md)
- [Comprehensive rear-camera protocol](docs/PHYSICAL-TEST.md)
- [Phase 3 reference and point exchange plan](docs/PHASE-3-PLAN.md)
- [Remote transport design and controlled two-device plan](docs/REMOTE-TRANSPORT.md)
- [Third-party notices](app/src/main/assets/notices/THIRD-PARTY-NOTICES.txt)

Physical-device verification and the independent 300-clip reliability gate are pending.
