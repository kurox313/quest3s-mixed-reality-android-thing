// Tests for the browser preview: geometry and the dev server.
// Run: node --test preview/test/*.test.mjs
// SPDX-License-Identifier: GPL-3.0-or-later
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { request } from 'node:http';
import { createPreviewServer, hostLabel } from '../server.mjs';

const require = createRequire(import.meta.url);
const M = require('../math.js');
const near = (a, b, eps = 1e-6) => assert.ok(Math.abs(a - b) < eps, `${a} ≈ ${b}`);

test('camera looks down -z at yaw 0 and turns left with positive yaw', () => {
  const b0 = M.basis(0, 0);
  near(b0.f.z, -1); near(b0.r.x, 1); near(b0.u.y, 1);
  const b1 = M.basis(Math.PI / 2, 0);
  near(b1.f.x, -1); // facing -x, which is to the left
});

test('the center of the screen casts a ray straight ahead', () => {
  const cam = { pos: M.v(0, 1.6, 0), yaw: 0.3, pitch: -0.2 };
  const d = M.rayDir(cam, 0, 0, 900);
  const f = M.basis(0.3, -0.2).f;
  near(d.x, f.x); near(d.y, f.y); near(d.z, f.z);
});

test('the view matrix puts a point ahead of the camera on the -z axis of the view', () => {
  const cam = { pos: M.v(1, 1.6, 2), yaw: 0.7, pitch: 0.1 };
  const f = M.basis(cam.yaw, cam.pitch).f;
  const q = M.add(cam.pos, M.scale(f, 2)); // 2 m straight ahead
  const m = M.viewMatrix(cam);
  const S = M.PX_PER_METER, p = [q.x * S, -q.y * S, q.z * S];
  const X = m[0] * p[0] + m[4] * p[1] + m[8] * p[2] + m[12];
  const Y = m[1] * p[0] + m[5] * p[1] + m[9] * p[2] + m[13];
  const Z = m[2] * p[0] + m[6] * p[1] + m[10] * p[2] + m[14];
  near(X, 0, 1e-6); near(Y, 0, 1e-6); near(Z, -2 * S, 1e-6);
});

test('faceYaw turns a window toward the viewer', () => {
  const q = M.v(1, 1.5, -1);
  const ry = M.faceYaw(q, M.v(0, 1.6, 0));
  const n = M.axes(ry).N;
  const toCam = M.norm(M.sub(M.v(0, 1.5, 0), q));
  near(M.dot(n, toCam), 1);
});

const room = { minX: -2, maxX: 2, minZ: -3, maxZ: 1, height: 2.5, desks: [{ minX: 0.5, maxX: 1.5, minZ: -2.9, maxZ: -2.3, top: 0.75 }] };

test('a window released near a wall lies flat on it, inside the wall', () => {
  const s = M.snap({ q: M.v(1.9, 1.4, -1), w: 0.6, h: 0.4, ry: -1.2 }, room);
  assert.equal(s.snapped, 'wall:right');
  near(s.q.x, 2 - 0.01); near(s.ry, -Math.PI / 2);
  const t = M.snap({ q: M.v(1.9, 1.4, -2.95), w: 0.6, h: 0.4, ry: 0 }, room);
  assert.ok(t.snapped); // nearest wall wins
  const u = M.snap({ q: M.v(-1.95, 1.4, 0.9), w: 1.6, h: 0.4, ry: 0 }, room);
  assert.ok(u.q.z <= 1 - 0.8 + 1e-9 || u.q.x >= -2 + 0.8 - 1e-9, 'window stays fully on the wall');
});

test('a window released just above a desk stands on it', () => {
  const s = M.snap({ q: M.v(1, 0.75 + 0.15 + 0.1, -2.6), w: 0.3, h: 0.3, ry: 0.2 }, room);
  assert.equal(s.snapped, 'desk');
  near(s.q.y - 0.15, 0.755);
  near(s.ry, 0.2);
});

test('a window in the middle of the room stays where it is', () => {
  const s = M.snap({ q: M.v(0, 1.5, -1), w: 0.6, h: 0.4, ry: 0.3 }, room);
  assert.equal(s.snapped, null);
});

test('plugin ids become safe host names', () => {
  assert.equal(hostLabel('launcher.clock'), 'launcher-clock');
  assert.equal(hostLabel('io.github.Some_One.my plugin'), 'io-github-some-one-my-plugin');
});

function get(port, path, host) {
  return new Promise((resolve, reject) => {
    const req = request({ host: '127.0.0.1', port, path, headers: { Host: host || `localhost:${port}` } }, (res) => {
      let body = ''; res.on('data', (c) => { body += c; }); res.on('end', () => resolve({ status: res.statusCode, headers: res.headers, body }));
    });
    req.on('error', reject); req.end();
  });
}

test('the server lists plugins and serves each from its own origin with the headset CSP', async () => {
  const server = createPreviewServer({ port: 0, watchFiles: false });
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const port = server.address().port;
  try {
    const list = JSON.parse((await get(port, '/api/plugins')).body);
    const clock = list.find((p) => p.manifest && p.manifest.id === 'launcher.clock');
    assert.ok(clock, 'built-in clock is listed');
    assert.equal(clock.errors.length, 0);
    const page = await get(port, '/', `${clock.host}.plugin.localhost:${port}`);
    assert.equal(page.status, 200);
    assert.match(page.headers['content-security-policy'], /frame-src 'none'/);
    const sdk = await get(port, '/__host/spatial-plugin.js', `${clock.host}.plugin.localhost:${port}`);
    assert.match(sdk.body, /window\.spatial|'spatial'/);
    assert.notEqual((await get(port, '/%2e%2e/server.mjs', `${clock.host}.plugin.localhost:${port}`)).status, 200); // URL parsing already removes the ..
    assert.equal((await get(port, '/server.mjs')).status, 404);
    assert.equal((await get(port, '/')).status, 200);
  } finally {
    server.close();
  }
});
