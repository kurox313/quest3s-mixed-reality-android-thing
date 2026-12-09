// Reading a plugin folder from disk.
// SPDX-License-Identifier: GPL-3.0-or-later
import { readdirSync, readFileSync, statSync } from 'node:fs';
import { join, relative, sep } from 'node:path';

export const MAX_PACKAGE_FILES = 1000;
export const MAX_PACKAGE_BYTES = 20 * 1024 * 1024;
const SKIP = new Set(['node_modules', 'dist']);

/** Every file that goes into the package, as forward-slash relative paths. */
export function listPluginFiles(root) {
  const out = [];
  const walk = (dir) => {
    for (const ent of readdirSync(dir, { withFileTypes: true })) {
      if (ent.name.startsWith('.') || SKIP.has(ent.name) || ent.name.endsWith('.zip')) continue;
      const full = join(dir, ent.name);
      if (ent.isDirectory()) walk(full);
      else if (ent.isFile()) out.push(relative(root, full).split(sep).join('/'));
    }
  };
  walk(root);
  return out.sort();
}

export function readManifest(root) {
  const raw = readFileSync(join(root, 'manifest.json'), 'utf8');
  try {
    return JSON.parse(raw);
  } catch (e) {
    throw new Error(`manifest.json is not valid JSON: ${e.message}`);
  }
}

export function folderSize(root, files) {
  return files.reduce((n, f) => n + statSync(join(root, f)).size, 0);
}
