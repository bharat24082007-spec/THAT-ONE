import assert from 'node:assert/strict';
import { test } from 'node:test';
import { chromium } from 'playwright-core';
import { runService, share } from './test-service.mjs';

const browserOptions = process.env.THAT_ONE_CHROME
    ? { executablePath: process.env.THAT_ONE_CHROME }
    : { channel: 'chrome' };

test('browser maps touch and mouse through resized and zoomed photo rectangles', async t => {
    const service = await runService(t);
    const browser = await chromium.launch(browserOptions);
    t.after(() => browser.close());
    for (const scene of [
        { viewport: { width: 390, height: 844 }, width: 220, height: 420, touch: true, zoom: 1 },
        { viewport: { width: 1210, height: 740 }, width: 540, height: 260, touch: false, zoom: 1.3 },
    ]) {
        const send = share(service, scene.width, scene.height);
        const { link } = await (await send.publish()).json();
        const page = await browser.newPage({ viewport: scene.viewport, hasTouch: scene.touch, deviceScaleFactor: 2 });
        await page.goto(link);
        await page.getByRole('heading', { name: 'Point it out' }).waitFor();
        assert.equal(new URL(page.url()).hash, '');
        assert.equal(await page.locator('img').evaluate(image => image.naturalWidth), scene.width);
        await page.locator('main').evaluate((main, zoom) => { main.style.zoom = zoom; }, scene.zoom);
        const photoArea = await page.locator('#photo-area').boundingBox();
        await page.mouse.click(photoArea.x + 8, photoArea.y + photoArea.height / 2);
        assert.equal(await page.getByRole('button', { name: 'Confirm point' }).isEnabled(), false);
        const box = await page.locator('img').boundingBox();
        const tap = scene.touch ? page.touchscreen.tap.bind(page.touchscreen) : page.mouse.click.bind(page.mouse);
        await tap(box.x + box.width * .25, box.y + box.height * .32);
        await tap(box.x + box.width * .61, box.y + box.height * .74);
        assert.equal(await page.locator('#marker').isVisible(), true);
        await page.setViewportSize({ width: scene.viewport.width + 70, height: scene.viewport.height - 50 });
        const adjusted = await page.locator('img').boundingBox();
        const marker = await page.locator('#marker').boundingBox();
        assert.ok(Math.abs((marker.x + marker.width / 2 - adjusted.x) / adjusted.width - .61) < .01);
        await page.getByRole('button', { name: 'Confirm point' }).click();
        await page.getByRole('heading', { name: 'Point sent' }).waitFor();
        const { point } = await (await send.read()).json();
        assert.ok(Math.abs(point.x - .61) < .01 && Math.abs(point.y - .74) < .01);
        assert.equal(point.referenceId, send.fields.referenceId);
        assert.equal(await page.locator('img').isVisible(), false);
        await page.close();
    }
});

test('browser retries a dropped confirmation and clears unavailable photos', async t => {
    const service = await runService(t);
    const browser = await chromium.launch(browserOptions);
    t.after(() => browser.close());
    const page = await browser.newPage({ viewport: { width: 540, height: 680 } });
    const send = share(service);
    const { link } = await (await send.publish()).json();
    let first;
    await page.route('**/api/shares/*/point', async route => {
        const body = route.request().postDataJSON();
        if (!first) {
            first = body;
            await route.fetch(); // Commit it at the real server, then lose the browser response.
            await route.abort();
        } else {
            assert.deepEqual(body, first);
            await route.continue();
        }
    });
    await page.goto(link);
    await page.getByRole('heading', { name: 'Point it out' }).waitFor();
    const pick = page.locator('#pick');
    await pick.focus();
    await pick.press('Enter');
    await pick.press('ArrowRight');
    await page.getByRole('button', { name: 'Confirm point' }).click();
    await page.getByText('Couldn’t confirm delivery.', { exact: false }).waitFor();
    await page.getByRole('button', { name: 'Confirm point' }).click();
    await page.getByRole('heading', { name: 'Point sent' }).waitFor();
    assert.equal((await (await send.read()).json()).point.x, .51);
    const revoked = share(service);
    await page.goto((await (await revoked.publish()).json()).link);
    await page.getByRole('heading', { name: 'Point it out' }).waitFor();
    await revoked.revoke();
    await page.getByRole('heading', { name: 'Link turned off' }).waitFor();
    assert.equal(await page.locator('img').isVisible(), false);
    const expired = share(service);
    const expiredLink = (await (await expired.publish()).json()).link;
    service.advance(600_001);
    await page.goto(expiredLink);
    await page.getByRole('heading', { name: 'Link expired' }).waitFor();
});

test('narrow dark viewport supports keyboard adjustment, accessible feedback and connection recovery', async t => {
    const service = await runService(t);
    const browser = await chromium.launch(browserOptions);
    t.after(() => browser.close());
    const page = await browser.newPage({ viewport: { width: 320, height: 570 }, colorScheme: 'dark' });
    const send = share(service, 280, 400);
    const { link } = await (await send.publish()).json();
    let fail = true;
    await page.route('**/api/shares/*/photo', async route => {
        if (fail) { fail = false; await route.abort(); }
        else await route.continue();
    });
    await page.goto(link);
    await page.getByRole('heading', { name: 'Couldn’t open photo' }).waitFor();
    await page.getByRole('button', { name: 'Try again' }).click();
    await page.getByRole('heading', { name: 'Point it out' }).waitFor();
    await page.locator('html').evaluate(element => { element.style.fontSize = '200%'; });
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
    const pick = page.getByRole('button', { name: 'Choose a point on the photo' });
    await pick.focus();
    await pick.press('Enter');
    await pick.press('Shift+ArrowUp');
    assert.match(await page.locator('#position').textContent(), /from left.*from top/);
    await page.keyboard.press('Tab');
    assert.equal(await page.locator('#confirm').evaluate(button => button === document.activeElement), true);
    await page.keyboard.press('Enter');
    const title = page.getByRole('heading', { name: 'Point sent' });
    await title.waitFor();
    assert.equal(await title.evaluate(heading => heading === document.activeElement), true);
    assert.equal((await (await send.read()).json()).point.y, .498);
    await page.goto(service.origin);
    await page.getByRole('heading', { name: 'Photo unavailable' }).waitFor();
    assert.equal(await pick.isVisible(), false);
});
