// Content-Security-Policy that the launcher sends with every plugin page.
// The dev server sends the same header so network mistakes show up on a
// computer before they show up in the headset. Mirrors PluginCsp.kt.
// SPDX-License-Identifier: GPL-3.0-or-later

/** @param {string[]} grantedPermissions e.g. ["network:api.open-meteo.com"] */
export function buildCsp(grantedPermissions) {
  const hosts = grantedPermissions
    .filter((p) => p.startsWith('network:'))
    .map((p) => p.slice('network:'.length));
  const https = hosts.map((h) => `https://${h}`);
  const wss = hosts.map((h) => `wss://${h}`);
  const remote = https.join(' ');
  return [
    "default-src 'self'",
    "script-src 'self' 'unsafe-inline'",
    "style-src 'self' 'unsafe-inline'",
    `img-src 'self' data: blob: ${remote}`.trim(),
    `media-src 'self' data: blob: ${remote}`.trim(),
    "font-src 'self' data:",
    `connect-src 'self' ${[...https, ...wss].join(' ')}`.trim(),
    "frame-src 'none'",
    "worker-src 'self' blob:",
    "object-src 'none'",
    "base-uri 'none'",
    "form-action 'none'",
  ].join('; ');
}
