import { randomBytes } from 'node:crypto';
import { createExchange } from './server.mjs';

const setupKey = randomBytes(18).toString('base64url');
const port = 8347;
createExchange({ setupKey, port }).listen(port, '127.0.0.1', () => {
    process.stdout.write('THAT ONE exchange is listening on 127.0.0.1:8347.\n');
    process.stdout.write('Private setup key (shown once in this terminal): ' + setupKey + '\n');
});
