import { createHash, createHmac, randomBytes, timingSafeEqual } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { crc32 } from 'node:zlib';

const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const capability = /^[A-Za-z0-9_-]{43}$/;
const MAX_PHOTO = 9 * 1024 * 1024;
const MAX_STORED = 48 * 1024 * 1024;
const PNG = Buffer.from('89504e470d0a1a0a', 'hex');
const staticFiles = new Map([
    ['/', ['text/html; charset=utf-8', 'index.html']],
    ['/recipient.css', ['text/css; charset=utf-8', 'recipient.css']],
    ['/recipient.js', ['text/javascript; charset=utf-8', 'recipient.js']],
].map(([path, [type, file]]) => [path, [type, readFileSync(new URL('public/' + file, import.meta.url))]]));

const digest = value => createHash('sha256').update(value).digest();
const isUuid = value => typeof value === 'string' && uuid.test(value);
const same = (secret, hash) => typeof secret === 'string' && timingSafeEqual(digest(secret), hash);
const auth = request => request.headers.authorization?.match(/^Bearer ([A-Za-z0-9_-]+)$/)?.[1];

class RequestError extends Error {
    constructor(status, code) {
        super(code);
        this.status = status;
    }
}

function check(condition, status, code) {
    if (!condition) throw new RequestError(status, code);
}

export async function readBody(request, limit) {
    const length = Number(request.headers['content-length'] ?? 0);
    check(Number.isSafeInteger(length) && length >= 0 && length <= limit, 413, 'too_large');
    const chunks = [];
    let bytes = 0;
    for await (const chunk of request) {
        bytes += chunk.length;
        check(bytes <= limit, 413, 'too_large');
        chunks.push(chunk);
    }
    check(request.complete && (!length || bytes === length), 400, 'incomplete');
    return Buffer.concat(chunks, bytes);
}

export function versionedPoint(body) {
    let point;
    try {
        point = JSON.parse(body.toString('utf8'));
    } catch {
        throw new RequestError(400, 'invalid_point');
    }
    check(point?.schemaVersion === 1 && isUuid(point.operationId) && isUuid(point.referenceId) &&
        Number.isSafeInteger(point.width) && Number.isSafeInteger(point.height) &&
        [point.x, point.y].every(value => Number.isFinite(value) && value >= 0 && value <= 1),
    400, 'invalid_point');
    const { schemaVersion, operationId, referenceId, width, height, x, y } = point;
    return { schemaVersion, operationId, referenceId, width, height, x, y };
}

export function inspectPng(photo) {
    check(photo.length >= 45 && photo.subarray(0, 8).equals(PNG), 415, 'invalid_photo');
    let offset = 8;
    let width, height;
    let hasData = false;
    const chunks = [PNG];
    while (offset + 12 <= photo.length) {
        const length = photo.readUInt32BE(offset);
        const end = offset + 12 + length;
        check(end <= photo.length, 415, 'invalid_photo');
        const type = photo.toString('ascii', offset + 4, offset + 8);
        const data = photo.subarray(offset + 8, end - 4);
        check(crc32(photo.subarray(offset + 4, end - 4)) === photo.readUInt32BE(end - 4),
            415, 'invalid_photo');
        if (type === 'IHDR') {
            check(offset === 8 && length === 13, 415, 'invalid_photo');
            width = data.readUInt32BE();
            height = data.readUInt32BE(4);
            check(width > 0 && height > 0 && width <= 1440 && height <= 1440 &&
                data[8] === 8 && [2, 6].includes(data[9]) && data.subarray(10).every(byte => byte === 0),
            415, 'invalid_photo');
        }
        check(width, 415, 'invalid_photo');
        if (type === 'IDAT') hasData = true;
        if (['IHDR', 'IDAT', 'IEND', 'sRGB', 'gAMA', 'cHRM', 'sBIT'].includes(type)) {
            chunks.push(photo.subarray(offset, end));
        } else {
            // Discard metadata and reject unsupported critical chunks.
            check(/^[a-z][A-Za-z]{3}$/.test(type), 415, 'invalid_photo');
        }
        if (type === 'IEND') {
            check(length === 0 && end === photo.length && hasData, 415, 'invalid_photo');
            return { width, height, bytes: Buffer.concat(chunks) };
        }
        offset = end;
    }
    throw new RequestError(415, 'invalid_photo');
}

export function createExchange({ setupKey, port = 8347, now = Date.now, ttl = 600_000 } = {}) {
    if (typeof setupKey !== 'string' || setupKey.length < 16) throw new Error('A private setup key is required');
    const origin = 'http://127.0.0.1:' + port;
    const setupHash = digest(setupKey);
    const viewerKey = randomBytes(32);
    const viewer = id => createHmac('sha256', viewerKey).update(id).digest('base64url');
    const records = new Map();
    let windowStart = now(), requests = 0;
    const clear = (record, state) => {
        record.photo = null;
        record.point = null;
        record.state = state;
    };
    function prune() {
        for (const [id, record] of records) {
            if (now() >= record.expiresAt + ttl) records.delete(id);
            else if (record.state === 'active' && now() >= record.expiresAt) clear(record, 'expired');
        }
    }
    const timer = setInterval(prune, 5_000).unref();

    const server = createServer({ requestTimeout: 15_000, headersTimeout: 10_000, maxHeaderSize: 8192 },
        async (request, response) => {
            response.setHeader('Cache-Control', 'no-store');
            response.setHeader('Referrer-Policy', 'no-referrer');
            response.setHeader('X-Content-Type-Options', 'nosniff');
            response.setHeader('Content-Security-Policy',
                "default-src 'none'; script-src 'self'; style-src 'self'; img-src blob:; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'none'");
            const send = (status, data, type = 'application/json; charset=utf-8') => {
                if (response.destroyed) return;
                response.writeHead(status, { 'Content-Type': type });
                response.end(Buffer.isBuffer(data) ? data : JSON.stringify(data));
            };
            try {
                check(request.headers.host === '127.0.0.1:' + port &&
                    (!request.headers.origin || request.headers.origin === origin), 403, 'unavailable');
                if (now() - windowStart >= 60_000) { windowStart = now(); requests = 0; }
                check(++requests <= 600, 429, 'try_later');
                const path = request.url;
                const method = request.method;
                if (method === 'GET' && staticFiles.has(path)) {
                    const [type, data] = staticFiles.get(path);
                    return send(200, data, type);
                }
                const route = /^\/api\/shares\/([a-f0-9-]+)(?:\/(photo|point))?$/.exec(path);
                check(route && uuid.test(route[1]), 404, 'unavailable');
                const [, id, target] = route;
                prune();
                if (method === 'PUT' && !target) {
                    const owner = request.headers['x-sender-capability'];
                    const referenceId = request.headers['x-reference-id'];
                    check(same(auth(request), setupHash) && capability.test(owner), 403, 'unauthorized');
                    check(isUuid(referenceId) && request.headers['x-schema-version'] === '1' &&
                        request.headers['content-type'] === 'image/png', 400, 'invalid_reference');
                    const uploaded = inspectPng(await readBody(request, MAX_PHOTO));
                    check(String(uploaded.width) === request.headers['x-reference-width'] &&
                        String(uploaded.height) === request.headers['x-reference-height'], 400, 'invalid_reference');
                    prune();
                    const previous = records.get(id);
                    const photoHash = digest(uploaded.bytes);
                    if (previous) {
                        check(same(owner, previous.ownerHash), 404, 'unavailable');
                        check(previous.state === 'active', 410, previous.state);
                        check(previous.referenceId === referenceId && timingSafeEqual(photoHash, previous.photoHash),
                            409, 'stale_reference');
                    } else {
                        for (const record of records.values()) {
                            if (record.referenceId === referenceId) {
                                check(timingSafeEqual(photoHash, record.photoHash), 409, 'stale_reference');
                            }
                        }
                        const total = [...records.values()].reduce((sum, r) => sum + (r.photo?.length ?? 0), 0);
                        check(records.size < 64 && total + uploaded.bytes.length <= MAX_STORED, 503, 'try_later');
                        records.set(id, {
                            ownerHash: digest(owner), viewerHash: digest(viewer(id)), state: 'active',
                            referenceId, width: uploaded.width, height: uploaded.height,
                            photo: uploaded.bytes, photoHash, expiresAt: now() + ttl, point: null,
                        });
                    }
                    return send(previous ? 200 : 201, {
                        schemaVersion: 1, expiresAt: records.get(id).expiresAt,
                        link: origin + '/#' + id + '.' + viewer(id),
                    });
                }
                const record = records.get(id);
                const secret = auth(request);
                // Revoke a pending upload even when the DELETE wins the creation race.
                if (method === 'DELETE' && !target && !record && capability.test(secret) &&
                    same(request.headers['x-setup-key'], setupHash)) {
                    check(records.size < 64, 503, 'try_later');
                    records.set(id, { ownerHash: digest(secret), state: 'revoked', expiresAt: now() + ttl });
                    return send(200, { state: 'revoked' });
                }
                check(record, 404, 'unavailable');
                if (!target && same(secret, record.ownerHash)) {
                    if (method === 'DELETE') {
                        clear(record, 'revoked');
                        return send(200, { state: 'revoked' });
                    }
                    check(method === 'GET', 405, 'unavailable');
                    check(record.state === 'active', 410, record.state);
                    return send(200, { state: record.point ? 'confirmed' : 'waiting', point: record.point });
                }
                check(record.viewerHash && same(secret, record.viewerHash), 404, 'unavailable');
                check(record.state === 'active', 410, record.state);
                const { referenceId, width, height } = record;
                if (method === 'GET' && !target) {
                    return send(200, { schemaVersion: 1, referenceId, width, height, expiresAt: record.expiresAt,
                        state: record.point ? 'confirmed' : 'waiting' });
                }
                if (method === 'GET' && target === 'photo' && !record.point) {
                    return send(200, record.photo, 'image/png');
                }
                check(method === 'POST' && target === 'point' &&
                    request.headers['content-type'] === 'application/json', 405, 'unavailable');
                const point = versionedPoint(await readBody(request, 2048));
                prune();
                check(records.get(id) === record && record.state === 'active', 410, record.state);
                check(point.referenceId === referenceId && point.width === width && point.height === height,
                    409, 'stale_reference');
                if (record.point) {
                    check(JSON.stringify(record.point) === JSON.stringify(point), 409, 'already_confirmed');
                } else {
                    record.point = point;
                    record.photo = null;
                }
                return send(200, { state: 'confirmed' });
            } catch (error) {
                const status = error instanceof RequestError ? error.status : 500;
                send(status, { error: status === 500 ? 'unavailable' : error.message });
            }
        });
    server.on('close', () => { clearInterval(timer); records.clear(); });
    server.maxConnections = 32;
    return server;
}
