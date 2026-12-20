import { randomBytes, randomUUID } from 'node:crypto';
import { createServer } from 'node:https';
import { mkdtempSync, readdirSync, rmdirSync, unlinkSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { getCACertificates, setDefaultCACertificates } from 'node:tls';
import { exportJWK, generateKeyPair, SignJWT } from 'jose';
import { fixturePng } from '../exchange/test-fixture.mjs';
import { senderAuthenticator } from './auth.mjs';
import { certificates, clientId, digest, http, listen, readCertificates, reservePort, senders } from './fixture-support.mjs';
import { createStaging } from './server.mjs';

let testCertificate;

export async function testStage(t, quotas) {
    const directory = mkdtempSync(join(tmpdir(), 'that-one-test-'));
    if (!testCertificate) {
        testCertificate = process.env.THAT_ONE_TEST_TLS_DIR
            ? readCertificates(process.env.THAT_ONE_TEST_TLS_DIR) : certificates(directory);
        setDefaultCACertificates([...getCACertificates(), testCertificate.ca.toString()]);
    }
    const tls = testCertificate;
    const keys = await generateKeyPair('RS256');
    const jwk = { ...await exportJWK(keys.publicKey), use: 'sig', alg: 'RS256', kid: 'fixture' };
    const jwks = createServer(tls, (_request, response) => {
        response.setHeader('Content-Type', 'application/json');
        response.end(JSON.stringify({ keys: [jwk] }));
    });
    const issuer = await listen(jwks);
    const port = await reservePort();
    const origin = 'https://localhost:' + port;
    const audience = origin + '/api/sender';
    const database = join(directory, 'test.sqlite');
    const capabilityKey = randomBytes(32);
    const allowedSenders = new Set(senders);
    const authenticate = senderAuthenticator({
        issuer, jwksUrl: issuer + '/jwks', audience, clientId, allowedSenders,
    });
    let offset = 0;
    const now = () => Date.now() - 1_200_000 + offset;
    const errors = [];
    let server;
    const close = instance => new Promise(resolve => instance.close(resolve));
    async function start() {
        server = createStaging({ origin, database, capabilityKey, tls, authenticate, now, quotas,
            onFailure: route => errors.push(route) });
        await listen(server, port);
    }
    await start();
    t.after(async () => {
        await Promise.all([close(server), close(jwks)]);
        for (const file of readdirSync(directory)) unlinkSync(join(directory, file));
        rmdirSync(directory);
    });
    const token = (overrides = {}, typ = 'at+jwt') => {
        const issued = Math.floor(Date.now() / 1000);
        return new SignJWT({ client_id: clientId, sub: senders[0], scope: 'exchange:send', iss: issuer,
            aud: audience, jti: randomUUID(), iat: issued, exp: issued + 180, ...overrides })
            .setProtectedHeader({ alg: 'RS256', kid: jwk.kid, typ }).sign(keys.privateKey);
    };
    const request = (path, options) => http(tls.ca, origin + path, options);
    return { origin, request, token, tls, now, database, errors,
        suspendAllSenders: () => allowedSenders.clear(),
        advance: duration => { offset += duration; },
        restart: async () => { await close(server); await start(); } };
}

export function makeShare(service, { width = 120, height = 200, photo = fixturePng(width, height) } = {}) {
    const id = randomUUID(), referenceId = randomUUID();
    const sender = '/api/sender/' + id, recipient = '/api/recipient/' + id;
    const baseHeaders = {
        'X-Reference-Id': referenceId, 'X-Reference-Width': width, 'X-Reference-Height': height,
        'X-Schema-Version': 1, 'X-Operation-Time': service.now(),
        'Content-Type': 'image/png', 'X-Content-SHA256': digest(photo), 'Content-Length': photo.length,
    };
    const publish = async (overrides = {}, body = photo) => service.request(sender, {
        method: 'PUT', headers: { Authorization: 'Bearer ' + await service.token(), ...baseHeaders, ...overrides }, body,
    });
    const read = async (overrides, method = 'GET') => service.request(sender, {
        method, headers: { Authorization: 'Bearer ' + await service.token(overrides) },
    });
    const redeem = async link => {
        const reply = await service.request(recipient + '/session', { method: 'POST',
            headers: { Origin: service.origin, Authorization: 'Bearer ' + link.split('.').at(-1) } });
        const cookie = reply.headers['set-cookie']?.[0]?.split(';')[0];
        const csrf = reply.json().csrf;
        return { reply, cookie, csrf };
    };
    const point = { schemaVersion: 1, referenceId, width, height, operationId: randomUUID(), x: .37, y: .62 };
    const confirm = (session, value = point, overrides) => service.request(recipient + '/point', {
        method: 'POST', headers: { Origin: service.origin, Cookie: session.cookie, 'X-CSRF-Token': session.csrf,
            'Content-Type': 'application/json', ...overrides }, body: JSON.stringify(value),
    });
    return { sender, recipient, baseHeaders, photo, publish, read, redeem, confirm, point };
}
