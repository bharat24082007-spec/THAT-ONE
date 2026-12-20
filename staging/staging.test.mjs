import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { readFileSync, existsSync } from 'node:fs';
import { request } from 'node:https';
import { DatabaseSync } from 'node:sqlite';
import { test } from 'node:test';
import { chunk } from '../exchange/test-fixture.mjs';
import { digest, senders } from './fixture-support.mjs';
import { makeShare, testStage } from './test-support.mjs';

test('TLS validation, sender identity and role boundaries', async t => {
    const stage = await testStage(t);
    await assert.rejects(new Promise((resolve, reject) => {
        request(stage.origin, { ca: [], agent: false }, resolve).on('error', reject).end();
    }), error => error.code === 'UNABLE_TO_VERIFY_LEAF_SIGNATURE' || error.code === 'SELF_SIGNED_CERT_IN_CHAIN');
    await assert.rejects(new Promise((resolve, reject) => {
        request(stage.origin, { ca: stage.tls.ca, servername: 'other.invalid', agent: false }, resolve)
            .on('error', reject).end();
    }), { code: 'ERR_TLS_CERT_ALTNAME_INVALID' });
    const from = makeShare(stage);
    assert.equal((await stage.request(from.sender)).status, 401);
    const published = await from.publish();
    assert.equal(published.status, 201);
    assert.equal((await from.read({ sub: senders[1] })).status, 404);
    assert.equal((await from.read({ sub: senders[1] }, 'DELETE')).status, 404);
    for (const claims of [{ sub: 'unlisted' }, { aud: 'other' }, { scope: 'openid' },
        { client_id: 'another-client' }, { iss: 'https://untrusted.invalid' }, { exp: 1 }]) {
        assert.equal((await from.read(claims)).status, 401);
    }
    const idToken = await stage.token({}, 'JWT');
    assert.equal((await stage.request(from.sender, { headers: { Authorization: 'Bearer ' + idToken } })).status, 401);
    assert.equal((await stage.request(from.recipient + '/photo',
        { headers: { Authorization: 'Bearer ' + await stage.token() } })).status, 404);
    assert.equal((await from.read()).status, 200);

    stage.suspendAllSenders();
    await stage.restart();
    assert.equal((await from.read()).status, 401);
    assert.equal((await from.read(undefined, 'DELETE')).status, 401);
    const session = await from.redeem(published.json().link);
    assert.equal(session.reply.status, 200);
    assert.equal((await from.confirm(session)).status, 200);
});

test('the shared storage budget includes concurrent accounts and canonical pixels exclude uploaded metadata', async t => {
    const stage = await testStage(t, { active: 3, uploads: 20, records: 20, stored: 75_000 });
    const from = makeShare(stage);
    const meta = Buffer.concat([from.photo.subarray(0, 33), chunk('tEXt', Buffer.from('Fixture\0must be stripped')),
        from.photo.subarray(33)]);
    const reply = await from.publish({ 'Content-Length': meta.length, 'X-Content-SHA256': digest(meta) }, meta);
    assert.equal(reply.status, 201);
    const session = await from.redeem(reply.json().link);
    const received = await stage.request(from.recipient + '/photo', { headers: { Cookie: session.cookie } });
    assert.equal(received.bytes.equals(from.photo), true);
    const other = makeShare(stage);
    assert.equal((await other.publish({ Authorization: 'Bearer ' + await stage.token({ sub: senders[1] }) })).status, 503);
    assert.equal((await from.read(undefined, 'DELETE')).status, 200);
    assert.equal((await other.publish({ Authorization: 'Bearer ' + await stage.token({ sub: senders[1] }) })).status, 201);
});

test('one atomic confirmation, safe replay, privacy, and durable idempotency', async t => {
    const stage = await testStage(t);
    const from = makeShare(stage);
    const published = await from.publish();
    const link = published.json().link;
    assert.equal(published.status, 201);
    assert.equal((await from.publish()).json().link === link, true);
    await stage.restart();
    assert.equal((await from.publish()).json().link === link, true);
    assert.equal((await stage.request('/')).status, 200);
    assert.equal((await stage.request(from.recipient)).status, 404);
    assert.equal((await stage.request(from.recipient + '/session', { method: 'POST',
        headers: { Authorization: 'Bearer ' + link.split('.').at(-1), Origin: 'https://other.invalid' } })).status, 403);
    const session = await from.redeem(link);
    assert.match(session.reply.headers['set-cookie'][0], /Secure; HttpOnly; SameSite=Strict/);
    const photo = await stage.request(from.recipient + '/photo', { headers: { Cookie: session.cookie } });
    assert.equal(photo.headers['cache-control'], 'no-store');
    assert.equal(photo.headers['referrer-policy'], 'no-referrer');
    assert.equal(photo.bytes.equals(from.photo), true);
    assert.equal((await from.confirm(session, from.point, { 'X-CSRF-Token': 'wrong' })).status, 403);
    assert.equal((await from.confirm(session, { ...from.point, referenceId: randomUUID() })).status, 409);
    assert.equal((await from.confirm(session, { ...from.point, width: 90 })).status, 409);
    const alternative = { ...from.point, operationId: randomUUID(), x: .61 };
    const attempts = await Promise.all([from.confirm(session), from.confirm(session, alternative)]);
    assert.deepEqual(attempts.map(reply => reply.status).sort(), [200, 409]);
    const winner = attempts[0].status === 200 ? from.point : alternative;
    assert.equal((await from.confirm(session, winner)).status, 200);
    assert.equal((await from.confirm(session, { ...winner, y: .5 })).status, 409);
    assert.equal((await from.read()).json().point.operationId === winner.operationId, true);
    assert.equal((await stage.request(from.recipient + '/photo', { headers: { Cookie: session.cookie } })).status, 405);
    assert.equal(readFileSync(stage.database).includes(from.photo.subarray(80, 144)), false);
    assert.equal((await from.read(undefined, 'DELETE')).status, 200);
    assert.equal((await from.read()).status, 410);
    assert.equal((await from.redeem(link)).reply.json().error, 'revoked');
    const db = new DatabaseSync(stage.database, { readOnly: true });
    const tombstone = db.prepare('SELECT reference, verifier, photo, point FROM shares').get();
    assert.equal(Object.values(tombstone).every(value => value === null), true);
    assert.equal(db.prepare('SELECT count(*) AS n FROM sessions').get().n, 0);
    db.close();
    assert.equal(existsSync(stage.database + '-journal'), false);
    assert.equal(readFileSync(stage.database).includes(Buffer.from(winner.operationId)), false);
    assert.deepEqual(stage.errors, []);
});

test('bounded uploads and quota survive concurrency, malformed data and interruption', async t => {
    const stage = await testStage(t, { active: 1, uploads: 9, records: 20, stored: 9 * 1024 * 1024 });
    const from = makeShare(stage);
    const replacement = makeShare(stage);
    assert.equal((await from.publish({ 'Content-Length': 10 * 1024 * 1024 }, '')).status, 413);
    assert.equal((await from.publish({ 'X-Content-SHA256': digest('wrong') })).status, 400);
    const invalid = Buffer.concat([from.photo.subarray(0, 33), chunk('IDAT', Buffer.of(1, 2, 3)),
        from.photo.subarray(-12)]);
    assert.equal((await from.publish({ 'Content-Length': invalid.length, 'X-Content-SHA256': digest(invalid) }, invalid)).status, 415);
    const signed = await stage.token();
    await new Promise(resolve => {
        const partial = request(stage.origin + from.sender, { method: 'PUT', ca: stage.tls.ca,
            headers: { ...from.baseHeaders, Authorization: 'Bearer ' + signed }, agent: false });
        partial.on('error', resolve);
        partial.once('socket', socket => socket.once('secureConnect', () => {
            partial.write(from.photo.subarray(0, 40));
            partial.destroy();
        }));
        partial.flushHeaders();
    });
    assert.equal((await from.read()).status, 404);
    const outcomes = await Promise.all([from.publish(), replacement.publish()]);
    assert.deepEqual(outcomes.map(reply => reply.status).sort(), [201, 429]);
    const ready = outcomes[0].status === 201 ? from : replacement;
    const link = outcomes.find(reply => reply.status === 201).json().link;
    const pending = makeShare(stage);
    assert.equal((await pending.read(undefined, 'DELETE')).status, 200);
    assert.equal((await pending.publish()).status, 410);
    while ((await ready.publish()).status === 200) { /* Exhaust the fixture's hourly upload budget. */ }
    const limited = await ready.publish();
    assert.equal(limited.status, 429);
    assert.equal(limited.headers['retry-after'], '30');
    stage.advance(600_100);
    assert.equal((await ready.read()).status, 410);
    assert.equal((await ready.redeem(link)).reply.json().error, 'expired');
    stage.advance(600_100);
    assert.equal((await ready.read()).status, 404);
    assert.equal((await ready.publish()).status, 410);
    const db = new DatabaseSync(stage.database, { readOnly: true });
    assert.equal(db.prepare('SELECT count(*) AS n FROM shares').get().n, 0);
    db.close();
});
