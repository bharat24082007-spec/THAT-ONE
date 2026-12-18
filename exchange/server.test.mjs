import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { createConnection } from 'node:net';
import { test } from 'node:test';
import { chunk } from './test-fixture.mjs';
import { recipient, runService, share } from './test-service.mjs';

test('single selection, exact pixels, authority separation and abandoned retries', async t => {
    const service = await runService(t);
    const send = share(service);
    assert.equal((await send.publish(send.photo, { Authorization: 'Bearer wrong' })).status, 403);
    assert.equal((await send.publish(Buffer.alloc(2048))).status, 415);
    assert.equal((await send.publish(send.photo, { 'X-Reference-Height': '244' })).status, 400);
    const metadata = chunk('tEXt', Buffer.from('description\0synthetic private marker'));
    const withMetadata = Buffer.concat([send.photo.subarray(0, 33), metadata, send.photo.subarray(33)]);
    const response = await send.publish(withMetadata);
    assert.equal(response.status, 201);
    const { link } = await response.json();
    assert.equal((await (await send.publish()).json()).link, link);
    const receive = recipient(link);
    assert.equal((await receive.revoke()).status, 405);
    assert.deepEqual(Buffer.from(await (await receive.photo()).arrayBuffer()), send.photo);
    assert.equal((await fetch(send.endpoint + '/photo', { headers: { Authorization: 'Bearer ' + send.sender } })).status, 404);
    assert.equal((await send.publish(send.photo, { 'X-Reference-Id': randomUUID() })).status, 409);
    const point = send.point();
    for (const x of [-.1, 1.2, '0.2', null, Infinity]) assert.equal((await receive.submit({ ...point, x })).status, 400);
    assert.equal((await receive.submit({ ...point, schemaVersion: 2 })).status, 400);
    assert.equal((await receive.submit({ ...point, referenceId: randomUUID() })).status, 409);
    assert.equal((await receive.submit({ ...point, height: 20 })).status, 409);
    const results = await Promise.all([receive.submit(point), receive.submit({ ...send.point(), x: .8 })]);
    assert.deepEqual(results.map(result => result.status).sort(), [200, 409]);
    const saved = (await (await send.read()).json()).point;
    assert.equal((await receive.submit(saved)).status, 200);
    assert.equal((await receive.submit({ ...saved, y: .2 })).status, 409);
    assert.equal((await receive.photo()).status, 405);
    assert.equal((await fetch(send.endpoint, { headers: { Origin: 'https://example.invalid' } })).status, 403);
});

test('revocation, deletion, expiry, and replacing an aborted upload', async t => {
    const service = await runService(t);
    const first = share(service);
    const broken = createConnection(Number(new URL(service.origin).port), '127.0.0.1');
    await new Promise(resolve => broken.once('connect', resolve));
    await new Promise(resolve => {
        const headers = Object.entries(first.uploadHeaders).map(entry => entry.join(': ')).join('\r\n');
        broken.write(`PUT ${new URL(first.endpoint).pathname} HTTP/1.1\r\nHost: ${new URL(service.origin).host}\r\n${headers}\r\nContent-Length: 2000\r\n\r\npartial`,
            () => { broken.destroy(); resolve(); });
    });
    assert.equal((await first.read()).status, 404);
    assert.equal((await first.revoke()).status, 200);
    assert.equal((await first.publish()).status, 410);
    const second = share(service);
    const receive = recipient((await (await second.publish()).json()).link);
    assert.equal((await second.revoke()).status, 200);
    assert.equal((await receive.photo()).status, 410);
    assert.equal((await (await receive.details()).json()).error, 'revoked');
    assert.equal((await receive.submit(second.point())).status, 410);
    const third = share(service);
    const expired = recipient((await (await third.publish()).json()).link);
    service.advance(600_000);
    assert.equal((await expired.photo()).status, 410);
    assert.equal((await (await third.read()).json()).error, 'expired');
    assert.equal((await expired.submit(third.point())).status, 410);
});
