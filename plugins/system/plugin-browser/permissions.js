// Plain-language text for every permission, shown before install.
// Keep in step with PluginPermission.kt. SPDX-License-Identifier: GPL-3.0-or-later
window.describePermission = function (p) {
  if (p.indexOf('network:') === 0) {
    var host = p.slice(8);
    var wild = host.indexOf('*.') === 0;
    return { glyph: '🌐', what: 'Connect to ' + (wild ? 'any address ending in ' + host.slice(1) : host),
      why: 'It can send and receive data from this site. It cannot reach any other site.' };
  }
  var known = {
    'notifications': { glyph: '🔔', what: 'Show notifications', why: 'Pop-up messages and alarms, even while its widget is closed.' },
    'clipboard.write': { glyph: '📋', what: 'Copy to your clipboard', why: 'It can replace what you copied. It can never read your clipboard.' },
    'media.control': { glyph: '⏯️', what: 'Control music and video', why: 'See what is playing and play, pause or skip it.' },
    'apps': { glyph: '📱', what: 'See and open your apps', why: 'Lists the apps on your headset and can start them.' }
  };
  return known[p] || { glyph: '❔', what: p, why: 'Unknown permission.' };
};
