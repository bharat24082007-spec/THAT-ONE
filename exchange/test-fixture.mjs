import { crc32, deflateSync } from 'node:zlib';

export function fixturePng(width = 220, height = 140) {
    const header = Buffer.alloc(13);
    header.writeUInt32BE(width);
    header.writeUInt32BE(height, 4);
    header[8] = 8;
    header[9] = 2;
    const scanlines = Buffer.alloc(height * (width * 3 + 1));
    for (let y = 0; y < height; y++) {
        for (let x = 0; x < width; x++) {
            const offset = y * (width * 3 + 1) + x * 3 + 1;
            scanlines[offset] = (x * 3 + y) % 256;
            scanlines[offset + 1] = (y * 3 + 80) % 256;
            scanlines[offset + 2] = (x * 2 + y * 2) % 256;
        }
    }
    return Buffer.concat([
        Buffer.from('89504e470d0a1a0a', 'hex'),
        chunk('IHDR', header),
        chunk('IDAT', deflateSync(scanlines)),
        chunk('IEND', Buffer.alloc(0)),
    ]);
}

export function chunk(type, data) {
    const body = Buffer.concat([Buffer.from(type), data]);
    const prefix = Buffer.alloc(4), suffix = Buffer.alloc(4);
    prefix.writeUInt32BE(data.length);
    suffix.writeUInt32BE(crc32(body));
    return Buffer.concat([prefix, body, suffix]);
}
