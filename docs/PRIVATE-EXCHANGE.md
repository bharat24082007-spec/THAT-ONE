# Private point exchange

Run the debug APK, Node.js 22.15 or newer, and ADB on a trusted workstation. Use an emulator or a phone authorized for USB debugging. The exchange server binds only to `127.0.0.1:8347`. This setup uses the workstation's Chrome or a browser on the same USB-connected test device. A second workstation or a remote internet browser cannot use the loopback link.

```powershell
node exchange/start.mjs
# In a separate terminal, install the debug APK and forward the USB connection.
adb -s <device> reverse tcp:8347 tcp:8347
```

1. In Android, use **Capture** or **Import photo**. Use a synthetic or explicitly authorized photo.
2. Choose **Share**. Read the consent text, enter the setup key shown in the server terminal, and confirm **Share photo**. The setup key authorizes creation only and is distinct from both link capabilities.
3. Use **Copy link**. Paste the link into a browser on the same test device. For desktop testing, transfer only the recipient link to the workstation clipboard using the authorized device tooling. For an emulator test operated by one person, that person can privately inspect the `link` field of the debug-only `no_backup/reference-share` record via `adb shell run-as com.thatone.app`. The same record contains the sender capability. Keep it off logs and shared screens.
4. Tap the photo, adjust the point if needed, and choose **Confirm point**. Android checks for the result while the reference screen is open. An unsuitable point shows guidance on Android. Revoke its link and start another to receive a replacement point.
5. Tap **Find**. The marker depends on fresh rear-camera analysis and the vision gate. If the camera needs more evidence, **Compare photo** shows the saved photo and a close-up alongside the live preview. Successful exchange establishes that the point reached the intended reference image.
6. Use **Revoke link** or **Delete photo** to remove access. If the service is unreachable Android keeps the revoke request pending and retries while the app is open. The server expires the link independently after 10 minutes. Shut the service down and use `adb -s <device> reverse --remove tcp:8347` after testing.

## Transport and lifecycle

The version 1 contract uses an immutable v4 UUID for the upright bitmap, width and height, finite JSON numbers for x and y in [0, 1] from the top left, and a distinct v4 operation ID. Browser input uses the rendered image rectangle, omitting letterbox margins. Android verifies the received reference ID and dimensions and runs the same point-quality path as a local tap.

The canonical photo is the Android bitmap encoded as PNG. The server rejects oversized, structurally invalid or unsupported images and discards ancillary metadata chunks outside its color whitelist. It checks the image dimensions and a content hash while the reference remains known. It keeps photos and points only in process memory. The reference photo is discarded immediately after point confirmation, revocation or expiry. The accepted point is retrievable by the sender until revocation, expiry or restart. The viewer can submit one point, retry the same operation with identical coordinates, or see that the operation has already completed. A competing operation yields a conflict. The server checks the record again after reading the submission body to serialize it with revocation. Unauthenticated requests cannot retrieve either photo or point.

The browser receives the viewer capability via a fragment and removes it from the address bar once the page loads. Reopen the original link after a reload. The sender capability is stored separately from the local photo in the app-private no-backup directory and is never embedded in the recipient URL. The service stores capability hashes and uses a separate key for viewer links. The HTML sets no-store, no-referrer and a restrictive content security policy, and loads no third-party resources. Diagnostic rows contain no link, image data, coordinates or identifiers. Someone who can already see the photo can still take a screenshot or copy it before revocation.

The debug manifest alone grants Internet access and allows cleartext only to loopback. There is no public host override. The service's startup terminal shows its ephemeral setup key for the operator. Do not use HTTP, the workstation setup key, or an ADB tunnel as a public production trust model. Before deployment, require HTTPS, authenticated sender authorization, per-principal rate and storage quotas, encrypted private object storage with expiry and deletion guarantees, token verifiers, atomic database transactions, backup and retention policies, secret-safe monitoring, threat modeling and review of consent and abuse handling. [Phase 3 design plan](PHASE-3-PLAN.md) · [Android network security config](https://developer.android.com/privacy-and-security/security-config) · [OWASP session management](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html)

## Checks

```powershell
cd exchange
npm ci
npm test
npm run test:browser
npm audit
```

The HTTP tests include capability separation, malformed payloads and images, uploads interrupted before the body completes, stale references, duplicate and concurrent operations, expiry, and revocation. Browser tests launch installed Chrome. Set `THAT_ONE_CHROME` to an explicit Chromium executable if needed. They check portrait touch input and zoomed desktop clicks, marker resizing, ignored letterboxing, image removal, keyboard selection, and retry when a server-committed submission loses its response.

See the [remote transport design](REMOTE-TRANSPORT.md) for the separate private HTTPS pilot and two-device rehearsal.
