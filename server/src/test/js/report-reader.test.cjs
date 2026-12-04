const assert = require('node:assert/strict');
const test = require('node:test');
const { webcrypto } = require('node:crypto');
const readReport = require('../../main/resources/static/report-reader.js');
const coverage = require('../../main/resources/static/report-coverage.js');

const { subtle } = webcrypto;
const device = 'synthetic-phone';
const encode = value => Buffer.from(value).toString('base64url');

async function slice(key, to, kind = 'digest', owner = device) {
  const iv = webcrypto.getRandomValues(new Uint8Array(12));
  const imported = await subtle.importKey('raw', key, 'AES-GCM', false, ['encrypt']);
  const blob = await subtle.encrypt({ name: 'AES-GCM', iv, additionalData: Buffer.from('ff-report|' + owner) },
    imported, Buffer.from(JSON.stringify({ kind, from: to - 1, to })));
  return { to, blob: encode(Buffer.concat([iv, Buffer.from(blob)])) };
}

test('a reader with both keys opens interleaved summaries and pictures after rotation', async () => {
  const old = Buffer.alloc(32, 1);
  const next = Buffer.alloc(32, 2);
  const reports = await Promise.all([slice(old, 1), slice(next, 2), slice(old, 3, 'shot'), slice(next, 4)]);
  const result = await readReport(subtle, [encode(next), encode(old)], device, reports);
  assert.deepEqual(result.items.map(item => item.to), [1, 2, 3, 4]);
  assert.deepEqual(result.unreadable, []);
});

test('a corrupt slice, missing key or wrong device leaves later valid reports readable', async () => {
  const key = Buffer.alloc(32, 3);
  const unknown = Buffer.alloc(32, 4);
  const reports = await Promise.all([
    slice(unknown, 1), { to: 2, blob: 'invalid!blob' }, slice(key, 3, 'digest', 'other-phone'), slice(key, 4),
  ]);
  const result = await readReport(subtle, [encode(key)], device, reports);
  assert.deepEqual(result.items.map(item => item.to), [4]);
  assert.deepEqual(result.unreadable.map(item => item.to), [1, 2, 3]);
  const status = { online: true, alertsAvailable: true, unreadable: result.unreadable };
  assert.equal(coverage(result.items, 3, 4, status).state, 'partial');
  assert.equal(coverage(result.items, 3.5, 4, status).state, 'available');
});
