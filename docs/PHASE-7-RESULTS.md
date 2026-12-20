# THAT ONE 0.7.0-dev release decision

The Phase 7 checkpoint starts from [that-one-phase-6 at 8e3e011](https://github.com/bharat24082007-spec/THAT-ONE/tree/that-one-phase-6). Changes are limited to versioning, optional ABI-specific packaging, keyboard and accessibility point movement after a rejected choice, test isolation, and release documentation. Capture → Share → Point received → Find and the separate assisted comparison workflow remain the product flows.

| Use | Decision | Scope |
| --- | --- | --- |
| Offline experimental evaluation | Approved | Use the local experimental APKs for controlled evaluation. Review the compatibility and physical gates below. |
| College project demonstration | Approved with scope | Use approved test photos and a controlled offline or USB rehearsal. Present camera results as development observations. |
| Private remote-sharing pilot | Pending | The deployment package and localhost fixture are available. Qualify the approved host, signer, identity provider and two independently connected phones together. |
| Public production deployment | Withheld | Physical, hosted, accessibility and distribution gates are open. This is a local experimental checkpoint. |

## Development verification

| Gate | State | Evidence |
| --- | --- | --- |
| Starting checkpoint | Passed | Clean checkout and remote main matched `8e3e011bd6fdb1a8720cbf8b2c231a837a9d6940`. The annotated Phase 6 checkpoint and version tags peeled to that commit. |
| Android JVM and lint | Passed | 10 app/vision JVM tests. Lint reported 0 errors and 19 warnings across the two modules. |
| Android app instrumentation | Passed | The final candidate passed 10 tests on API 37 and 10 on API 35 with 16 KiB pages. Phase 6 passed 10 tests after a retry on a clean install. One prior attempt assumed the emulator had no saved reference. The test now saves, clears and restores its state before exercising the empty workspace. |
| Vision instrumentation and rendered benchmarks | Passed | Six vision tests passed on API 37. Phase 6 reran 384 synthetic and 970 generated shelf frames. See below for the camera fixture outcomes. |
| HTTP exchange and recipient browser | Passed | 2 service tests and 3 Chromium tests. These cover authority separation, confirmation retry, expiry and revocation, mouse, touch, keyboard, and 200% text in a 320 px viewport. |
| HTTPS exchange and recipient browser | Passed on localhost | 4 API and 3 Chromium tests covered TLS verification, OIDC Code + PKCE, refresh rotation, sender and recipient boundaries, storage limits, suspension, retries, expiry, revocation and deletion. The initial Windows run lacked OpenSSL on PATH. After it was configured, browser attempts using the fixture pin hit an antivirus block page. The suite passed with a disposable localhost CA trusted by Chrome. The CA and its temporary files were removed afterward. |
| Audits and build isolation | Passed | Both npm audits reported 0 advisories. A non-rehearsal release configured with localhost was rejected. The rehearsal profile exposed no release task. |
| Android install, permission, upgrade and deletion | Passed in emulator | Denied camera access then granted it on retry. Captured a virtual scene, saved a point, force-stopped and relaunched. Same-signer updates preserved the stored photo, point and camera permission. Deletion is covered by instrumentation. |
| Android large text, orientation and keyboard | Passed in emulator and browser | Inspected the reference screen and Find control at 200% font size in portrait and landscape. Automated coverage exercised headings, touch target size, rotation, backgrounding and activity recreation. The point-action regression checked that movement continues after an invalid selection. Chromium also exercised keyboard adjustment and confirmation. |
| Manual TalkBack | Partial | TalkBack bound to the emulator and the app was exercised with it enabled. End-to-end spoken feedback and manual journeys on representative compact and large phones remain pending. |
| Installed app to browser over USB and HTTPS fixture | USB passed. Android HTTPS repeat pending. | Android sent a synthetic photo over ADB loopback. The workstation browser selected, adjusted and confirmed a point. Android showed Point received, opened Find and switched through Compare. Disconnecting queued revocation, reconnecting completed it, and the photo stayed deleted after process restart. The Phase 7 Android HTTPS fixture built successfully. The workstation HTTPS browser and OIDC regression passed. The installed Android HTTPS exchange was previously tested in Phase 6 and was not rerun end to end in Phase 7. |

### Unsuccessful runs

The first Phase 6 connected run lost its ADB emulator. The rerun on a read-only emulator instance reached the app tests and failed the empty-workspace assertion on a device with a saved reference. A direct run on the installed Phase 6 APK with an empty workspace passed all 10 app tests. The test setup change addresses that dependence on preinstalled data. The Android 7.0 image lacked getconf, and the initial smoke command stopped there. Its retry used the kernel page-size field and completed the native test. One candidate instrumentation attempt also hit an existing emulator UiAutomation registration conflict. An emulator reboot resolved it. Early point-navigation regression attempts failed while the test awaited the wrong rejection message for the blue fixture. The initial HTTPS failures and the trusted-browser rerun are recorded above.

### Generated camera evidence

The live matcher reproduced 97/114 correct localizations and 60/114 correct displayed frames in the development shelf fixtures. It showed no marker in 10 detectable negative clips and showed markers on 8/12 frames with indistinguishable same-pose replacements. Both applicable fixture reacquisition episodes recovered in 200 ms. The displayed marker's p95 error was 0.61 px. The observed fixture rates of 85.1% localization and 52.6% uptime are below the numerical thresholds used for the supported physical cases. The rendered scenes have a different test population and do not close any physical gate.

## Packages and Android compatibility

All candidates declare minimum Android 7.0 (API 24), target API 36 and version code 8. Each passed APK signature verification and 16 KiB ZIP alignment. The split APKs contained the same native library bytes as the corresponding ABI in the universal APK. Every inspected ARM64 and x86-64 native library had at least 16 KiB ELF load alignment. OpenCV and libc++ for the 32-bit ABIs retain 4 KiB ELF load alignment.

| Candidate | APK bytes | Distribution |
| --- | ---: | --- |
| Universal | 156,202,454 | Local experimental APK |
| x86-64 | 71,708,941 | Local experimental APK. About 54% smaller than universal. |
| ARM64 | 39,350,540 | Package inspected. Physical runtime pending. |
| ARMv7 | 31,091,578 | Package inspected. Runtime pending. |
| x86 | 57,584,818 | Installed and launched on the API 24 emulator. |

| Gate | State | Evidence |
| --- | --- | --- |
| API 37 x86-64 4 KiB | Passed | Final x86-64 APK installed and passed the app suite. Native vision ran on the same API 37 x86-64 emulator. |
| 16 KiB execution | Passed on x86-64 emulator | The Android 15 guest reported 16384 from getconf. The final universal APK installed and passed the app suite, including native point quality checks. The native OpenCV identity and unrelated-image regression passed on the same guest. Physical ARM64 runtime remains pending. |
| Minimum Android 7.0 and broader version coverage | Passed on Android 7.0 emulator | The x86 APK installed and opened on API 24. The native matching regression passed and the kernel reported 4 KiB pages. API 35 and 37 were exercised separately. ARM and other Android versions remain pending. |
| Upgrade and signing | Experimental upgrade passed | Phase 6 to Phase 7 and universal to x86-64 updates preserved the synthetic workspace. A differently signed APK was rejected. A pilot signer is pending. |
| GitHub publication and downloaded SHA-256 | Pending owner approval | GitHub CLI confirmed the repository and owner permissions. The Phase 7 commit, annotated tags, APKs and checksums are available locally. Remote publication and artifact-download verification require approval. |

## Physical Android qualification

ADB exposed emulators only. Both [physical smoke](PHYSICAL-SMOKE-TEST.md) and [full qualification](PHYSICAL-TEST.md) are pending. No physical samples were collected.

| Gate | State |
| --- | --- |
| Zero false highlights in at least 300 independent detectable negative clips | Pending |
| At least 90% supported-case localization | Pending |
| At least 70% correct marker uptime | Pending |
| p95 spatial error within 1.25% of frame width, equivalent to 8 px at 640 px | Pending |
| Reacquisition within 500 ms in at least 90% of applicable trials | Pending |
| Separate scoring of indistinguishable replacements | Pending |
| Separate assisted comparison scoring, including alignment time and near-match confusion | Pending |
| Sustained 20-minute runs, thermals, end-to-end camera-to-screen p50/p95 and native memory | Pending |

## Hosted private pilot

The [deployment guide](STAGING.md#pilot-deployment-checklist), example settings and systemd unit are available. There was no approved pilot host, certificate/domain, identity-provider tenant, signer or pair of independently connected phones. No hosted service was deployed.

| Gate | State on approved hosted infrastructure |
| --- | --- |
| Invited sender OIDC sign-in, callback and verified Android App Links | Pending |
| Trusted HTTPS chain, expiry monitoring and renewal drill | Pending |
| Two authorized phones on independent networks, with sender and recipient authorization | Pending |
| Interrupted upload, confirmation, polling and deletion recovery | Pending |
| Link expiry and revocation, photo and point removal, and encrypted-volume retention | Pending |
| Storage limits, sender suspension and operator shutdown | Pending |
| Network isolation and privacy-preserving diagnostics across server and infrastructure | Pending |

Resume qualification when the owner supplies authorized physical devices, an approved host and network, OIDC tenant and test identities, and the pilot signing arrangement. Use independent physical clips, keep raw footage and private records local, and publish aggregate results only.
