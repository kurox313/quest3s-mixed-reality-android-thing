// Manifest validation, kept rule-for-rule in step with
// pluginhost/.../ManifestParser.kt and docs/plugins/manifest.md.
// SPDX-License-Identifier: GPL-3.0-or-later

export const MANIFEST_VERSION = 1;
export const ID_RE = /^[a-z][a-z0-9]*(\.[a-z][a-z0-9]*)+$/;
export const CONTRIB_ID_RE = /^[a-z][a-z0-9-]{0,31}$/;
export const SEMVER_RE = /^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(-[0-9A-Za-z.-]+)?$/;
export const SIMPLE_PERMISSIONS = ['notifications', 'clipboard.write', 'media.control', 'apps'];
export const HOST_PATTERN_RE = /^(\*\.)?[a-z0-9-]+(\.[a-z0-9-]+)+$/;
export const RESERVED_ID_PREFIX = 'launcher.';
const COLOR_RE = /^(#[0-9a-fA-F]{3}|#[0-9a-fA-F]{6}|#[0-9a-fA-F]{8}|rgba?\([0-9., %]+\))$/;
const TOKEN_RULES = {
  background: COLOR_RE, surface: COLOR_RE, surfaceStrong: COLOR_RE, text: COLOR_RE, textMuted: COLOR_RE,
  accent: COLOR_RE, accentText: COLOR_RE, danger: COLOR_RE,
  radius: /^[0-9]{1,3}px$/, font: /^[A-Za-z0-9 ,'"-]{1,100}$/,
};
const TOP_KEYS = new Set(['$schema', 'manifestVersion', 'id', 'name', 'version', 'description', 'author', 'license',
  'homepage', 'icon', 'minHostVersion', 'permissions', 'optionalPermissions', 'background', 'contributes']);
const VIEW_KEYS = new Set(['id', 'name', 'description', 'entry', 'size', 'minSize', 'maxSize', 'resizable', 'placement', 'transparent']);
const KINDS = ['widgets', 'panels', 'themes', 'environments', 'palmActions'];

export function isValidPermission(p) {
  if (typeof p !== 'string') return false;
  if (SIMPLE_PERMISSIONS.includes(p)) return true;
  if (p.startsWith('network:')) {
    const host = p.slice(8);
    return host.length <= 253 && HOST_PATTERN_RE.test(host);
  }
  return false;
}

export function isSafePath(p) {
  return typeof p === 'string' && p.length > 0 && p.length <= 200 && !p.startsWith('/') && !p.includes('\\') &&
    !p.split('/').some((seg) => seg === '' || seg === '.' || seg === '..') && /^[A-Za-z0-9._/-]+$/.test(p);
}

export function compareSemver(a, b) {
  const pa = SEMVER_RE.exec(a); const pb = SEMVER_RE.exec(b);
  if (!pa || !pb) throw new Error(`not a version: ${!pa ? a : b}`);
  for (let i = 1; i <= 3; i++) {
    const d = Number(pa[i]) - Number(pb[i]);
    if (d !== 0) return Math.sign(d);
  }
  // A pre-release sorts before the release (1.0.0-beta < 1.0.0).
  if (pa[4] && !pb[4]) return -1;
  if (!pa[4] && pb[4]) return 1;
  if (pa[4] && pb[4]) return pa[4] < pb[4] ? -1 : pa[4] > pb[4] ? 1 : 0;
  return 0;
}

/**
 * @param {unknown} m parsed manifest.json
 * @param {{ fileExists?: (path: string) => boolean, allowReserved?: boolean }} opts
 * @returns {{ errors: string[], warnings: string[] }}
 */
export function validateManifest(m, opts = {}) {
  const errors = []; const warnings = [];
  const err = (msg) => errors.push(msg);
  const fileExists = opts.fileExists;
  const isObj = (v) => v !== null && typeof v === 'object' && !Array.isArray(v);
  const str = (v, max, field, required = false) => {
    if (v === undefined) { if (required) err(`${field} is required`); return; }
    if (typeof v !== 'string' || v.trim().length === 0) err(`${field} must be a non-empty string`);
    else if (v.length > max) err(`${field} must be at most ${max} characters`);
  };
  const path = (v, field, re, what) => {
    if (v === undefined) return;
    if (!isSafePath(v)) { err(`${field} must be a relative path inside the plugin folder (got ${JSON.stringify(v)})`); return; }
    if (re && !re.test(v)) { err(`${field} must be ${what}`); return; }
    if (fileExists && !fileExists(v)) err(`${field} points to "${v}", which is not in the plugin folder`);
  };

  if (!isObj(m)) return { errors: ['manifest.json must contain a JSON object'], warnings };

  for (const k of Object.keys(m)) if (!TOP_KEYS.has(k)) err(`unknown field "${k}"`);
  if (m.manifestVersion !== MANIFEST_VERSION) err(`manifestVersion must be ${MANIFEST_VERSION}`);

  if (typeof m.id !== 'string' || !ID_RE.test(m.id) || m.id.length > 63) {
    err('id must look like io.github.yourname.myplugin: lowercase letters and digits, at least two parts separated by dots, at most 63 characters');
  } else if (m.id.startsWith(RESERVED_ID_PREFIX) && !opts.allowReserved) {
    err(`ids starting with "${RESERVED_ID_PREFIX}" are reserved for the launcher`);
  }
  str(m.name, 40, 'name', true);
  if (typeof m.version !== 'string' || !SEMVER_RE.test(m.version)) err('version must be MAJOR.MINOR.PATCH, for example 1.0.0');
  str(m.description, 300, 'description');
  if (m.author !== undefined) {
    if (typeof m.author === 'string') str(m.author, 80, 'author');
    else if (isObj(m.author)) {
      str(m.author.name, 80, 'author.name', true);
      if (m.author.url !== undefined && !/^https:\/\//.test(m.author.url)) err('author.url must start with https://');
    } else err('author must be a string or { "name", "url" }');
  }
  str(m.license, 60, 'license');
  if (m.homepage !== undefined && (typeof m.homepage !== 'string' || !/^https:\/\//.test(m.homepage))) err('homepage must start with https://');
  path(m.icon, 'icon', /\.(png|svg|webp)$/, 'a .png, .svg or .webp file');
  if (m.minHostVersion !== undefined && (typeof m.minHostVersion !== 'string' || !SEMVER_RE.test(m.minHostVersion))) err('minHostVersion must be MAJOR.MINOR.PATCH');

  const permList = (v, field) => {
    if (v === undefined) return [];
    if (!Array.isArray(v)) { err(`${field} must be an array`); return []; }
    const seen = new Set();
    for (const p of v) {
      if (!isValidPermission(p)) err(`${field}: unknown permission ${JSON.stringify(p)}. Known: ${SIMPLE_PERMISSIONS.join(', ')}, network:<host>`);
      else if (seen.has(p)) err(`${field}: ${p} is listed twice`);
      seen.add(p);
    }
    return v;
  };
  const required = permList(m.permissions, 'permissions');
  const optional = permList(m.optionalPermissions, 'optionalPermissions');
  for (const p of optional) if (required.includes(p)) err(`${p} is in both permissions and optionalPermissions`);
  for (const p of [...required, ...optional]) {
    if (typeof p === 'string' && p.startsWith('network:*.')) warnings.push(`${p} allows every subdomain; list exact hosts if you can`);
  }

  path(m.background, 'background', /\.html?$/, 'an .html file');

  const c = m.contributes;
  const ids = {};
  if (!isObj(c)) err('contributes must be an object with at least one of: ' + KINDS.join(', '));
  else {
    for (const k of Object.keys(c)) if (!KINDS.includes(k)) err(`contributes: unknown kind "${k}"`);
    let total = 0;
    for (const kind of KINDS) {
      if (c[kind] === undefined) continue;
      if (!Array.isArray(c[kind])) { err(`contributes.${kind} must be an array`); continue; }
      ids[kind] = new Set();
      c[kind].forEach((item, i) => {
        const at = `contributes.${kind}[${i}]`;
        total++;
        if (!isObj(item)) { err(`${at} must be an object`); return; }
        if (typeof item.id !== 'string' || !CONTRIB_ID_RE.test(item.id)) err(`${at}.id must be lowercase letters, digits or dashes, starting with a letter, max 32`);
        else if (ids[kind].has(item.id)) err(`${at}.id "${item.id}" is used twice`);
        else ids[kind].add(item.id);
        if (kind === 'widgets' || kind === 'panels') checkView(item, at);
        else if (kind === 'themes') checkTheme(item, at);
        else if (kind === 'environments') checkEnvironment(item, at);
        else checkPalmAction(item, at);
      });
    }
    if (total === 0) err('contributes must contain at least one widget, panel, theme, environment or palm action');
  }

  function checkSize(s, field, required) {
    if (s === undefined) { if (required) err(`${field} is required`); return null; }
    if (!isObj(s) || typeof s.width !== 'number' || typeof s.height !== 'number') { err(`${field} must be { "width": meters, "height": meters }`); return null; }
    for (const d of ['width', 'height']) if (!(s[d] >= 0.1 && s[d] <= 3)) err(`${field}.${d} must be between 0.1 and 3 meters`);
    if (Object.keys(s).some((k) => k !== 'width' && k !== 'height')) err(`${field} has unknown fields`);
    return s;
  }
  function checkView(v, at) {
    for (const k of Object.keys(v)) if (!VIEW_KEYS.has(k)) err(`${at}: unknown field "${k}"`);
    str(v.name, 40, `${at}.name`, true);
    str(v.description, 200, `${at}.description`);
    if (v.entry === undefined) err(`${at}.entry is required`);
    path(v.entry, `${at}.entry`, /\.html?$/, 'an .html file');
    const size = checkSize(v.size, `${at}.size`, true);
    const min = checkSize(v.minSize, `${at}.minSize`, false);
    const max = checkSize(v.maxSize, `${at}.maxSize`, false);
    if (size && min && (min.width > size.width || min.height > size.height)) err(`${at}.minSize is bigger than size`);
    if (size && max && (max.width < size.width || max.height < size.height)) err(`${at}.maxSize is smaller than size`);
    if (v.resizable !== undefined && typeof v.resizable !== 'boolean') err(`${at}.resizable must be true or false`);
    if (v.transparent !== undefined && typeof v.transparent !== 'boolean') err(`${at}.transparent must be true or false`);
    if (v.placement !== undefined && !['float', 'wall', 'table'].includes(v.placement)) err(`${at}.placement must be float, wall or table`);
  }
  function checkTheme(t, at) {
    for (const k of Object.keys(t)) if (!['id', 'name', 'mode', 'tokens'].includes(k)) err(`${at}: unknown field "${k}"`);
    str(t.name, 40, `${at}.name`, true);
    if (t.mode !== undefined && t.mode !== 'dark' && t.mode !== 'light') err(`${at}.mode must be dark or light`);
    if (!isObj(t.tokens) || Object.keys(t.tokens).length === 0) { err(`${at}.tokens must be an object with at least one token`); return; }
    for (const [k, val] of Object.entries(t.tokens)) {
      const rule = TOKEN_RULES[k];
      if (!rule) err(`${at}.tokens: unknown token "${k}". Known: ${Object.keys(TOKEN_RULES).join(', ')}`);
      else if (typeof val !== 'string' || !rule.test(val)) err(`${at}.tokens.${k} has an invalid value ${JSON.stringify(val)}`);
    }
  }
  function checkEnvironment(e, at) {
    for (const k of Object.keys(e)) if (!['id', 'name', 'skybox', 'model', 'ambientSound', 'tint', 'passthrough'].includes(k)) err(`${at}: unknown field "${k}"`);
    str(e.name, 40, `${at}.name`, true);
    path(e.skybox, `${at}.skybox`, /\.(jpg|jpeg|png|webp)$/, 'a .jpg, .png or .webp image');
    path(e.model, `${at}.model`, /\.glb$/, 'a .glb model');
    path(e.ambientSound, `${at}.ambientSound`, /\.(ogg|mp3)$/, 'an .ogg or .mp3 file');
    if (e.tint !== undefined && (typeof e.tint !== 'string' || !/^#[0-9a-fA-F]{8}$/.test(e.tint))) err(`${at}.tint must be #RRGGBBAA`);
    if (e.passthrough !== undefined && !(typeof e.passthrough === 'number' && e.passthrough >= 0 && e.passthrough <= 1)) err(`${at}.passthrough must be a number from 0 to 1`);
    if (e.skybox === undefined && e.model === undefined && e.tint === undefined) err(`${at} needs at least one of skybox, model or tint`);
  }
  function checkPalmAction(a, at) {
    for (const k of Object.keys(a)) if (!['id', 'label', 'icon', 'opens', 'command'].includes(k)) err(`${at}: unknown field "${k}"`);
    str(a.label, 24, `${at}.label`, true);
    path(a.icon, `${at}.icon`, /\.(png|svg|webp)$/, 'a .png, .svg or .webp file');
    const hasOpens = a.opens !== undefined; const hasCommand = a.command !== undefined;
    if (hasOpens === hasCommand) err(`${at} needs exactly one of "opens" (a panel id) or "command"`);
    if (hasCommand && (typeof a.command !== 'string' || !CONTRIB_ID_RE.test(a.command))) err(`${at}.command must be lowercase letters, digits or dashes`);
    if (hasCommand && m.background === undefined) err(`${at} uses "command", so the plugin needs a "background" page to receive it`);
  }
  // Cross-references are checked last, once every panel id is known.
  if (isObj(c) && Array.isArray(c.palmActions)) {
    c.palmActions.forEach((a, i) => {
      if (isObj(a) && typeof a.opens === 'string' && !(ids.panels && ids.panels.has(a.opens))) {
        err(`contributes.palmActions[${i}].opens refers to panel "${a.opens}", which is not in contributes.panels`);
      }
    });
  }
  return { errors, warnings };
}
