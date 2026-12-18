import { randomBytes, randomUUID } from 'node:crypto';
import { createServer } from 'node:net';
import { createExchange } from './server.mjs';
import { fixturePng } from './test-fixture.mjs';

export async function runService(t) {
    const probe = createServer().listen(0, '127.0.0.1');
    await new Promise(resolve => probe.once('listening', resolve));
    const { port } = probe.address();
    await new Promise(resolve => probe.close(resolve));
    let time = Date.now();
    const setupKey = randomBytes(18).toString('base64url');
    const server = createExchange({ setupKey, port, now: () => time, ttl: 600_000 });
    await new Promise(resolve => server.listen(port, '127.0.0.1', resolve));
    t.after(() => { server.closeAllConnections(); server.close(); });
    return { origin: 'http://127.0.0.1:' + port, setupKey, advance: ms => { time += ms; } };
}
export function share(service, width = 220, height = 140) {
    const id = randomUUID(), referenceId = randomUUID(), sender = randomBytes(32).toString('base64url');
    const endpoint = service.origin + '/api/shares/' + id;
    const photo = fixturePng(width, height);
    const fields = { schemaVersion: 1, referenceId, width, height };
    const uploadHeaders = { Authorization: 'Bearer ' + service.setupKey, 'Content-Type': 'image/png',
        'X-Schema-Version': '1', 'X-Reference-Id': referenceId, 'X-Reference-Width': String(width),
        'X-Reference-Height': String(height), 'X-Sender-Capability': sender };
    return {
        endpoint, photo, uploadHeaders, fields, sender,
        publish: (body = photo, extra = {}) => fetch(endpoint, {
            method: 'PUT', headers: { ...uploadHeaders, ...extra }, body,
        }),
        read: () => fetch(endpoint, { headers: { Authorization: 'Bearer ' + sender } }),
        revoke: () => fetch(endpoint, { method: 'DELETE',
            headers: { Authorization: 'Bearer ' + sender, 'X-Setup-Key': service.setupKey } }),
        point: () => ({ ...fields, operationId: randomUUID(), x: .2, y: .7 }),
    };
}

export function recipient(link) {
    const parsed = new URL(link);
    const [id, viewer] = parsed.hash.slice(1).split('.');
    const endpoint = parsed.origin + '/api/shares/' + id;
    const headers = { Authorization: 'Bearer ' + viewer };
    return {
        details: () => fetch(endpoint, { headers }),
        photo: () => fetch(endpoint + '/photo', { headers }),
        revoke: () => fetch(endpoint, { method: 'DELETE', headers }),
        submit: point => fetch(endpoint + '/point', {
            method: 'POST', headers: { ...headers, 'Content-Type': 'application/json' }, body: JSON.stringify(point),
        }),
    };
}
