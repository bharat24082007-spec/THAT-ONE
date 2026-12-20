import { X509Certificate } from 'node:crypto';
import { mkdirSync, readFileSync } from 'node:fs';
import { isIP } from 'node:net';
import { dirname } from 'node:path';
import { httpsUrl, senderAuthenticator } from './auth.mjs';
import { createStaging } from './server.mjs';

function pilotHost(value) {
    const url = httpsUrl(value);
    const host = url.hostname;
    if (!/^[a-z0-9-]+(?:\.[a-z0-9-]+)+$/.test(host) || isIP(host) ||
        host.endsWith('.localhost') || host.endsWith('.invalid')) {
        throw new Error('Hosted pilot requires a DNS name');
    }
    return url;
}

function privateInterface(address) {
    if (isIP(address) === 6) return /^(fc|fd)/i.test(address);
    if (isIP(address) !== 4) return false;
    const [first, second] = address.split('.').map(Number);
    return first === 10 || (first === 172 && second >= 16 && second <= 31) ||
        (first === 192 && second === 168) || (first === 100 && second >= 64 && second <= 127);
}

function start() {
    const config = JSON.parse(readFileSync(process.argv[2], 'utf8'));
    const origin = pilotHost(config.origin);
    const issuer = pilotHost(config.issuer);
    const jwks = pilotHost(config.jwksUrl);
    if (origin.origin !== config.origin || origin.port || issuer.origin !== jwks.origin ||
        !privateInterface(config.bind) || (config.port ?? 443) !== 443 ||
        !Array.isArray(config.allowedSenders) ||
        config.allowedSenders.some(sender => typeof sender !== 'string' || !sender.trim()) ||
        !Array.isArray(config.androidFingerprints) || config.androidFingerprints.length === 0) {
        throw new Error('Invalid hosted pilot settings');
    }
    const capabilityKey = readFileSync(config.capabilityKey);
    const tls = { key: readFileSync(config.tlsKey), cert: readFileSync(config.tlsCert) };
    const leaf = new X509Certificate(tls.cert);
    const now = new Date();
    if (leaf.ca || !leaf.checkHost(origin.hostname) || leaf.validFromDate > now || leaf.validToDate <= now) {
        throw new Error('Check the HTTPS certificate and configured host');
    }
    const authenticate = senderAuthenticator({ ...config, allowedSenders: new Set(config.allowedSenders) });
    process.umask(0o077);
    mkdirSync(dirname(config.database), { recursive: true, mode: 0o700 });
    const server = createStaging({ ...config, tls, capabilityKey, authenticate,
        onFailure: route => console.error('Staging service internal failure in %s', route) });
    server.on('error', () => { console.error('Staging listener failed. Check interface and port.'); process.exitCode = 1; });
    server.listen(443, config.bind, () => console.log('Private HTTPS staging listener ready.'));
    for (const event of ['SIGINT', 'SIGTERM']) process.on(event, () => server.close());
}

try {
    start();
} catch {
    console.error('Staging startup failed. Check the private configuration, paths and key permissions.');
    process.exitCode = 1;
}
