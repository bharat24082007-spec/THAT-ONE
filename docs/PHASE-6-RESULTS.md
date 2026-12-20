# THAT ONE Phase 6 results

Version `0.6.0-dev` starts from `that-one-phase-5` at `4bd1e5a`. This experimental build covers offline capture and Find. The private pilot and physical camera qualification are pending.

## Screenshots

All camera photographs below came from the Android Emulator's virtual scene. Browser captures show the same synthetic photo. The onboarding photograph was generated separately.

| Android | Browser |
| --- | --- |
| [Home](screens/phase-6/01-home.png) · [Dark landscape at 1.5× text size](screens/phase-6/06-home-dark-landscape.png) | [Choose and adjust a point](screens/phase-6/12-browser-select.png) |
| [Viewfinder](screens/phase-6/02-capture.png) · [Reference selection](screens/phase-6/03-reference.png) | [Confirmation](screens/phase-6/13-browser-confirmed.png) |
| [Consent](screens/phase-6/07-consent.png) · [Waiting](screens/phase-6/08-waiting.png) · [Point received](screens/phase-6/09-point-received.png) | [Expired link](screens/phase-6/14-browser-expired.png) |
| [Automatic Find](screens/phase-6/04-find.png) · [Assisted comparison](screens/phase-6/05-compare.png) | [Unavailable photo](screens/phase-6/16-browser-unavailable.png) |
| [Revocation queued offline](screens/phase-6/10-revoke-pending.png) · [Revoked](screens/phase-6/11-link-revoked.png) · [Expired](screens/phase-6/15-link-expired.png) | |

The Android and browser identity uses a forest-green mark, cream and charcoal surfaces, and serif display headings. The [adaptive icon artwork](../app/src/main/res/drawable/ic_that_one_foreground.xml) and [onboarding photograph](../app/src/main/res/drawable-nodpi/onboarding_photo.webp) are in the source tree. The built-in ImageGen prompt requested a photorealistic editorial still life of a red enamel mug, stitched linen pouch, olive paperback and brass key on a warm workbench, lit by oblique sunlight, without text or graphics.

## Development verification

| Check | Result |
| --- | --- |
| Android JVM and lint | 10 tests passed. App and vision lint reported zero errors. Dependency update, target API, backup declaration and KTX suggestions remain. |
| Android API 37 instrumentation | 10 app and 6 vision tests passed. New coverage checks heading and point-selection accessibility actions, a 48 dp Find control, landscape, backgrounding, activity recreation, and deletion. |
| Installed Android | Camera permission denial and retry, capture, local point selection, Find, Compare, return to automatic mode, and deletion worked on an x86-64 API 37 emulator. The live Find screen was observed in its checking state. |
| Installed Android to desktop browser | USB loopback sent an emulator photo. Chrome selected, adjusted and confirmed a point without an account. Android received it and enabled Find. Removing ADB forwarding queued revocation. Reconnecting completed it. Advancing the fixture clock displayed expiry in Android and Chrome. |
| Installed Android HTTPS fixture | The isolated Android APK signed in through the test OIDC provider in Chrome, uploaded a photo and used the Android Share sheet. Chrome on the same emulator opened the link without a recipient account, adjusted the point and confirmed it. Android received the point. Both HTTPS services were reached through workstation ADB forwarding. |
| Loopback service and browser | 2 service tests and 3 Chromium tests passed, including the 320 px dark, 200% text keyboard journey. |
| Private HTTPS workstation fixture | 4 API tests and 3 Chromium tests passed. Tests covered certificate trust failures, identity boundaries, sender suspension, PKCE, refresh rotation, interruption, expiry, revocation and deletion. Chrome used a temporary test CA, removed from the workstation trust store after the run. |
| Package and security | 156,014,372 bytes universal APK, Android 7.0 minimum, target API 36. APK signature and 16 KiB ZIP alignment verified. The 64-bit native ELF load segments were 16 KiB compatible in inspection. Device runtime was 4 KiB. |
| Dependencies and licensing | Both npm audits reported zero advisories. The APK carries notices for OpenCV and its IPP and LLVM components, AndroidX, Kotlin, AppAuth, OkHttp and Okio. The staging runtime uses MIT-licensed jose. The test-only identity provider is MIT-licensed and Playwright Core is Apache-2.0. Native libraries account for about 91% of this universal APK. [Notices](../app/src/main/assets/notices/THIRD-PARTY-NOTICES.txt) |

The downloadable APK uses the normal Android system trust store and blocks cleartext. A release build with loopback fixture host values was rejected at configuration time. The opt-in rehearsal adds localhost trust and loopback allowances only to its debug build and cannot create a release variant. [Android network security configuration](https://developer.android.com/privacy-and-security/security-config) · [Android 16 KiB page sizes](https://developer.android.com/guide/practices/page-sizes)

### Emulator benchmarks

The existing vision tests produced [384 rendered-scene frames](data/phase6-synthetic-api37.csv) and [970 generated shelf frames](data/phase6-shelves-api37.csv). These runs exercise the unchanged matcher against fixture data. In the generated development shelf run, the live matcher localized 97 of 114 labeled positive frames and displayed the correct marker for 60 of 114. It showed zero markers on the 10 detectable negative clips and showed markers on 8 of 12 frames with indistinguishable replacements. Both applicable fixture reacquisition episodes recovered in 200 ms. See [benchmark procedure](BENCHMARK.md) for how to reproduce and summarize the runs.

## Hosted pilot

No approved host, provider tenant, test identities or two independently connected devices were available. The [private listener configuration and service unit](../staging/deploy/) are ready to fill in for an approved host. The [pilot checklist](STAGING.md#phase-6-pilot-deployment-checklist) covers hosted OIDC, verified Android App Links, certificate trust and renewal, sender suspension, firewall and overlay isolation, cross-network exchange, interrupted requests, deletion and shutdown. Each check still requires execution in that environment.

## Physical camera qualification

ADB found one x86-64 emulator and no authorized ARM phone. The ten-minute physical smoke test is pending. Automatic localization and assisted comparison require separate physical runs. The assisted run records correct alignment, time to alignment and confusing near matches. The four automatic qualification gates remain open.

| Physical gate | Evidence |
| --- | --- |
| Zero false highlights in 300 independent detectable negative clips | Pending. No physical clips collected. |
| At least 90% supported-case localization | Pending. No supported physical trials collected. |
| At least 70% correct marker uptime | Pending. No physical marker intervals recorded. |
| Reacquisition within 500 ms in at least 90% of applicable trials | Pending. No physical reacquisition trials collected. |

The existing scoring protocol also retains its p95 spatial error criterion and separate accounting for visually indistinguishable replacements. [Physical test protocol](PHYSICAL-TEST.md)

## Phase 7 release plan

1. Approve the private host, OIDC tenant, network enrollment, signer and devices. Finish the two-network pilot and verify App Links, trust and renewal, suspension, isolation, network loss and deletion. Exercise the service kill switch and document how to restore the approved configuration.
2. Run the ten-minute smoke test on authorized ARM hardware, including a 16 KiB runtime. Freeze the held-out physical trial manifest, complete all four physical gates and publish aggregate results. Run and report assisted comparison separately.
3. Complete manual TalkBack and large-text journeys on a compact and a large phone. Review installation and updates with the controlled signing key. Evaluate ABI-specific distribution to reduce download size.
4. Review pilot privacy and operator outcomes, remaining security and accessibility issues, and the complete release checklist before promoting a candidate beyond experimental status.
