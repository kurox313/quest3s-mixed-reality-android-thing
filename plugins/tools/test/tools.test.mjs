// Run: node --test plugins/tools/test/*.test.mjs
// SPDX-License-Identifier: GPL-3.0-or-later
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readdirSync, readFileSync, mkdtempSync, writeFileSync, mkdirSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { tmpdir } from 'node:os';
import { fileURLToPath } from 'node:url';
import { inflateRawSync } from 'node:zlib';
import { createRequire } from 'node:module';
import { validateManifest, compareSemver, isValidPermission, isSafePath } from '../lib/manifest.mjs';
import { createZip, crc32 } from '../lib/zip.mjs';
import { buildCsp } from '../lib/csp.mjs';
import { validateIndex } from '../lib/index.mjs';
import { checkFolder } from '../spk.mjs';

const PLUGINS = join(dirname(fileURLToPath(import.meta.url)), '..', '..');
const base = () => ({
  manifestVersion: 1, id: 'io.github.someone.thing', name: 'Thing', version: '1.0.0',
  contributes: { widgets: [{ id: 'w', name: 'W', entry: 'index.html', size: { width: 0.3, height: 0.3 } }] },
});

test('every manifest in the repo is valid', () => {
  const dirs = ['builtin', 'system'].flatMap((g) => readdirSync(join(PLUGINS, g)).map((d) => join(PLUGINS, g, d)));
  for (const d of dirs) assert.deepEqual(checkFolder(d, { allowReserved: true }).errors, [], d);
  assert.deepEqual(checkFolder(join(PLUGINS, 'starter-kit')).errors, []);
});

test('validator catches common mistakes', () => {
  assert.deepEqual(validateManifest(base()).errors, []);
  const bad = (mut) => { const m = base(); mut(m); return validateManifest(m).errors; };
  assert.ok(bad((m) => { m.id = 'Thing'; }).some((e) => e.startsWith('id')));
  assert.ok(bad((m) => { m.id = 'launcher.x'; }).some((e) => e.includes('reserved')));
  assert.ok(bad((m) => { m.version = '1.0'; }).some((e) => e.startsWith('version')));
  assert.ok(bad((m) => { m.contributes.widgets[0].entry = '../x.html'; }).some((e) => e.includes('relative path')));
  assert.ok(bad((m) => { m.permissions = ['camera']; }).some((e) => e.includes('unknown permission')));
  assert.ok(bad((m) => { m.contributes.palmActions = [{ id: 'a', label: 'A', command: 'go' }]; }).some((e) => e.includes('background')));
  assert.ok(bad((m) => { m.contributes.palmActions = [{ id: 'a', label: 'A', opens: 'nope' }]; }).some((e) => e.includes('not in contributes.panels')));
  assert.ok(bad((m) => { m.contributes.themes = [{ id: 't', name: 'T', tokens: { accent: 'red;x' } }]; }).some((e) => e.includes('invalid value')));
  assert.ok(bad((m) => { m.extra = 1; }).some((e) => e.includes('unknown field')));
  assert.ok(validateManifest(base(), { fileExists: () => false }).errors.some((e) => e.includes('not in the plugin folder')));
});

test('permissions, paths and versions', () => {
  assert.ok(isValidPermission('network:api.example.com'));
  assert.ok(isValidPermission('network:*.example.com'));
  assert.ok(!isValidPermission('network:http://x.com'));
  assert.ok(!isValidPermission('network:localhost'));
  assert.ok(isSafePath('a/b.html') && !isSafePath('a/../b') && !isSafePath('/a') && !isSafePath('a\\b'));
  assert.equal(compareSemver('1.0.0-beta', '1.0.0'), -1);
  assert.equal(compareSemver('1.10.0', '1.9.0'), 1);
});

test('zip is readable and reproducible', () => {
  const files = [{ name: 'b.txt', data: Buffer.from('hello hello hello hello') }, { name: 'a/x.json', data: Buffer.from('{}') }];
  const z1 = createZip(files); const z2 = createZip([...files].reverse());
  assert.deepEqual(z1, z2);
  // Walk local headers and inflate each entry.
  let off = 0; const seen = {};
  while (z1.readUInt32LE(off) === 0x04034b50) {
    const method = z1.readUInt16LE(off + 8); const crc = z1.readUInt32LE(off + 14);
    const csize = z1.readUInt32LE(off + 18); const nlen = z1.readUInt16LE(off + 26);
    const name = z1.subarray(off + 30, off + 30 + nlen).toString();
    const body = z1.subarray(off + 30 + nlen, off + 30 + nlen + csize);
    const data = method === 8 ? inflateRawSync(body) : body;
    assert.equal(crc32(data), crc);
    seen[name] = data.toString();
    off += 30 + nlen + csize;
  }
  assert.deepEqual(seen, { 'a/x.json': '{}', 'b.txt': 'hello hello hello hello' });
});

test('csp only lists granted hosts', () => {
  const csp = buildCsp(['network:api.open-meteo.com', 'notifications']);
  assert.match(csp, /connect-src 'self' https:\/\/api\.open-meteo\.com wss:\/\/api\.open-meteo\.com/);
  assert.match(buildCsp([]), /connect-src 'self';/);
  assert.doesNotMatch(csp, /unsafe-eval/);
});

test('community index rules', () => {
  const index = JSON.parse(readFileSync(join(PLUGINS, '..', 'community', 'index.json'), 'utf8'));
  assert.deepEqual(validateIndex(index).errors, []);
  const entry = { id: 'io.github.a.b', name: 'B', version: '1.0.0', author: 'a', download: 'https://x.test/b.zip',
    sha256: 'a'.repeat(64), size: 10, permissions: [], kinds: ['widgets'], source: 'https://x.test' };
  assert.deepEqual(validateIndex({ indexVersion: 1, plugins: [entry] }).errors, []);
  assert.ok(validateIndex({ indexVersion: 1, plugins: [{ ...entry, download: 'http://x.test/b.zip' }] }).errors.length > 0);
  assert.ok(validateIndex({ indexVersion: 1, plugins: [entry, entry] }).errors.some((e) => e.includes('twice')));
});

test('pack refuses remote scripts', () => {
  const dir = mkdtempSync(join(tmpdir(), 'spk-'));
  writeFileSync(join(dir, 'manifest.json'), JSON.stringify(base()));
  writeFileSync(join(dir, 'index.html'), '<script src="https://cdn.example.com/x.js"></script>');
  assert.ok(checkFolder(dir).errors.some((e) => e.includes('internet')));
});

test('calculator engine never uses eval and gets percent right', () => {
  const calc = createRequire(import.meta.url)(join(PLUGINS, 'builtin', 'calculator', 'engine.js'));
  assert.equal(calc.evaluate('2+3*4'), 14);
  assert.equal(calc.evaluate('50+10%'), 55);
  assert.equal(calc.format(0.1 + 0.2), '0.3');
  assert.throws(() => calc.evaluate('1/0'));
  assert.throws(() => calc.evaluate('alert(1)'));
});
