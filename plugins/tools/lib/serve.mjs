// Dev server: shows a plugin in the browser with a fake launcher around it,
// and reloads when files change. Same paths and CSP as the headset.
// SPDX-License-Identifier: GPL-3.0-or-later
import { createServer } from 'node:http';
import { readFileSync, existsSync, statSync, watch } from 'node:fs';
import { join, extname, normalize, sep } from 'node:path';
import { networkInterfaces } from 'node:os';
import { buildCsp } from './csp.mjs';
import { isSafePath } from './manifest.mjs';

const TYPES = {
  '.html': 'text/html; charset=utf-8', '.htm': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8',
  '.mjs': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml', '.png': 'image/png', '.jpg': 'image/jpeg', '.jpeg': 'image/jpeg', '.webp': 'image/webp',
  '.gif': 'image/gif', '.woff2': 'font/woff2', '.woff': 'font/woff', '.ttf': 'font/ttf', '.mp3': 'audio/mpeg',
  '.ogg': 'audio/ogg', '.wav': 'audio/wav', '.glb': 'model/gltf-binary', '.txt': 'text/plain; charset=utf-8',
};

export function contentType(path) {
  return TYPES[extname(path).toLowerCase()] || 'application/octet-stream';
}

export function serve(pluginDir, { port, lan, pluginsDir, checkFolder }) {
  const sdkDir = join(pluginsDir, 'sdk');
  const devDir = join(pluginsDir, 'dev');
  const clients = new Set();

  const send = (res, status, body, headers = {}) => {
    res.writeHead(status, { 'Cache-Control': 'no-store', ...headers });
    res.end(body);
  };
  const sendFile = (res, file, extra = {}) => {
    if (!existsSync(file) || !statSync(file).isFile()) return send(res, 404, 'not found');
    send(res, 200, readFileSync(file), { 'Content-Type': contentType(file), ...extra });
  };

  const server = createServer((req, res) => {
    const url = new URL(req.url, 'http://localhost');
    const p = decodeURIComponent(url.pathname);
    if (p === '/') return send(res, 302, '', { Location: '/__harness/' });
    if (p.startsWith('/__harness/')) {
      const name = p.slice('/__harness/'.length) || 'harness.html';
      if (!isSafePath(name)) return send(res, 400, 'bad path');
      return sendFile(res, join(devDir, name));
    }
    if (p === '/__host/spatial-plugin.js' || p === '/__host/spatial-ui.css') return sendFile(res, join(sdkDir, p.slice(8)));
    if (p === '/__dev/manifest') {
      const r = checkFolder(pluginDir);
      return send(res, 200, JSON.stringify({ manifest: r.manifest, errors: r.errors, warnings: r.warnings }), { 'Content-Type': 'application/json' });
    }
    if (p === '/__dev/events') {
      res.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-store', Connection: 'keep-alive' });
      res.write('retry: 1000\n\n');
      clients.add(res);
      req.on('close', () => clients.delete(res));
      return;
    }
    // Everything else is a plugin file, served from the site root exactly as on the headset.
    const rel = p.replace(/^\/+/, '') || 'index.html';
    if (!isSafePath(rel)) return send(res, 400, 'bad path');
    const file = normalize(join(pluginDir, rel));
    if (!file.startsWith(pluginDir + sep)) return send(res, 400, 'bad path');
    let granted = [];
    try {
      const m = JSON.parse(readFileSync(join(pluginDir, 'manifest.json'), 'utf8'));
      granted = [...(m.permissions || []), ...(m.optionalPermissions || [])];
    } catch { /* manifest errors show in the harness */ }
    const extra = /\.html?$/.test(file) ? { 'Content-Security-Policy': buildCsp(granted) } : {};
    return sendFile(res, file, extra);
  });

  let timer = null;
  try {
    watch(pluginDir, { recursive: true }, () => {
      clearTimeout(timer);
      timer = setTimeout(() => { for (const c of clients) c.write('data: reload\n\n'); }, 120);
    });
  } catch {
    console.log('(file watching is not available here; reload the page by hand)');
  }

  const host = lan ? '0.0.0.0' : '127.0.0.1';
  return new Promise((resolvePromise) => {
    server.listen(port, host, () => {
      console.log(`Plugin dev server for ${pluginDir}`);
      console.log(`  On this computer: http://localhost:${port}/__harness/`);
      if (lan) {
        for (const list of Object.values(networkInterfaces())) {
          for (const a of list || []) if (a.family === 'IPv4' && !a.internal) console.log(`  From the headset browser: http://${a.address}:${port}/__harness/`);
        }
      }
      console.log('Edits reload automatically. Ctrl+C to stop.');
      resolvePromise(server);
    });
  });
}
