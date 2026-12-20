import assert from 'node:assert/strict';
import { createHash, randomBytes, X509Certificate } from 'node:crypto';
import { test } from 'node:test';
import { chromium } from 'playwright-core';
import { senderAuthenticator } from './auth.mjs';
import { clientId, http, identityFixture, senders } from './fixture-support.mjs';
import { makeShare, testStage } from './test-support.mjs';

async function browserFor(t, tls) {
    const certificate = new X509Certificate(tls.cert);
    const pin = createHash('sha256').update(certificate.publicKey.export({ type: 'spki', format: 'der' })).digest('base64');
    const browser = await chromium.launch({
        ...(process.env.THAT_ONE_CHROME ? { executablePath: process.env.THAT_ONE_CHROME } : { channel: 'chrome' }),
        args: process.env.THAT_ONE_TEST_TLS_DIR ? [] : ['--ignore-certificate-errors-spki-list=' + pin],
    });
    t.after(() => browser.close());
    return browser;
}

test('HTTPS portrait touch and landscape desktop retain the adjusted point after resize and zoom', async t => {
    const stage = await testStage(t);
    const browser = await browserFor(t, stage.tls);
    for (const scene of [
        { viewport: { width: 390, height: 844 }, width: 190, height: 370, hasTouch: true, zoom: 1 },
        { viewport: { width: 1200, height: 730 }, width: 520, height: 240, hasTouch: false, zoom: 1.3 },
    ]) {
        const photo = makeShare(stage, scene);
        const published = await photo.publish();
        assert.equal(published.status, 201);
        const page = await browser.newPage({ viewport: scene.viewport, hasTouch: scene.hasTouch, deviceScaleFactor: 2 });
        await page.goto(published.json().link);
        await page.getByRole('heading', { name: 'Point it out' }).waitFor();
        assert.equal(new URL(page.url()).hash, '');
        assert.deepEqual(await page.locator('img').evaluate(image => [image.naturalWidth, image.naturalHeight]),
            [scene.width, scene.height]);
        await page.locator('main').evaluate((main, zoom) => { main.style.zoom = zoom; }, scene.zoom);
        const area = await page.locator('#photo-area').boundingBox();
        await page.mouse.click(area.x + 5, area.y + area.height / 2);
        assert.equal(await page.getByRole('button', { name: 'Confirm point' }).isEnabled(), false);
        const box = await page.locator('img').boundingBox();
        const tap = scene.hasTouch ? page.touchscreen.tap.bind(page.touchscreen) : page.mouse.click.bind(page.mouse);
        await tap(box.x + box.width * .25, box.y + box.height * .32);
        await tap(box.x + box.width * .61, box.y + box.height * .70);
        await page.setViewportSize({ width: scene.viewport.width + 60, height: scene.viewport.height - 40 });
        const adjusted = await page.locator('img').boundingBox();
        const marker = await page.locator('#marker').boundingBox();
        assert.ok(Math.abs((marker.x + marker.width / 2 - adjusted.x) / adjusted.width - .61) < .01);
        await page.getByRole('button', { name: 'Confirm point' }).click();
        await page.getByRole('heading', { name: 'Point sent' }).waitFor();
        const { point } = (await photo.read()).json();
        assert.ok(Math.abs(point.x - .61) < .01 && Math.abs(point.y - .70) < .01);
        assert.equal(await page.locator('img').isVisible(), false);
        await page.close();
    }
});

test('the browser retries a confirmation whose response was lost, and clears revoked and expired photos', async t => {
    const stage = await testStage(t);
    const browser = await browserFor(t, stage.tls);
    const from = makeShare(stage);
    const page = await browser.newPage();
    const open = async photo => {
        await page.goto((await photo.publish()).json().link);
        await page.getByRole('heading', { name: 'Point it out' }).waitFor();
    };
    await open(from);
    let sent;
    await page.route('**/api/recipient/*/point', async route => {
        const body = route.request().postData();
        if (!sent) {
            sent = body;
            const committed = await route.fetch();
            assert.equal(committed.status(), 200);
            await route.abort();
        } else {
            assert.equal(body === sent, true);
            await route.continue();
        }
    });
    const pick = page.locator('#pick');
    await pick.focus();
    await pick.press('Enter');
    await pick.press('ArrowRight');
    await page.getByRole('button', { name: 'Confirm point' }).click();
    await page.getByText('Couldn’t confirm delivery.', { exact: false }).waitFor();
    await page.getByRole('button', { name: 'Confirm point' }).click();
    await page.getByRole('heading', { name: 'Point sent' }).waitFor();
    assert.equal((await from.read()).json().point.x, .51);
    const revoked = makeShare(stage);
    const revokedLink = (await revoked.publish()).json().link;
    await page.goto(revokedLink);
    await page.getByRole('heading', { name: 'Point it out' }).waitFor();
    assert.equal((await revoked.read(undefined, 'DELETE')).status, 200);
    await page.getByRole('heading', { name: /Photo unavailable|Link expired/ }).waitFor();
    assert.equal(await page.locator('img').isVisible(), false);
    await page.goto(revokedLink);
    await page.getByRole('heading', { name: 'Link turned off' }).waitFor();
    const expired = makeShare(stage);
    const reply = await expired.publish();
    stage.advance(600_100);
    await page.goto(reply.json().link);
    await page.getByRole('heading', { name: 'Link expired' }).waitFor();
});

test('real OIDC code and PKCE exchange, code replay denial, and refresh rotation', async t => {
    const stage = await testStage(t);
    const identity = await identityFixture({ tls: stage.tls, origin: stage.origin });
    t.after(() => new Promise(resolve => identity.server.close(resolve)));
    const browser = await browserFor(t, stage.tls);
    const page = await browser.newPage();
    page.setDefaultTimeout(10_000);
    const nonce = randomBytes(24).toString('base64url');
    const state = randomBytes(24).toString('base64url');
    const verifier = randomBytes(32).toString('base64url');
    const redirect = stage.origin + '/oauth/callback';
    const authorize = new URL(identity.discovery.authorization_endpoint);
    authorize.search = new URLSearchParams({
        client_id: clientId, response_type: 'code', redirect_uri: redirect, resource: identity.audience,
        scope: 'openid offline_access exchange:send', prompt: 'login consent', state, nonce, code_challenge_method: 'S256',
        code_challenge: createHash('sha256').update(verifier).digest('base64url'),
    });
    const callback = page.waitForRequest(request => request.url().startsWith(redirect + '?'));
    callback.catch(() => {});
    await page.goto(authorize.toString());
    await page.locator('input[name="login"]').fill(senders[0]);
    await page.locator('input[name="password"]').fill('fixture');
    await page.locator('form button').first().click();
    const accept = page.locator('form:has(input[name="prompt"][value="consent"]) button');
    await accept.click();
    const response = new URL((await callback).url());
    assert.equal(response.searchParams.get('state') === state, true);
    const code = response.searchParams.get('code');
    const redeem = fields => http(stage.tls.ca, identity.discovery.token_endpoint, { method: 'POST',
        headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
        body: new URLSearchParams({ client_id: clientId, ...fields }).toString() });
    const request = { grant_type: 'authorization_code', code, code_verifier: verifier, redirect_uri: redirect };
    const tokens = await redeem(request);
    assert.equal(tokens.status, 200);
    const rotate = { grant_type: 'refresh_token', refresh_token: tokens.json().refresh_token };
    const rotated = await redeem(rotate);
    assert.equal(rotated.status, 200);
    assert.equal(rotated.json().refresh_token !== rotate.refresh_token, true);
    assert.equal((await redeem(rotate)).status, 400);
    const authenticate = senderAuthenticator({ issuer: identity.issuer, jwksUrl: identity.discovery.jwks_uri,
        audience: identity.audience, clientId, allowedSenders: new Set(senders) });
    assert.equal((await authenticate('Bearer ' + rotated.json().access_token))?.subject, senders[0]);
    assert.equal(await authenticate('Bearer ' + tokens.json().id_token), null);
    assert.equal((await redeem(request)).status, 400);
});
