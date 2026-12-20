# Install and try THAT ONE

## Install on Android

1. Download **THAT-ONE-0.7.0-dev.apk** and **THAT-ONE-0.7.0-dev.apk.sha256** supplied with this experimental checkpoint. Use an Android 7.0 or newer phone with a rear camera.
2. On your computer, run `Get-FileHash .\THAT-ONE-0.7.0-dev.apk -Algorithm SHA256` in PowerShell. On Linux use `sha256sum THAT-ONE-0.7.0-dev.apk`. On macOS use `shasum -a 256 THAT-ONE-0.7.0-dev.apk`. Compare the full digest with the downloaded checksum before installing.
3. Open the APK on your phone. If prompted, allow installs from the app you use to open it. Turn that permission off when you finish. With ADB on an authorized test phone, you can also run `adb install -r THAT-ONE-0.7.0-dev.apk`.
4. Open **THAT ONE**. Choose a photo from your library or allow camera access when prompted.

See [installation and compatibility](INSTALLATION.md) for APK options and update instructions.

## Reproduce the demo

1. Put a textured printed label on a carton or flat surface. Use even light and keep a few distinct objects in view.
2. Take a photo. Tap a distinctive, sharply focused corner away from the edge. For a two-person rehearsal, share the test photo through the [USB](PRIVATE-EXCHANGE.md) or [private HTTPS](STAGING.md#workstation-rehearsal) setup. In the recipient browser, tap one location, adjust it once and confirm. Return to the app and wait for **Point received**.
3. Choose **Find point** and aim the rear camera at the original scene. Hold still briefly. When the app finds a match, the ring marks the detail. Cover it, then uncover it and observe the response. For formal camera scoring, use the [physical protocol](PHYSICAL-TEST.md).
4. Move away from the scene and choose **Compare photo**. Use the saved overview and close-up to line up the live image. **Try automatic** restores live checking.
5. Turn off the link if you shared one, then delete the saved photo. Reopen the app to confirm deletion.

See the [two-device demonstration](TWO-DEVICE-DEMO.md) if you are rehearsing with a recipient.

## Privacy

The app keeps one saved photo and point on this phone. Automatic Find and Compare run on the phone. With a configured sharing build, choosing **Share photo** sends an upright, metadata-stripped copy to the private service. Anyone who can reach the service and has the link can view or copy it and send one point. The link expires after 10 minutes. The service removes the photo after confirmation, expiry or revocation. It keeps the point until expiry or revocation so the sender can retrieve it. Deleting your saved photo also queues revocation if the service is unreachable. A photo copied by a recipient remains in their possession. See [staging data and limits](STAGING.md#data-and-limits).

## Troubleshooting

| When you see | Try this |
| --- | --- |
| Camera permission requested | Allow access while using the app, or open Android app settings and enable Camera. You can choose a saved photo without granting camera access. |
| A point cannot be saved | Choose a distinct printed detail farther from the edge. Use even light, steady the phone and let the camera focus before retaking the photo. |
| The ring disappears | Include recognizable details around the original point. If the camera still cannot line up, use **Compare photo**. |
| Share photo is missing | Use the approved pilot build or follow the USB rehearsal instructions to build a local test APK. |
| Link expired or turned off | Ask the sender for a new link. If you refreshed a valid recipient page, reopen the original link. |
| Link revocation pending | Reconnect and open THAT ONE. For HTTPS sharing, sign back in if requested so the app can finish. |
| Android rejects the APK update | A prior build may have a different signing key. Keep it if you need its saved photo. Use a separate test device or ask the build owner for a matching-key update. |

## Known limitations

Automatic Find works best on a sharp, well-lit, textured detail in its original surroundings. Motion blur, glare, occlusion, changes in viewpoint and moved objects can prevent a match. Identical objects in the same pose may look the same to the camera. Take another photo when the scene has changed or use **Compare photo** to align it yourself. Compare provides a saved image and close-up for manual alignment. The experimental download supports offline evaluation. Remote use requires the approved pilot build and environment.
