import test from 'node:test';
import assert from 'node:assert/strict';
import { normalizeHeartbeatPayload } from '../src/validation.js';

const base = {
  schema: 1,
  installId: '12345678-1234-1234-1234-123456789abc',
  deviceUid: 'GPK-ABCD-EF01-2345-6789-ABCD',
  appVersion: '4.6.28-min',
  versionCode: 628,
  androidRelease: '16',
  brand: 'vivo',
  model: 'V2426A',
  checkedAtMs: 1800000000000
};

test('normalizes a minimal daily-active heartbeat', () => {
  const payload = normalizeHeartbeatPayload(base);
  assert.equal(payload.deviceUid, 'GPK-ABCD-EF01-2345-6789-ABCD');
  assert.equal(payload.versionCode, 628);
  assert.equal(payload.day, '2027-01-15');
  assert.equal(payload.brand, 'vivo');
  assert.equal(payload.model, 'V2426A');
});

test('rejects heartbeat identity and version errors', () => {
  assert.throws(() => normalizeHeartbeatPayload({ ...base, deviceUid: 'BAD' }), /deviceUid/);
  assert.throws(() => normalizeHeartbeatPayload({ ...base, installId: 'short' }), /installId/);
  assert.throws(() => normalizeHeartbeatPayload({ ...base, appVersion: '' }), /appVersion/);
  assert.throws(() => normalizeHeartbeatPayload({ ...base, versionCode: 0 }), /appVersion/);
});

test('sanitizes heartbeat metadata and clamps day to UTC', () => {
  const payload = normalizeHeartbeatPayload({
    ...base,
    brand: 'vivo\n\u0000',
    model: 'x'.repeat(200),
    checkedAtMs: 0
  });
  assert.equal(payload.brand, 'vivo');
  assert.equal(payload.model.length <= 60, true);
  assert.match(payload.day, /^\d{4}-\d{2}-\d{2}$/);
});
