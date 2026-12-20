# Phase 5 verification

Version 0.5.0-dev adds a private HTTPS exchange. The service, pilot setup, identity provider configuration, and estimated costs are in [Private HTTPS staging](STAGING.md). The repository checkpoint starts from Phase 4 at `f5e2b71`.

## Exchange scope

| Verification | Result |
| --- | --- |
| Loopback HTTP exchange | Passed the existing service and Chromium suites. |
| Two-device USB rehearsal | Pending. ADB listed an Android emulator only. |
| Workstation HTTPS staging | Passed on an API 37 Android sender and real Chrome recipient on the same emulator, with ADB forwarding to the workstation. The sender signed in, uploaded, shared via the Android chooser, and received the browser's adjusted point after confirmation. The on-device quality check accepted the point. The service and desktop Chrome suites also passed. |
| Private network HTTPS exchange | Pending an approved pilot network and enrolled devices. |
| Cross-network remote exchange | Pending two independently connected devices and approved infrastructure. |
| Physical camera relocation | Pending an authorized rear-camera phone and a physical target. |

The private pilot uses a dedicated HTTPS listener, an OIDC sender allowlist, and temporary in-database photo storage on a private encrypted volume. The contained test identity provider exercised the code and PKCE flow and refresh rotation. The emulator used an installed test CA and a debug-only callback scheme. The hosted provider, verified domain association, certificate renewal, and network isolation still need qualification on the selected pilot host. No paid hosting or public service deployment was used.

## Security and browser checks

| Area | Verified result |
| --- | --- |
| Authentication and authorization | Signed access tokens were required. Missing or invalid tokens, ID tokens, incorrect issuer/audience/client/scope, unlisted subjects and cross-account reads or revocation were denied. A receiver session could fetch only its share. |
| Lifetime and revocation | Expired and revoked links were denied. Revoking a pending share prevented a later upload with that ID from publishing. The browser cleared the photo after it learned of revocation. |
| Replay and concurrency | Upload retries returned the same link across a process restart. Two concurrent confirmations yielded one winner. The identical point operation could be retried and a changed payload conflicted. OIDC authorization code replay and reuse of a rotated refresh token were denied. |
| Reference and coordinates | A stale reference UUID or mismatched dimensions conflicted. Real Chrome exercised portrait touch and landscape desktop selection, resizing, zoom, ignored letterboxing, adjustment, keyboard selection, and browser confirmation. The submitted point matched the intended normalized coordinates within 0.01 in both axes for the resize and zoom checks. Android instrumentation covered all eight JPEG EXIF orientations. |
| Upload limits and interruption | Oversized, malformed, and digest-mismatched uploads were rejected. An interrupted body created no photo. A subsequent publish could succeed. The suite enforced active share, aggregate photo storage, and upload-attempt budgets. A browser retried the identical point after discarding the committed confirmation response. The Android app completed a queued revocation after losing its ADB route, restarting, and reconnecting. |
| TLS trust | The HTTPS client rejected an unknown CA and a hostname mismatch. Chrome used the temporary CA through the workstation trust store for the browser suite. The HTTPS service retains ordinary TLS validation and negotiates TLS 1.3 where available. |
| Deletion | Confirmation nulled the photo. Revocation removed reference metadata, point data and recipient sessions. Tests checked database rows, disappearance of sampled image bytes and the point operation ID from the database file, expiry cleanup, absence of the rollback journal after commit, and successful restart. This is application and SQLite-page verification. Filesystem, screenshot and backup behavior are covered by the [deployment storage restrictions](STAGING.md#data-and-limits). |

The final checks include four staging HTTPS API tests, three staging Chromium tests, two loopback API tests, two loopback Chromium tests, ten Android JVM tests, and fifteen API 37 instrumentation tests. Android app and vision lint completed with zero errors. Both Node package audits reported zero advisories. The repository and release carry aggregate results. Test certificates, local databases, photo fixtures used during manual rehearsal, credentials, links and device diagnostics stay outside the published files.

## Offline vision

**Automatic localization.** Existing tracking, camera geometry, and ambiguity regressions passed in the Android test suites. Physical automatic localization remains unqualified.

**Assisted recovery.** The comparison and mode-switch regression tests passed. Physical assisted recovery remains unqualified and should be scored separately. [Ten-minute physical smoke test](PHYSICAL-SMOKE-TEST.md) · [Physical trial protocol](PHYSICAL-TEST.md)

## Phase 6

1. Run the USB rehearsal, then qualify the same build on two independently connected phones with an approved private HTTPS host. Verify certificate renewal and real domain association, sender session suspension, interruption recovery, and deletion with the chosen encrypted volume configuration.
2. Measure automatic localization and assisted recovery separately on authorized physical targets, including near-duplicates and cases where the correct target has moved or disappeared.
3. Review consent and abuse reporting before widening access. Exercise operator shutdown, load and retention limits, and alerting based on aggregate outcomes.
