import { createHash, createHmac, randomBytes, timingSafeEqual } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { createServer } from 'node:https';
import { readBody, versionedPoint } from '../exchange/server.mjs';
import { httpsUrl } from './auth.mjs';
import { canonicalPhoto } from './photo.mjs';
import { openStore } from './store.mjs';

const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const secretPattern = /^[\w-]{43}$/;
const maxPhoto = 9 * 1024 * 1024;
const ttl = 600_000;
const csp = "default-src 'none'; script-src 'self'; style-src 'self'; img-src blob:; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'none'";
const files = new Map([
    ['/', 'text/html; charset=utf-8', 'index.html'],
    ['/recipient.css', 'text/css; charset=utf-8', 'recipient.css'],
    ['/recipient.js', 'text/javascript; charset=utf-8', 'recipient.js'],
].map(([path, type, file]) => {
    const source = readFileSync(new URL('../exchange/public/' + file, import.meta.url), 'utf8');
    return [path, [type, Buffer.from(path === '/' ? source.replace('<head>', '<head data-transport="remote">') : source)]];
}));
const hash = value => createHash('sha256').update(value).digest('base64url');
const randomSecret = () => randomBytes(32).toString('base64url');
const matches = (left, right) => !!left && !!right &&
    timingSafeEqual(Buffer.from(left, 'base64url'), Buffer.from(right, 'base64url'));

class Failure extends Error {
    constructor(status, message) {
        super(message);
        this.status = status;
    }
}

function requireThat(condition, status, code) {
    if (!condition) throw new Failure(status, code);
}

function active(row, now) {
    requireThat(row, 404, 'unavailable');
    requireThat(row.state !== 'revoked', 410, 'revoked');
    requireThat(row.state === 'live' && row.expires > now, 410, 'expired');
    return row;
}

export function createStaging({
    origin, tls, database, capabilityKey, authenticate, androidFingerprints = [], now = Date.now,
    quotas = { active: 3, uploads: 20, stored: 48 * 1024 * 1024, records: 512 },
    onFailure = () => {},
}) {
    const base = httpsUrl(origin);
    if (origin !== base.origin || capabilityKey?.length !== 32) throw new Error('Invalid staging configuration');
    const store = openStore(database);
    const association = [{ relation: ['delegate_permission/common.handle_all_urls'],
        target: { namespace: 'android_app', package_name: 'com.thatone.app',
            sha256_cert_fingerprints: androidFingerprints } }];
    const { sql, transaction, purge, clear } = store;
    const keyed = (purpose, value) => createHmac('sha256', capabilityKey)
        .update(purpose + '\0' + value).digest('base64url');
    const share = id => sql(`SELECT id, owner, expires, state, reference, width, height,
        digest, verifier, point FROM shares WHERE id = ?`).get(id);
    const rate = new Map();
    let minute = -1;
    let uploads = 0;
    let readers = 0;
    const timer = setInterval(() => {
        try { purge(now()); } catch { onFailure('purge'); }
    }, 5000).unref();

    function limit(key, maximum) {
        const current = Math.floor(now() / 60_000);
        if (current !== minute) {
            rate.clear();
            minute = current;
        }
        const count = (rate.get(key) ?? 0) + 1;
        requireThat(count <= maximum, 429, 'try_later');
        rate.set(key, count);
    }

    function admitRow() {
        requireThat(sql('SELECT count(*) AS count FROM shares').get().count < quotas.records, 503, 'try_later');
    }

    function authorizedRecipient(request, id) {
        const value = request.headers.cookie?.match(/(?:^|;\s*)__Secure-that-one=([\w-]{43})(?:;|$)/)?.[1];
        requireThat(value, 404, 'unavailable');
        const session = sql('SELECT csrf, expires FROM sessions WHERE share = ? AND secret = ?')
            .get(id, keyed('session', value));
        requireThat(session, 404, 'unavailable');
        requireThat(session.expires > now(), 410, 'expired');
        return { session, row: active(share(id), now()) };
    }

    async function publish(request, id, owner, principal) {
        const started = now();
        const operationTime = Number(request.headers['x-operation-time']);
        const reference = request.headers['x-reference-id'];
        const rawDigest = request.headers['x-content-sha256'];
        const width = Number(request.headers['x-reference-width']);
        const height = Number(request.headers['x-reference-height']);
        const length = Number(request.headers['content-length']);
        requireThat(Number.isSafeInteger(length) && length > 0 && length <= maxPhoto, 413, 'too_large');
        requireThat(Number.isSafeInteger(operationTime) && operationTime > started - ttl && operationTime <= started + 120_000,
            410, 'expired');
        requireThat(uuid.test(reference) && secretPattern.test(rawDigest) &&
            request.headers['content-type'] === 'image/png' && request.headers['x-schema-version'] === '1' &&
            [width, height].every(edge => Number.isInteger(edge) && edge > 0 && edge <= 1440), 400, 'invalid_reference');
        requireThat(uploads < 4, 429, 'try_later');
        const known = share(id);
        if (known) {
            requireThat(known.owner === owner, 404, 'unavailable');
            active(known, started);
        }
        transaction(() => {
            const usage = sql('SELECT count(*) AS count, coalesce(sum(bytes), 0) AS bytes FROM uploads WHERE owner = ?')
                .get(owner);
            requireThat(usage.count < quotas.uploads && usage.bytes + length <= maxPhoto * quotas.uploads,
                429, 'try_later');
            sql('INSERT INTO uploads VALUES (?, ?, ?)').run(owner, started + 3_600_000, length);
        });
        uploads++;
        try {
            const body = await readBody(request, maxPhoto);
            requireThat(hash(body) === rawDigest, 400, 'invalid_reference');
            let photo;
            try { photo = canonicalPhoto(body); } catch { throw new Failure(415, 'invalid_photo'); }
            requireThat(photo.width === width && photo.height === height, 400, 'invalid_reference');
            const digest = hash(photo.bytes);
            const token = keyed('recipient', owner + ':' + id);
            const verifier = keyed('recipient-verifier', id + ':' + token);
            return transaction(() => {
                const current = now();
                requireThat(principal.expiresAt > current, 401, 'unauthorized');
                const previous = share(id);
                if (previous) {
                    requireThat(previous.owner === owner, 404, 'unavailable');
                    active(previous, current);
                    requireThat(previous.reference === reference && previous.digest === digest, 409, 'stale_reference');
                } else {
                    requireThat(operationTime > current - ttl, 410, 'expired');
                    admitRow();
                    const old = sql('SELECT digest FROM shares WHERE owner = ? AND reference = ? AND expires > ?')
                        .all(owner, reference, current);
                    requireThat(old.every(row => row.digest === digest), 409, 'stale_reference');
                    const count = sql("SELECT count(*) AS n FROM shares WHERE owner = ? AND state = 'live' AND expires > ?")
                        .get(owner, current).n;
                    const bytes = sql('SELECT coalesce(sum(length(photo)), 0) AS n FROM shares').get().n;
                    requireThat(count < quotas.active, 429, 'try_later');
                    requireThat(bytes + photo.bytes.length <= quotas.stored, 503, 'try_later');
                    sql(`INSERT INTO shares (id, owner, state, expires, reference, width, height, digest, verifier, photo)
                         VALUES (?, ?, 'live', ?, ?, ?, ?, ?, ?, ?)`)
                        .run(id, owner, current + ttl, reference, width, height, digest, verifier, photo.bytes);
                }
                return [previous ? 200 : 201, { schemaVersion: 1, expiresAt: previous?.expires ?? current + ttl,
                    link: origin + '/#' + id + '.' + token }];
            });
        } finally {
            uploads--;
        }
    }

    const server = createServer({
        ...tls, minVersion: 'TLSv1.2', maxHeaderSize: 8192, requestTimeout: 25_000,
        headersTimeout: 8000, connectionsCheckingInterval: 1000,
    }, async (request, response) => {
        const timeout = setTimeout(() => request.destroy(), 25_000).unref();
        response.once('close', () => clearTimeout(timeout));
        response.setHeader('Cache-Control', 'no-store');
        response.setHeader('Referrer-Policy', 'no-referrer');
        response.setHeader('X-Content-Type-Options', 'nosniff');
        response.setHeader('Content-Security-Policy', csp);
        response.setHeader('Strict-Transport-Security', 'max-age=86400');
        const send = (status, data, type = 'application/json; charset=utf-8') => {
            if (response.destroyed) return;
            if (!request.complete) response.setHeader('Connection', 'close');
            if (status === 429 || status === 503) response.setHeader('Retry-After', '30');
            response.writeHead(status, { 'Content-Type': type });
            response.end(Buffer.isBuffer(data) ? data : JSON.stringify(data));
        };
        try {
            const { method, url, headers } = request;
            requireThat(headers.host === base.host && (!headers.origin || headers.origin === origin),
                403, 'unavailable');
            limit('global', 1200);
            limit('source:' + request.socket.remoteAddress, 360);
            if (method === 'GET' && files.has(url)) {
                const [type, body] = files.get(url);
                return send(200, body, type);
            }
            if (method === 'GET' && url === '/.well-known/assetlinks.json' && androidFingerprints.length) {
                return send(200, association);
            }
            const route = /^\/api\/(sender|recipient)\/([0-9a-f-]+)(?:\/(session|photo|point))?$/.exec(url);
            requireThat(route && uuid.test(route[2]), 404, 'unavailable');
            const [, role, id, target] = route;
            if (role === 'sender') {
                requireThat(!target && ['GET', 'PUT', 'DELETE'].includes(method), 405, 'unavailable');
                const principal = await authenticate(headers.authorization);
                requireThat(principal && principal.expiresAt > now(), 401, 'unauthorized');
                const owner = keyed('owner', principal.subject);
                limit('sender:' + owner, 120);
                purge(now());
                if (method === 'PUT') return send(...await publish(request, id, owner, principal));
                const row = share(id);
                requireThat(!row || row.owner === owner, 404, 'unavailable');
                if (method === 'DELETE') {
                    transaction(() => {
                        if (row) clear(id, 'revoked');
                        else {
                            admitRow();
                            sql("INSERT INTO shares (id, owner, state, expires) VALUES (?, ?, 'revoked', ?)")
                                .run(id, owner, now() + ttl);
                        }
                    });
                    return send(200, { state: 'revoked' });
                }
                active(row, now());
                return send(200, { state: row.point ? 'confirmed' : 'waiting',
                    expiresAt: row.expires, point: row.point ? JSON.parse(row.point) : null });
            }
            if (method === 'POST') requireThat(headers.origin === origin, 403, 'unavailable');
            if (method === 'POST' && target === 'session') {
                const token = headers.authorization?.match(/^Bearer ([\w-]{43})$/)?.[1];
                const row = share(id);
                requireThat(token && row, 404, 'unavailable');
                if (row.state !== 'live') {
                    requireThat(matches(keyed('recipient', row.owner + ':' + id), token), 404, 'unavailable');
                } else {
                    requireThat(matches(keyed('recipient-verifier', id + ':' + token), row.verifier), 404, 'unavailable');
                }
                active(row, now());
                const cookie = randomSecret(), csrf = randomSecret();
                transaction(() => {
                    sql('DELETE FROM sessions WHERE share = ? AND expires <= ?').run(id, now());
                    requireThat(sql('SELECT count(*) AS n FROM sessions WHERE share = ?').get(id).n < 12, 429, 'try_later');
                    sql('INSERT INTO sessions VALUES (?, ?, ?, ?)').run(id, keyed('session', cookie),
                        keyed('csrf', csrf), row.expires);
                });
                response.setHeader('Set-Cookie', `__Secure-that-one=${cookie}; Secure; HttpOnly; SameSite=Strict; Path=/api/recipient/${id}; Max-Age=${Math.ceil((row.expires - now()) / 1000)}`);
                return send(200, { csrf });
            }
            const { session, row } = authorizedRecipient(request, id);
            if (method === 'GET' && !target) {
                return send(200, { schemaVersion: 1, referenceId: row.reference, width: row.width,
                    height: row.height, expiresAt: row.expires, remainingMs: row.expires - now(),
                    state: row.point ? 'confirmed' : 'waiting' });
            }
            if (method === 'GET' && target === 'photo' && !row.point) {
                requireThat(readers < 6, 503, 'try_later');
                const { photo } = sql('SELECT photo FROM shares WHERE id = ?').get(id);
                readers++;
                response.once('close', () => { readers--; });
                return send(200, Buffer.from(photo), 'image/png');
            }
            requireThat(method === 'POST' && target === 'point' &&
                headers['content-type'] === 'application/json', 405, 'unavailable');
            requireThat(secretPattern.test(headers['x-csrf-token']) &&
                matches(keyed('csrf', headers['x-csrf-token']), session.csrf), 403, 'unavailable');
            const point = versionedPoint(await readBody(request, 2048));
            transaction(() => {
                const current = authorizedRecipient(request, id).row;
                requireThat(point.referenceId === current.reference && point.width === current.width &&
                    point.height === current.height, 409, 'stale_reference');
                const encoded = JSON.stringify(point);
                if (current.point) requireThat(current.point === encoded, 409, 'already_confirmed');
                else sql('UPDATE shares SET point = ?, photo = NULL WHERE id = ?').run(encoded, id);
            });
            return send(200, { state: 'confirmed' });
        } catch (error) {
            const status = error instanceof Failure ? error.status :
                [400, 413, 415].includes(error.status) ? error.status : 500;
            if (status === 500 && !request.destroyed) onFailure('request');
            send(status, { error: status === 500 ? 'unavailable' : error.message });
        }
    });
    server.maxConnections = 40;
    server.on('close', () => { clearInterval(timer); store.close(); });
    return server;
}
