const title = document.querySelector('#title');
const status = document.querySelector('#status');
const area = document.querySelector('#photo-area');
const image = document.querySelector('#reference');
const pick = document.querySelector('#pick');
const marker = document.querySelector('#marker');
const confirm = document.querySelector('#confirm');
const retry = document.querySelector('#retry');
const privacy = document.querySelector('#privacy');
const position = document.querySelector('#position');
const link = location.hash.slice(1).match(/^([0-9a-f-]{36})\.([\w-]{43})$/);
// Keep the capability in this document's memory. A reload requires reopening the original link.
if (location.hash) history.replaceState(null, '', location.pathname);
const remote = document.head.dataset.transport === 'remote';
const path = link && (remote ? '/api/recipient/' : '/api/shares/') + link[1];
const headers = link && { Authorization: 'Bearer ' + link[2] };
let reference, point, operation, photoUrl, poll, localDeadline, csrf, finished = false;
let submitting = false;
let checking = false;

function closePhoto() {
    clearInterval(poll);
    area.hidden = confirm.hidden = privacy.hidden = true;
    if (photoUrl) URL.revokeObjectURL(photoUrl);
    photoUrl = undefined;
    image.removeAttribute('src');
}

function end(heading, message) {
    const restoreFocus = submitting || document.activeElement !== document.body;
    finished = true;
    closePhoto();
    retry.hidden = true;
    title.textContent = heading;
    status.textContent = message;
    if (restoreFocus) title.focus();
}

function unavailable(error) {
    if (error === 'expired') end('Link expired', 'Ask the sender for a new link.');
    else if (error === 'revoked') end('Link turned off', 'Ask the sender for a new link.');
    else end('Photo unavailable', 'Ask the sender to share the photo again.');
}

async function request(suffix = '', options = {}) {
    const response = await fetch(path + suffix, {
        ...options, headers: { ...(remote ? {} : headers), ...options.headers },
        cache: 'no-store', redirect: 'error', signal: AbortSignal.timeout(6000),
    });
    if (!response.ok) {
        const { error } = await response.json();
        throw Object.assign(new Error(error), { code: response.status >= 500 ? 'unavailable_transient' : error });
    }
    return response;
}

async function open() {
    if (!path) return unavailable();
    retry.hidden = true;
    try {
        if (remote && !csrf) {
            ({ csrf } = await (await request('/session', { method: 'POST', headers })).json());
        }
        reference = await (await request()).json();
        localDeadline = performance.now() + (remote ? reference.remainingMs : reference.expiresAt - Date.now());
        if (reference.state === 'confirmed') return end('Point sent', 'The sender can now open the camera.');
        photoUrl = URL.createObjectURL(await (await request('/photo')).blob());
        await new Promise((resolve, reject) => {
            image.onload = resolve;
            image.onerror = reject;
            image.src = photoUrl;
        });
        if (image.naturalWidth !== reference.width || image.naturalHeight !== reference.height) return unavailable();
        title.textContent = 'Point it out';
        status.textContent = 'Tap the exact detail. Tap again to move the point, then confirm.';
        area.hidden = confirm.hidden = privacy.hidden = false;
        poll = setInterval(checkActive, remote ? 3000 : 1500);
    } catch (error) {
        if (error.code && !['try_later', 'unavailable_transient'].includes(error.code)) return unavailable(error.code);
        closePhoto();
        title.textContent = 'Couldn’t open photo';
        status.textContent = 'Check the connection and try again.';
        retry.hidden = false;
    }
}

async function checkActive() {
    if (finished || submitting || checking) return;
    if (performance.now() >= localDeadline) return unavailable('expired');
    checking = true;
    try {
        const current = await (await request()).json();
        if (current.state === 'confirmed') end('Point sent', 'The sender can now open the camera.');
    } catch (error) {
        if (error.code && !['try_later', 'unavailable_transient'].includes(error.code)) unavailable(error.code);
    } finally {
        checking = false;
    }
}

function select(x, y) {
    if (finished || submitting || operation) return;
    point = { x, y };
    marker.style.left = `${x * 100}%`;
    marker.style.top = `${y * 100}%`;
    marker.hidden = false;
    confirm.disabled = false;
    position.textContent = Math.round(x * 100) + '% from left, ' + Math.round(y * 100) + '% from top.';
}

pick.addEventListener('click', event => {
    if (event.detail === 0) return select(point?.x ?? .5, point?.y ?? .5);
    const rect = image.getBoundingClientRect();
    const x = (event.clientX - rect.left) / rect.width;
    const y = (event.clientY - rect.top) / rect.height;
    if (x >= 0 && x <= 1 && y >= 0 && y <= 1) select(x, y);
});

pick.addEventListener('keydown', event => {
    const step = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] }[event.key];
    if (!step) return;
    event.preventDefault();
    const clamp = value => Math.min(1, Math.max(0, value));
    const increment = event.shiftKey ? .002 : .01;
    select(clamp((point?.x ?? .5) + step[0] * increment), clamp((point?.y ?? .5) + step[1] * increment));
});

confirm.addEventListener('click', async () => {
    if (!point || finished || submitting) return;
    submitting = true;
    confirm.disabled = true;
    if (!operation) {
        const { schemaVersion, referenceId, width, height } = reference;
        operation = { schemaVersion, referenceId, width, height, ...point, operationId: crypto.randomUUID() };
    }
    try {
        await request('/point', { method: 'POST', headers: { 'Content-Type': 'application/json',
            ...(remote ? { 'X-CSRF-Token': csrf } : {}) },
            body: JSON.stringify(operation) });
        end('Point sent', 'The sender can now open the camera.');
    } catch (error) {
        if (error.code === 'already_confirmed') end('Point already sent', 'The sender has a confirmed point.');
        else if (error.code && !['try_later', 'unavailable_transient'].includes(error.code)) unavailable(error.code);
        else {
            status.textContent = 'Couldn’t confirm delivery. Retry to send the same point.';
            confirm.disabled = false;
        }
    } finally {
        submitting = false;
    }
});
retry.addEventListener('click', open);
window.addEventListener('hashchange', () => {
    if (location.hash) location.reload();
});
document.addEventListener('visibilitychange', () => {
    if (reference && document.visibilityState === 'visible') checkActive();
});
open();
