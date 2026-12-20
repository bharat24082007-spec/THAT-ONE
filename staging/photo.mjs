import { inflateSync } from 'node:zlib';
import { inspectPng } from '../exchange/server.mjs';

// Accept the upright RGB/RGBA subset sent by Android. Strip all optional
// chunks and verify complete bounded scanlines before publishing the original pixels.
export function canonicalPhoto(input) {
    const { width, height, bytes } = inspectPng(input);
    const channels = bytes[25] === 2 ? 3 : 4;
    const stride = width * channels + 1;
    const retained = [bytes.subarray(0, 33)];
    const compressed = [];
    let ended = false;
    let originalOffset = 8;
    while (originalOffset < input.length) {
        const length = input.readUInt32BE(originalOffset);
        const end = originalOffset + 12 + length;
        const type = input.toString('latin1', originalOffset + 4, originalOffset + 8);
        if (!/^[A-Za-z]{2}[A-Z][A-Za-z]$/.test(type)) throw new Error('Invalid PNG chunk');
        if (type === 'IDAT') {
            if (ended) throw new Error('Noncontiguous PNG data');
            compressed.push(input.subarray(originalOffset + 8, end - 4));
            retained.push(input.subarray(originalOffset, end));
        } else {
            if (compressed.length) ended = true;
            if (type === 'IEND') retained.push(input.subarray(originalOffset, end));
        }
        originalOffset = end;
    }
    const packed = Buffer.concat(compressed);
    const { buffer, engine } = inflateSync(packed, { maxOutputLength: stride * height, info: true });
    if (buffer.length !== stride * height || engine.bytesWritten !== packed.length) throw new Error('Invalid scanlines');
    for (let index = 0; index < buffer.length; index += stride) {
        if (buffer[index] > 4) throw new Error('Invalid PNG filter');
    }
    return { width, height, bytes: Buffer.concat(retained) };
}
