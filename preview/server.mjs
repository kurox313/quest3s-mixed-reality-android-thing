// Roomtop preview: try the launcher in a desktop browser, without a headset.
//
//   node preview/server.mjs                 then open http://localhost:5180
//   node preview/server.mjs --plugins ../my-plugins   also load your own plugin folders
//   node preview/server.mjs --port 8080
//
// No dependencies. Each plugin is served from its own origin
// (http://<plugin>.plugin.localhost:5180/), from the site root, with the same
// Content-Security-Policy as the headset, so plugins behave like they do there.
// SPDX-License-Identifier: GPL-3.0-or-later
import { createServer } from 'node:http';
import { readFileSync, existsSync, statSync, readdirSync, watch } from 'node:fs';
import { join, normalize, resolve, dirname, sep } from 'node:path';
import { fileURLToPath } from 'node:url';
import { buildCsp } from '../plugins/tools/lib/csp.mjs';
import { isSafePath } from '../plugins/tools/lib/manifest.mjs';
import { contentType } from '../plugins/tools/lib/serve.mjs';
import { checkFolder } from '../plugins/tools/spk.mjs';

const HERE = dirname(fileURLToPath(import.meta.url));
const ROOT = resolve(HERE, '..');
const PLUGINS_DIR = join(ROOT, 'plugins');
const SDK_DIR = join(PLUGINS_DIR, 'sdk');

function parseArgs(argv) {
  const flags = { port: 5180, plugins: [] };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === '--port') flags.port = Number(argv[++i]);
    else if (a.startsWith('--port=')) flags.port = Number(a.slice(7));
    else if (a === '--plugins') flags.plugins.push(resolve(argv[++i]));
    else if (a.startsWith('--plugins=')) flags.plugins.push(resolve(a.slice(10)));
    else if (a === '--help' || a === '-h') flags.help = true;
  }
  return flags;
}

/** Plugin ids look like "launcher.clock"; hostnames can't have dots inside one label. */
export function hostLabel(id) {
  return id.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 60) || 'plugin';
}

/** Finds plugin folders (folders with a manifest.json) directly inside each search folder, or the folder itself. */
export function findPluginDirs(searchDirs) {
  const out = [];
  for (const d of searchDirs) {
    if (!existsSync(d)) continue;
    if (existsSync(join(d, 'manifest.json'))) { out.push(d); continue; }
    for (const name of readdirSync(d)) {
      const sub = join(d, name);
      if (statSync(sub).isDirectory() && existsSync(join(sub, 'manifest.json'))) out.push(sub);
    }
  }
  return out;
}

export function loadPlugins(dirs) {
  const plugins = new Map(); // host label -> { dir, manifest, errors, warnings }
  for (const dir of dirs) {
    const builtin = dir.startsWith(join(PLUGINS_DIR, 'builtin')) || dir.startsWith(join(PLUGINS_DIR, 'system'));
    let r;
    try { r = checkFolder(dir, { allowReserved: builtin }); } catch (e) { r = { manifest: null, errors: [String(e.message || e)], warnings: [] }; }
    const id = r.manifest && r.manifest.id ? r.manifest.id : dir.split(sep).pop();
    let label = hostLabel(id);
    while (plugins.has(label)) label += '-x';
    plugins.set(label, { dir, label, builtin, manifest: r.manifest, errors: r.errors || [], warnings: r.warnings || [] });
  }
  return plugins;
}

export function createPreviewServer({ port, extraPluginDirs = [], watchFiles = true }) {
  // The system plugin browser needs launcher-only rights, so the preview leaves it out.
  const searchDirs = [join(PLUGINS_DIR, 'builtin'), join(PLUGINS_DIR, 'starter-kit'), ...extraPluginDirs];
  let plugins = loadPlugins(findPluginDirs(searchDirs));
  const clients = new Set();

  const send = (res, status, body, headers = {}) => {
    res.writeHead(status, { 'Cache-Control': 'no-store', ...headers });
    res.end(body);
  };
  const sendFile = (res, file, extra = {}) => {
    if (!existsSync(file) || !statSync(file).isFile()) return send(res, 404, 'not found');
    send(res, 200, readFileSync(file), { 'Content-Type': contentType(file), ...extra });
  };

  function pluginList() {
    return [...plugins.values()].map((p) => ({
      host: p.label, origin: `http://${p.label}.plugin.localhost:${port}`, builtin: p.builtin,
      manifest: p.manifest, errors: p.errors, warnings: p.warnings,
    }));
  }

  const server = createServer((req, res) => {
    const url = new URL(req.url, 'http://localhost');
    const p = decodeURIComponent(url.pathname);
    const hostname = String(req.headers.host || '').split(':')[0].toLowerCase();
    const m = hostname.match(/^([a-z0-9-]+)\.plugin\.localhost$/);

    if (m) {
      // A plugin origin: SDK under /__host/, everything else from the plugin folder.
      const plugin = plugins.get(m[1]);
      if (!plugin) return send(res, 404, 'no such plugin');
      if (p === '/__host/spatial-plugin.js' || p === '/__host/spatial-ui.css') return sendFile(res, join(SDK_DIR, p.slice(8)));
      const rel = p.replace(/^\/+/, '') || 'index.html';
      if (!isSafePath(rel)) return send(res, 400, 'bad path');
      const file = normalize(join(plugin.dir, rel));
      if (!file.startsWith(plugin.dir + sep)) return send(res, 400, 'bad path');
      const mf = plugin.manifest || {};
      const granted = [...(mf.permissions || []), ...(mf.optionalPermissions || [])];
      const extra = /\.html?$/.test(file) ? { 'Content-Security-Policy': buildCsp(granted) } : {};
      return sendFile(res, file, extra);
    }

    if (hostname !== 'localhost' && hostname !== '127.0.0.1') return send(res, 400, 'Open http://localhost:' + port);
    if (p === '/api/plugins') return send(res, 200, JSON.stringify(pluginList()), { 'Content-Type': 'application/json' });
    if (p.startsWith('/api/plugin-icon/')) {
      const plugin = plugins.get(p.slice('/api/plugin-icon/'.length));
      const icon = plugin && plugin.manifest && plugin.manifest.icon;
      if (!icon || !isSafePath(icon)) return send(res, 404, 'no icon');
      return sendFile(res, join(plugin.dir, icon));
    }
    if (p === '/api/events') {
      res.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-store', Connection: 'keep-alive' });
      res.write('retry: 1000\n\n');
      clients.add(res);
      req.on('close', () => clients.delete(res));
      return;
    }
    const rel = p === '/' ? 'index.html' : p.replace(/^\/+/, '');
    if (!isSafePath(rel) || rel === 'server.mjs' || rel.startsWith('test/')) return send(res, 404, 'not found');
    return sendFile(res, join(HERE, rel));
  });

  // Reload plugins (and tell open pages) when plugin files change.
  let timer = null;
  const onChange = () => {
    clearTimeout(timer);
    timer = setTimeout(() => {
      plugins = loadPlugins(findPluginDirs(searchDirs));
      for (const c of clients) c.write('data: plugins-changed\n\n');
    }, 150);
  };
  const watchers = [];
  if (watchFiles) {
    for (const d of searchDirs) {
      try { if (existsSync(d)) watchers.push(watch(d, { recursive: true }, onChange)); } catch { /* no recursive watch here */ }
    }
  }
  server.on('close', () => {
    clearTimeout(timer);
    for (const w of watchers) w.close();
    for (const c of clients) c.end();
  });

  return server;
}

const isMain = process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url);
if (isMain) {
  const flags = parseArgs(process.argv.slice(2));
  if (flags.help) {
    console.log('Usage: node preview/server.mjs [--port 5180] [--plugins <folder>]...');
  } else {
    const server = createPreviewServer({ port: flags.port, extraPluginDirs: flags.plugins });
    server.listen(flags.port, '127.0.0.1', () => {
      console.log('Roomtop preview is running.');
      console.log(`  Open in Chrome: http://localhost:${flags.port}`);
      console.log('  Plugin edits reload automatically. Ctrl+C to stop.');
    });
  }
}
