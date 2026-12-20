# THAT ONE

**Take a photo. Share a point. Find the spot.**

Take or choose a photo, share it so someone can point to a detail, then find that detail in the original scene with your rear camera. You can also choose a point yourself and find it offline.

**0.6.0-dev · Experimental Android build**

[Release and downloads](https://github.com/bharat24082007-spec/THAT-ONE/releases/tag/v0.6.0-dev) · [APK](https://github.com/bharat24082007-spec/THAT-ONE/releases/download/v0.6.0-dev/THAT-ONE-0.6.0-dev.apk) · [SHA-256 checksum](https://github.com/bharat24082007-spec/THAT-ONE/releases/download/v0.6.0-dev/THAT-ONE-0.6.0-dev.apk.sha256)

The downloadable APK is for offline evaluation. Remote sharing requires a build configured for the private pilot and an invited sender account. Recipients choose a point in their browser without an account.

- [Installation, privacy, troubleshooting and demo](docs/GETTING-STARTED.md)
- [Phase 6 results, screenshots and Phase 7 plan](docs/PHASE-6-RESULTS.md)
- [Private HTTPS pilot configuration](docs/STAGING.md) · [Two-device test plan](docs/REMOTE-TRANSPORT.md)
- [USB rehearsal](docs/PRIVATE-EXCHANGE.md)
- [Physical smoke test](docs/PHYSICAL-SMOKE-TEST.md) · [Physical qualification protocol](docs/PHYSICAL-TEST.md)
- [Architecture](docs/ARCHITECTURE.md) · [Research](docs/RESEARCH.md) · [Third-party notices](app/src/main/assets/notices/THIRD-PARTY-NOTICES.txt)
- [Phase 5 verification](docs/PHASE-5-RESULTS.md) · [Phase 4 camera evidence](docs/PHASE-4-RESULTS.md)

## Build from source

Install JDK 17, Android SDK Platform 37, Build Tools 36.0.0, and Platform Tools. Use JDK 17 for Gradle. The checked-in Gradle wrapper verifies its distribution checksum.

```powershell
.\gradlew.bat :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
.\gradlew.bat :app:testDebugUnitTest :vision:testDebugUnitTest :app:lintDebug :vision:lintDebug
.\gradlew.bat :app:connectedDebugAndroidTest :vision:connectedDebugAndroidTest
```

Use `./gradlew` on macOS or Linux. Connected tests require a booted emulator or authorized phone. See [staging](docs/STAGING.md) for Node and browser checks. The signed debug APK supports Android 7.0 and newer. The hosted pilot and physical camera qualification remain pending.
