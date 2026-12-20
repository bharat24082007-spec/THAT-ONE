# Private HTTPS staging

Phase 5 adds a separate service under `staging/`. The Phase 4 loopback service and its USB rehearsal are documented in [Private point exchange](PRIVATE-EXCHANGE.md). Run each service on its own port.

## Hosting comparison

Estimates are USD per month for a small pilot, checked December 2026. Taxes, domain registration, and operator time are separate.

| Option | Estimated cost | Operational trade-off |
| --- | --- | --- |
| Existing trusted workstation or VPS, private network, Auth0, SQLite | $0 incremental on an existing host. Budget about $6 for a 1 GiB Basic Droplet if a host is needed. Eligible personal tailnets and small Auth0 tenants can use free plans. | One service and one encrypted volume. SQLite commits point creation and photo removal together. The operator owns patching, certificate renewal, and host availability. [Droplets](https://www.digitalocean.com/pricing/droplets) · [Tailscale](https://tailscale.com/pricing) · [Auth0](https://auth0.com/pricing) |
| Supabase Auth, Postgres, private Storage, and the HTTPS broker | $0 within free limits, or $25 for Pro plus any separate broker hosting and overages. | Managed identity, database, and object lifecycle. The broker needs an adapter for this identity profile and a durable deletion worker if images are stored separately. Free projects can pause. [Supabase pricing](https://supabase.com/pricing) · [Production checklist](https://supabase.com/docs/guides/deployment/going-into-prod) |
| Managed Auth0 and VPS with managed PostgreSQL and private Spaces | Approximately $26 for the $6 VM, $15 database entry tier, and $5 object storage, subject to region and usage. | Managed database and independently scalable storage. Point and object changes span two systems, so build a deletion queue and reconcile restores. [Managed databases](https://www.digitalocean.com/pricing/managed-databases) · [Spaces](https://www.digitalocean.com/pricing/spaces-object-storage) |

Use the first option for the approved pilot. SQLite stores the temporary PNG bytes directly in an access-restricted database on an encrypted volume. Keep the volume out of backups, snapshots, sync folders, and crash dumps. There are no object URLs or separate object credentials. This design has one service instance and one failure domain.

## Workstation rehearsal

Install Node.js 24.14 or newer, npm, OpenSSL 3, Chrome or Edge, JDK 17, Android SDK 37, and ADB. If OpenSSL is outside PATH, set `THAT_ONE_OPENSSL` to its executable path. On Windows, Git's OpenSSL is one option.

```powershell
cd staging
npm ci
npm test
npm run test:browser
npm audit
npm run fixture
```

The fixture listens on workstation loopback only. It starts a disposable OIDC provider at `https://localhost:9443` and the exchange at `https://localhost:8443`. The developer-only sign-in accepts the synthetic user `fixture-sender` with a placeholder password. The process creates a short-lived test CA and server keys under the system temporary directory or `THAT_ONE_FIXTURE_DIR`. It prints the CA certificate path. Run the fixture on a trusted workstation for synthetic rehearsal only.

From the repository root, build and install the fixture APK on a disposable emulator.

```powershell
.\gradlew.bat :app:assembleDebug `
  '-PthatOneStagingOrigin=https://localhost:8443' `
  '-PthatOneOidcIssuer=https://localhost:9443' `
  '-PthatOneOidcClientId=that-one-android-fixture' `
  '-PthatOneOidcAudience=https://localhost:8443/api/sender' `
  '-PthatOneOidcAudienceParameter=resource'
adb -s <emulator> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <emulator> reverse tcp:8443 tcp:8443
adb -s <emulator> reverse tcp:9443 tcp:9443
adb -s <emulator> push "<fixture CA path>" /sdcard/Download/that-one-test-ca.crt
```

In the disposable emulator's Settings, install the test CA through **Security & privacy → More security & privacy → Encryption & credentials → Install a certificate → CA certificate**. The debug build accepts installed user trust anchors for `localhost`. Trust the same CA in the workstation browser's test environment if opening the link there. To run the browser suite with that trust store, point `THAT_ONE_TEST_TLS_DIR` at the directory containing `ca.crt`, `tls.crt`, and `tls.key`. Confirm a fresh device/browser rejects the new CA before adding trust. The localhost debug build uses a private-use callback scheme with PKCE. An approved pilot must verify the actual HTTPS host's Digital Asset Links association.

To keep an existing app installation separate, add `-PthatOneIsolatedDebug=true` to the Gradle command.

Use a synthetic photo. In THAT ONE, choose **Share → Sign in to share → Share photo → Share link**. Open the recipient URL in a separate browser, tap, adjust, and confirm. Return to the app and check the receipt. Try **Revoke link** and **Delete photo**. Reset the browser/test emulator state, remove the reverse mappings and the test CA, and stop the fixture after rehearsal. The workstation fixture uses loopback forwarding even when the sender and recipient run in separate clients.

## Approved private pilot

1. Provision an existing Linux host or a small VM only after owner approval. Use an encrypted data volume with no snapshot or backup schedule. Put the host and test devices on a restricted LAN or private overlay and allow inbound HTTPS only from enrolled clients. Choose a DNS name and certificate that Android and ordinary browsers can validate. A private overlay certificate such as a [Tailscale HTTPS certificate](https://tailscale.com/kb/1153/enabling-https) is one option. Disable public forwarding. Overlay enrollment applies to pilot connectivity. The recipient uses the ordinary browser and needs no THAT ONE or OIDC account.
2. In Auth0, create a Native public client with Authorization Code and Refresh Token grants, token endpoint authentication set to None, an exact allowed callback such as `https://exchange.example.net/oauth/callback`, and refresh token rotation. Disable public sign-ups for the pilot connection, invite only agreed sender accounts, and use the tenant's MFA policy. Register an API with an explicit HTTPS identifier, RS256, the RFC 9068 access-token profile, the `exchange:send` scope and offline access. Use a maximum five-minute API token lifetime and restrict the scope to invited senders. Keep the issuer's trailing slash where discovery includes it. [Native Android quickstart](https://auth0.com/docs/quickstart/native/android) · [RFC 9068 configuration](https://auth0.com/blog/jwt-access-tokens-profiles-now-in-ga/) · [Refresh token rotation](https://auth0.com/docs/secure/tokens/refresh-tokens/refresh-token-rotation)
3. Configure the server from a private directory outside the checkout. Use the exact values from the issuer's discovery, provision the user's immutable OIDC `sub` in `allowedSenders`, and add only the certificate fingerprint of the APK you will install. Generate the key file with `openssl rand -out /etc/that-one/capability.key 32`. Run as a dedicated unprivileged account with read access to configuration/TLS keys and exclusive read/write access to the encrypted data directory. Do not add a request logger or a recording proxy.

```json
{
  "origin": "https://exchange.example.net",
  "bind": "100.64.0.10",
  "port": 443,
  "issuer": "https://tenant.example.auth0.com/",
  "jwksUrl": "https://tenant.example.auth0.com/.well-known/jwks.json",
  "audience": "https://exchange.example.net/api/sender",
  "clientId": "<public native-client ID>",
  "allowedSenders": ["<invited sender subject>"],
  "androidFingerprints": ["<colon-delimited SHA-256 signing certificate fingerprint>"],
  "tlsKey": "/etc/that-one/https.key",
  "tlsCert": "/etc/that-one/https-fullchain.pem",
  "capabilityKey": "/etc/that-one/capability.key",
  "database": "/var/lib/that-one/exchange.sqlite"
}
```

4. Use `npm ci --omit=dev` in `staging/` and start `node start.mjs /etc/that-one/staging.json`. Keep both the `exchange/` and `staging/` source directories at the same relative paths. Use a supervisor with restart on failure. On Linux, grant the service `CAP_NET_BIND_SERVICE` for port 443 as needed. Renew certificates before expiry and restart the service to load the new chain. Stop the listener to suspend the exchange. To suspend one sender, remove its subject from the file and restart, then revoke its access at the provider. The changes deny all sender API calls for that identity. Already shared recipient links still expire independently.
5. Build the Android APK with the same origin, issuer, client ID, and audience using the Gradle properties shown above. Omit `thatOneOidcAudienceParameter` for Auth0. Use a controlled signing certificate and update `androidFingerprints` accordingly. Verify `GET /.well-known/assetlinks.json` via HTTPS and check the on-device association with `adb shell pm get-app-links com.thatone.app`. The callback filter covers only `/oauth/callback`. [Android App Links verification](https://developer.android.com/training/app-links/verify-applinks)
6. Follow the two-device authorization, exchange, and physical test plans in [Remote transport](REMOTE-TRANSPORT.md) and [Physical smoke test](PHYSICAL-SMOKE-TEST.md). Keep diagnostics aggregate and use synthetic or authorized inputs.

## Data and limits

- An invited sender uses browser-based OAuth Code + PKCE. The service validates RS256 signature, JWT access-token type, issuer, audience, client ID, allowed subject, scope and expiry. A bearer access token can be reused by its holder within its short lifetime. Sign-out clears the local sender session. Use the provider to revoke a compromised identity or refresh grant.
- A link can be opened by a recipient within ten minutes. Its capability goes in a URL fragment. The page removes the fragment and exchanges it over HTTPS for a path-scoped Secure, HttpOnly, SameSite=Strict cookie and an in-page CSRF nonce. Reopen the original link to start a new page session. A recipient can copy a photo while it is visible.
- Confirmation removes the PNG in the same database transaction that commits the point. The sender may retrieve the point until revocation or expiry. Revocation removes the image, coordinates and browser sessions immediately. Expiry denies reads even before the five-second cleanup pass. A tombstone retains the share ID, keyed owner identifier, expiry and state for up to ten minutes past expiry. Upload counters expire after an hour. The client retries the same share UUID and verifies the server receipt against the reference UUID and dimensions. Only one confirmation wins per share.
- Staging permits three live links per sender, 20 admitted upload attempts per sender per rolling hour, 9 MiB per attempted upload, edges up to 1440 px, 48 MiB of aggregate photo bytes, and 512 live or tombstone rows. Request, socket, session and concurrent upload limits bound smaller resources. Failed or interrupted admitted uploads still count. Android keeps a queued revocation across restarts and processes it while the app is open and connected.
- SQLite secure deletion covers application rows and database pages. Crash-recovery journals can temporarily contain old pages. Filesystem copies, device screenshots, and forensic erase on SSDs are outside that guarantee. Use an encrypted, non-backed-up volume and monitor disk capacity. The single-node service has no high availability or independent abuse monitoring.
