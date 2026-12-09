#!/usr/bin/env node
// spk: the spatial plugin kit command line tool. Needs only Node.js 18+.
//
//   node plugins/tools/spk.mjs new my-plugin           copy the starter kit
//   node plugins/tools/spk.mjs serve my-plugin         test on your computer
//   node plugins/tools/spk.mjs serve my-plugin --lan   ...or from the headset browser
//   node plugins/tools/spk.mjs validate my-plugin      check the manifest and files
//   node plugins/tools/spk.mjs pack my-plugin          build the .zip to publish
//   node plugins/tools/spk.mjs check-index community/index.json
//
// SPDX-License-Identifier: GPL-3.0-or-later
import { createHash } from 'node:crypto';
import { cpSync, existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve, basename } from 'node:path';
import { fileURLToPath } from 'node:url';
import { validateManifest } from './lib/manifest.mjs';
import { listPluginFiles, readManifest, folderSize, MAX_PACKAGE_BYTES, MAX_PACKAGE_FILES } from './lib/files.mjs';
import { createZip } from './lib/zip.mjs';
import { validateIndex, KINDS } from './lib/index.mjs';
import { serve } from './lib/serve.mjs';

const HERE = dirname(fileURLToPath(import.meta.url));
const PLUGINS_DIR = resolve(HERE, '..');

function parseArgs(argv) {
  const positional = []; const flags = {};
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a.startsWith('--')) {
      const [k, v] = a.slice(2).split('=');
      if (v !== undefined) flags[k] = v;
      else if (argv[i + 1] !== undefined && !argv[i + 1].startsWith('--') && ['port', 'out', 'id', 'name', 'download'].includes(k)) flags[k] = argv[++i];
      else flags[k] = true;
    } else positional.push(a);
  }
  return { positional, flags };
}

export function checkFolder(dir, { allowReserved = false } = {}) {
  const errors = []; let warnings = [];
  if (!existsSync(join(dir, 'manifest.json'))) return { errors: [`${dir}: no manifest.json`], warnings, manifest: null };
  let manifest;
  try { manifest = readManifest(dir); } catch (e) { return { errors: [e.message], warnings, manifest: null }; }
  const files = listPluginFiles(dir);
  const fileSet = new Set(files);
  const res = validateManifest(manifest, { fileExists: (p) => fileSet.has(p), allowReserved });
  errors.push(...res.errors); warnings = res.warnings;
  if (files.length > MAX_PACKAGE_FILES) errors.push(`too many files (${files.length}); the limit is ${MAX_PACKAGE_FILES}`);
  const size = folderSize(dir, files);
  if (size > MAX_PACKAGE_BYTES) errors.push(`plugin is ${(size / 1048576).toFixed(1)} MB; the limit is ${MAX_PACKAGE_BYTES / 1048576} MB`);
  for (const f of files) {
    if (/\.html?$/.test(f)) {
      const html = readFileSync(join(dir, f), 'utf8');
      if (/<script[^>]+src=["']https?:/i.test(html)) errors.push(`${f}: loads a script from the internet; ship it inside the plugin instead`);
      if (/\beval\s*\(|new Function\s*\(/.test(html)) warnings.push(`${f}: eval/new Function are blocked by the launcher`);
    }
  }
  return { errors, warnings, manifest, files };
}

function cmdValidate(dirs, flags) {
  let failed = false;
  for (const d of dirs) {
    const { errors, warnings, manifest } = checkFolder(resolve(d), { allowReserved: !!flags['allow-reserved'] });
    const label = manifest && manifest.id ? `${manifest.id} (${d})` : d;
    for (const w of warnings) console.log(`  warning  ${label}: ${w}`);
    if (errors.length) {
      failed = true;
      console.log(`✗ ${label}`);
      for (const e of errors) console.log(`    ${e}`);
    } else console.log(`✓ ${label}`);
  }
  return failed ? 1 : 0;
}

function cmdPack(dir, flags) {
  const root = resolve(dir);
  const { errors, manifest, files } = checkFolder(root);
  if (errors.length) {
    console.error(`Fix these first:\n  ${errors.join('\n  ')}`);
    return 1;
  }
  const zip = createZip(files.map((name) => ({ name, data: readFileSync(join(root, name)) })));
  const outDir = resolve(flags.out || join(root, 'dist'));
  mkdirSync(outDir, { recursive: true });
  const outFile = join(outDir, `${manifest.id}-${manifest.version}.zip`);
  writeFileSync(outFile, zip);
  const sha256 = createHash('sha256').update(zip).digest('hex');
  const kinds = KINDS.filter((k) => Array.isArray(manifest.contributes[k]) && manifest.contributes[k].length);
  const author = typeof manifest.author === 'string' ? manifest.author : manifest.author ? manifest.author.name : 'unknown';
  const entry = {
    id: manifest.id,
    name: manifest.name,
    version: manifest.version,
    description: manifest.description || '',
    author,
    download: flags.download || `https://github.com/<you>/<repo>/releases/download/v${manifest.version}/${basename(outFile)}`,
    sha256,
    size: zip.length,
    permissions: manifest.permissions || [],
    kinds,
    source: manifest.homepage || 'https://github.com/<you>/<repo>',
    ...(manifest.minHostVersion ? { minHostVersion: manifest.minHostVersion } : {}),
    ...(manifest.license ? { license: manifest.license } : {}),
  };
  console.log(`Packed ${files.length} files into ${outFile} (${zip.length} bytes)`);
  console.log(`sha256 ${sha256}\n`);
  console.log('Entry for community/index.json (fill in download and source):');
  console.log(JSON.stringify(entry, null, 2));
  return 0;
}

function cmdCheckIndex(file) {
  let index;
  try { index = JSON.parse(readFileSync(file, 'utf8')); } catch (e) { console.error(`${file}: ${e.message}`); return 1; }
  const { errors } = validateIndex(index);
  if (errors.length) { console.log(`✗ ${file}\n  ${errors.join('\n  ')}`); return 1; }
  console.log(`✓ ${file} (${index.plugins.length} plugins)`);
  return 0;
}

function cmdNew(dir, flags) {
  const target = resolve(dir);
  if (existsSync(target)) { console.error(`${target} already exists`); return 1; }
  cpSync(join(PLUGINS_DIR, 'starter-kit'), target, { recursive: true });
  const manifestPath = join(target, 'manifest.json');
  const m = JSON.parse(readFileSync(manifestPath, 'utf8'));
  const slug = basename(target).toLowerCase().replace(/[^a-z0-9]/g, '') || 'myplugin';
  m.id = flags.id || `io.github.yourname.${/^[a-z]/.test(slug) ? slug : 'p' + slug}`;
  m.name = flags.name || basename(target);
  writeFileSync(manifestPath, JSON.stringify(m, null, 2) + '\n');
  console.log(`Created ${target}\nNext: node ${join('plugins', 'tools', 'spk.mjs')} serve ${dir}`);
  return 0;
}

function usage() {
  console.log(readFileSync(fileURLToPath(import.meta.url), 'utf8').split('\n').slice(1, 10).map((l) => l.replace(/^\/\/ ?/, '')).join('\n'));
  return 1;
}

export async function main(argv) {
  const [cmd, ...rest] = argv;
  const { positional, flags } = parseArgs(rest);
  switch (cmd) {
    case 'validate': return positional.length ? cmdValidate(positional, flags) : usage();
    case 'pack': return positional.length === 1 ? cmdPack(positional[0], flags) : usage();
    case 'check-index': return cmdCheckIndex(positional[0] || join(PLUGINS_DIR, '..', 'community', 'index.json'));
    case 'new': return positional.length === 1 ? cmdNew(positional[0], flags) : usage();
    case 'serve': {
      if (positional.length !== 1) return usage();
      const dir = resolve(positional[0]);
      const allowReserved = !!flags['allow-reserved'] || dir.startsWith(join(PLUGINS_DIR, 'builtin')) || dir.startsWith(join(PLUGINS_DIR, 'system'));
      await serve(dir, { port: Number(flags.port) || 5178, lan: !!flags.lan, pluginsDir: PLUGINS_DIR, checkFolder: (d) => checkFolder(d, { allowReserved }) });
      return null; // keeps running
    }
    default: return usage();
  }
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main(process.argv.slice(2)).then((code) => { if (code !== null) process.exitCode = code; });
}
