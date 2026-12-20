// Interactive workstation-only test identity. Never use this provider as a shared identity service.
import { randomBytes } from 'node:crypto';
import { mkdirSync, mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';
import { getCACertificates, setDefaultCACertificates } from 'node:tls';
import { senderAuthenticator } from './auth.mjs';
import { certificates, clientId, identityFixture, listen, readCertificates, senders } from './fixture-support.mjs';
import { createStaging } from './server.mjs';

const directory = process.env.THAT_ONE_FIXTURE_DIR
    ? resolve(process.env.THAT_ONE_FIXTURE_DIR) : mkdtempSync(join(tmpdir(), 'that-one-fixture-'));
mkdirSync(directory, { mode: 0o700, recursive: true });
const tls = process.env.THAT_ONE_TEST_TLS_DIR ? readCertificates(process.env.THAT_ONE_TEST_TLS_DIR) : certificates(directory);
setDefaultCACertificates([...getCACertificates(), tls.ca.toString()]);
const origin = 'https://localhost:8443';
const identity = await identityFixture({ tls, origin, port: 9443, androidFixture: true });
const stage = createStaging({
    origin, tls, database: ':memory:', capabilityKey: randomBytes(32),
    authenticate: senderAuthenticator({ issuer: identity.issuer, jwksUrl: identity.discovery.jwks_uri,
        audience: identity.audience, clientId, allowedSenders: new Set(senders) }),
});
await listen(stage, 8443);
console.log('Workstation HTTPS fixture ready on ports 8443 and 9443. Test CA is %s.',
    join(process.env.THAT_ONE_TEST_TLS_DIR ?? directory, 'ca.crt'));
for (const event of ['SIGINT', 'SIGTERM']) {
    process.on(event, () => { stage.close(); identity.server.close(); });
}
