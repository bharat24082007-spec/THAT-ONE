import { createRemoteJWKSet, jwtVerify } from 'jose';

export function httpsUrl(value) {
    const url = new URL(value);
    if (url.protocol !== 'https:' || url.username || url.password || url.hash || url.search) {
        throw new Error('Expected an HTTPS URL');
    }
    return url;
}

export function senderAuthenticator({ issuer, jwksUrl, audience, clientId, allowedSenders }) {
    httpsUrl(issuer);
    if (!audience || !clientId || !(allowedSenders instanceof Set)) throw new Error('Sender policy is required');
    const jwks = createRemoteJWKSet(httpsUrl(jwksUrl), { timeoutDuration: 3000 });
    return async header => {
        const token = header?.match(/^Bearer ([\w.-]{1,4096})$/)?.[1];
        if (!token) return null;
        try {
            const { payload } = await jwtVerify(token, jwks, {
                issuer, audience, algorithms: ['RS256'], typ: 'at+jwt',
                requiredClaims: ['sub', 'iat', 'exp', 'jti', 'client_id', 'scope'],
                maxTokenAge: '5 minutes', clockTolerance: 5,
            });
            if (payload.client_id === clientId && payload.exp - payload.iat <= 300 &&
                allowedSenders.has(payload.sub) && typeof payload.scope === 'string' &&
                payload.scope.split(' ').includes('exchange:send')) {
                return { subject: payload.sub, expiresAt: payload.exp * 1000 };
            }
        } catch {
            // Provider errors and invalid credentials are denied without recording token details.
        }
        return null;
    };
}
