# Installation and compatibility

Use the APK and matching checksum supplied with the 0.7.0-dev checkpoint for offline evaluation. Choose the universal APK if you are unsure. A CPU-specific APK contains the same app and only the native libraries for the CPU named in the filename. Use `adb shell getprop ro.product.cpu.abilist` on an authorized test device to check. Android 7.0 (API 24) is the declared minimum. A rear camera is required for capture and live Find. See the [verification report](PHASE-7-RESULTS.md) for Android versions and runtimes that were exercised.

Download the APK and its matching `.sha256` file. On Windows, use `Get-FileHash <filename> -Algorithm SHA256`. On Linux use `sha256sum <filename>`. On macOS use `shasum -a 256 <filename>`. Compare the full value with the checksum. Open the APK on the phone. If Android asks to allow installs from the app that opened the file, grant that permission for the installation and turn it off afterward. Open **THAT ONE**. Allow Camera when capturing or use **Choose a photo** without camera access.

An update can preserve a saved reference when the installed app and the new APK use the same application ID and signer, and Android accepts the new version code. With ADB, use `adb install -r <filename>`. If the signer is different, use a separate test device or obtain an APK signed by the same owner. Uninstalling deletes the app's local data. Close any active sharing link before uninstalling a sharing build.

## Build and check the packages

Run the checked-in Gradle wrapper with JDK 17 and Android SDK 37. A normal `:app:assembleDebug` builds the universal debug APK. The opt-in assembly below builds a universal APK and standalone packages for the four included native ABIs.

```powershell
.\gradlew.bat :app:assembleDebug '-PthatOneAbiSplits=true'
Get-ChildItem app/build/outputs/apk/debug/*.apk
apksigner verify --verbose --print-certs <filename>
zipalign -c -P 16 -v 4 <filename>
```

Use Build Tools 36.0.0 or newer for those checks. Verify the manifest and ABI list with `aapt dump badging <filename>`. Verify native ELF load segments separately from ZIP entry alignment. A compatible device test reports the page size with `adb shell getconf PAGE_SIZE` and exercises a native matching operation. [Android 16 KiB compatibility guide](https://developer.android.com/guide/practices/page-sizes)

The offline assets use the existing experimental signer. The private pilot requires an owner-controlled release signer and its configured certificate fingerprint. Keep all signing keys and private pilot settings outside the checkout. See [private pilot packaging and deployment](STAGING.md#pilot-deployment-checklist).
