// Community index (community/index.json) rules. Mirrors CommunityIndex.kt.
// SPDX-License-Identifier: GPL-3.0-or-later
import { ID_RE, SEMVER_RE, RESERVED_ID_PREFIX, isValidPermission } from './manifest.mjs';

export const INDEX_VERSION = 1;
export const KINDS = ['widgets', 'panels', 'themes', 'environments', 'palmActions'];
const ENTRY_KEYS = new Set(['id', 'name', 'version', 'description', 'author', 'icon', 'download', 'sha256', 'size',
  'permissions', 'minHostVersion', 'homepage', 'source', 'tags', 'kinds', 'screenshots', 'license']);
const HTTPS = /^https:\/\/[^\s]+$/;

export function validateIndex(index) {
  const errors = [];
  const err = (m) => errors.push(m);
  if (!index || typeof index !== 'object' || Array.isArray(index)) return { errors: ['index must be a JSON object'] };
  if (index.indexVersion !== INDEX_VERSION) err(`indexVersion must be ${INDEX_VERSION}`);
  if (!Array.isArray(index.plugins)) return { errors: [...errors, 'plugins must be an array'] };
  const seen = new Set();
  index.plugins.forEach((p, i) => {
    const at = `plugins[${i}]${p && p.id ? ` (${p.id})` : ''}`;
    if (!p || typeof p !== 'object') { err(`${at} must be an object`); return; }
    for (const k of Object.keys(p)) if (!ENTRY_KEYS.has(k)) err(`${at}: unknown field "${k}"`);
    if (typeof p.id !== 'string' || !ID_RE.test(p.id) || p.id.length > 63) err(`${at}.id is not a valid plugin id`);
    else if (p.id.startsWith(RESERVED_ID_PREFIX)) err(`${at}.id uses the reserved "${RESERVED_ID_PREFIX}" prefix`);
    else if (seen.has(p.id)) err(`${at}.id is listed twice`);
    seen.add(p.id);
    if (typeof p.name !== 'string' || !p.name.trim() || p.name.length > 40) err(`${at}.name must be 1 to 40 characters`);
    if (typeof p.version !== 'string' || !SEMVER_RE.test(p.version)) err(`${at}.version must be MAJOR.MINOR.PATCH`);
    if (p.description !== undefined && (typeof p.description !== 'string' || p.description.length > 300)) err(`${at}.description must be at most 300 characters`);
    if (typeof p.author !== 'string' || !p.author.trim()) err(`${at}.author is required`);
    if (typeof p.download !== 'string' || !HTTPS.test(p.download)) err(`${at}.download must be an https URL to the .zip`);
    if (typeof p.sha256 !== 'string' || !/^[0-9a-f]{64}$/.test(p.sha256)) err(`${at}.sha256 must be 64 lowercase hex characters (spk pack prints it)`);
    if (!Number.isInteger(p.size) || p.size <= 0) err(`${at}.size must be the zip size in bytes`);
    if (!Array.isArray(p.permissions) || p.permissions.some((x) => !isValidPermission(x))) err(`${at}.permissions must list the manifest's permissions`);
    if (!Array.isArray(p.kinds) || p.kinds.length === 0 || p.kinds.some((k) => !KINDS.includes(k))) err(`${at}.kinds must list what the plugin adds: ${KINDS.join(', ')}`);
    for (const f of ['icon', 'homepage', 'source']) if (p[f] !== undefined && !HTTPS.test(p[f])) err(`${at}.${f} must be an https URL`);
    if (p.source === undefined) err(`${at}.source (https link to the plugin's source code) is required`);
    if (p.minHostVersion !== undefined && !SEMVER_RE.test(p.minHostVersion)) err(`${at}.minHostVersion must be MAJOR.MINOR.PATCH`);
    if (p.tags !== undefined && (!Array.isArray(p.tags) || p.tags.length > 5 || p.tags.some((t) => typeof t !== 'string' || !/^[a-z0-9-]{1,20}$/.test(t)))) err(`${at}.tags: up to 5 lowercase tags`);
    if (p.screenshots !== undefined && (!Array.isArray(p.screenshots) || p.screenshots.length > 4 || p.screenshots.some((s) => !HTTPS.test(s)))) err(`${at}.screenshots: up to 4 https image URLs`);
  });
  return { errors };
}
