import { createHash, randomBytes } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { readFileSync, unlinkSync, writeFileSync } from 'node:fs';
import { createServer, request as httpsRequest } from 'node:https';
import { join } from 'node:path';
import { Provider } from 'oidc-provider';
import { exportJWK, generateKeyPair } from 'jose';

export const clientId = 'that-one-android-fixture';
export const senders = ['fixture-sender', 'fixture-other'];
export const digest = content => createHash('sha256').update(content).digest('base64url');

export function certificates(directory) {
    const openssl = process.env.THAT_ONE_OPENSSL ?? 'openssl';
    const run = args => execFileSync(openssl, args, { cwd: directory, stdio: 'pipe' });
    writeFileSync(join(directory, 'leaf.ext'),
        'basicConstraints=critical,CA:FALSE\nkeyUsage=critical,digitalSignature,keyEncipherment\nextendedKeyUsage=serverAuth\nsubjectAltName=DNS:localhost,IP:127.0.0.1\n');
    run(['req', '-x509', '-newkey', 'rsa:2048', '-sha256', '-noenc', '-days', '2', '-subj',
        '/CN=THAT ONE localhost test root', '-keyout', 'ca.key', '-out', 'ca.crt']);
    run(['req', '-new', '-newkey', 'rsa:2048', '-sha256', '-noenc', '-subj',
        '/CN=localhost', '-keyout', 'tls.key', '-out', 'leaf.csr']);
    run(['x509', '-req', '-in', 'leaf.csr', '-CA', 'ca.crt', '-CAkey', 'ca.key', '-CAcreateserial',
        '-days', '2', '-extfile', 'leaf.ext', '-out', 'tls.crt']);
    unlinkSync(join(directory, 'ca.key'));
    return readCertificates(directory);
}

export function readCertificates(directory) {
    return {
        ca: readFileSync(join(directory, 'ca.crt')),
        cert: readFileSync(join(directory, 'tls.crt')),
        key: readFileSync(join(directory, 'tls.key')),
    };
}

export async function listen(server, port = 0) {
    await new Promise((resolve, reject) => {
        server.once('error', reject);
        server.listen(port, '127.0.0.1', resolve);
    });
    return 'https://localhost:' + server.address().port;
}

export async function reservePort() {
    const server = createServer();
    await listen(server);
    const port = server.address().port;
    await new Promise(resolve => server.close(resolve));
    return port;
}

export async function identityFixture({ tls, origin, port = 0, androidFixture = false }) {
    const server = createServer(tls);
    const issuer = await listen(server, port);
    const audience = origin + '/api/sender';
    const { privateKey } = await generateKeyPair('RS256', { extractable: true });
    const key = { ...await exportJWK(privateKey), use: 'sig', alg: 'RS256', kid: 'localhost-only' };
    const registered = id => ({
        client_id: id,
        // The workstation browser suite uses a public web client. The Android
        // localhost rehearsal uses a native client's private-use redirect.
        application_type: androidFixture ? 'native' : 'web', token_endpoint_auth_method: 'none',
        response_types: ['code'], grant_types: ['authorization_code', 'refresh_token'],
        redirect_uris: androidFixture
            ? ['com.thatone.app:/oauth/callback', 'com.thatone.app.rehearsal:/oauth/callback']
            : [origin + '/oauth/callback'],
    });
    const provider = new Provider(issuer, {
        clients: [registered(clientId), registered('different-test-client')],
        jwks: { keys: [key] },
        cookies: { keys: [randomBytes(32).toString('base64url')] },
        conformIdTokenClaims: true,
        ttl: { AccessToken: 120, RefreshToken: 1200 },
        pkce: { required: () => true },
        rotateRefreshToken: true,
        async findAccount(_ctx, id) {
            if (senders.includes(id)) return { accountId: id, async claims() { return { sub: id }; } };
        },
        features: {
            devInteractions: { enabled: true },
            resourceIndicators: {
                enabled: true, useGrantedResource: () => true,
                getResourceServerInfo: (_context, resource) => ({
                    audience: resource, scope: 'exchange:send', accessTokenFormat: 'jwt',
                    accessTokenTTL: 120, jwt: { sign: { alg: 'RS256' } },
                }),
            },
        },
    });
    const handle = provider.callback();
    server.on('request', (request, response) => {
        response.setHeader('Referrer-Policy', 'no-referrer');
        response.setHeader('Content-Security-Policy',
            `default-src 'self'; style-src 'self' 'unsafe-inline'; form-action 'self' ${origin}` +
            (androidFixture ? ' com.thatone.app: com.thatone.app.rehearsal:' : '') + "; frame-ancestors 'none'");
        handle(request, response);
    });
    const response = await http(tls.ca, issuer + '/.well-known/openid-configuration');
    return { server, issuer, audience, discovery: response.json() };
}

export function http(ca, url, { method, headers, body } = {}) {
    return new Promise((resolve, reject) => {
        const request = httpsRequest(url, { ca, method, headers, agent: false, timeout: 7000 }, response => {
            const chunks = [];
            response.on('data', chunk => chunks.push(chunk));
            response.on('error', reject);
            response.on('end', () => {
                const bytes = Buffer.concat(chunks);
                resolve({ status: response.statusCode, headers: response.headers, bytes,
                    json: () => JSON.parse(bytes.toString('utf8')) });
            });
        });
        request.on('timeout', () => request.destroy(new Error('Test request timed out')));
        request.on('error', reject);
        request.end(body);
    });
}
