import { mkdirSync, readFileSync } from 'node:fs';
import { dirname } from 'node:path';
import { senderAuthenticator } from './auth.mjs';
import { createStaging } from './server.mjs';

function start() {
    const config = JSON.parse(readFileSync(process.argv[2], 'utf8'));
    const capabilityKey = readFileSync(config.capabilityKey);
    const tls = { key: readFileSync(config.tlsKey), cert: readFileSync(config.tlsCert) };
    const authenticate = senderAuthenticator({ ...config, allowedSenders: new Set(config.allowedSenders) });
    process.umask(0o077);
    mkdirSync(dirname(config.database), { recursive: true, mode: 0o700 });
    const server = createStaging({ ...config, tls, capabilityKey, authenticate,
        onFailure: route => console.error('Staging service internal failure in %s', route) });
    server.on('error', () => { console.error('Staging listener failed. Check interface and port.'); process.exitCode = 1; });
    server.listen(config.port ?? 8443, config.bind ?? '127.0.0.1', () => console.log('Private HTTPS staging listener ready.'));
    for (const event of ['SIGINT', 'SIGTERM']) process.on(event, () => server.close());
}

try {
    start();
} catch {
    console.error('Staging startup failed. Check the private configuration, paths and key permissions.');
    process.exitCode = 1;
}
