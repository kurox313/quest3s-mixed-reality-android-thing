// Fake launcher for testing plugins on a computer. It answers the same
// bridge calls as the real launcher (pluginhost/BridgeDispatcher.kt).
// SPDX-License-Identifier: GPL-3.0-or-later
(function () {
  'use strict';
  var PX_PER_METER = 1000;
  var DEFAULT_THEMES = {
    'launcher:dark': { id: 'launcher:dark', name: 'Default dark', mode: 'dark', tokens: {
      background: 'rgba(28, 28, 34, 0.55)', surface: 'rgba(255, 255, 255, 0.08)', surfaceStrong: 'rgba(255, 255, 255, 0.16)',
      text: '#f5f5f7', textMuted: 'rgba(245, 245, 247, 0.62)', accent: '#6aa9ff', accentText: '#0b1220', danger: '#ff6b6b', radius: '28px',
      font: 'system-ui, sans-serif' } },
    'launcher:light': { id: 'launcher:light', name: 'Default light', mode: 'light', tokens: {
      background: 'rgba(246, 246, 250, 0.72)', surface: 'rgba(0, 0, 0, 0.05)', surfaceStrong: 'rgba(0, 0, 0, 0.10)',
      text: '#16161a', textMuted: 'rgba(22, 22, 26, 0.6)', accent: '#2f6fe0', accentText: '#ffffff', danger: '#d93636', radius: '28px',
      font: 'system-ui, sans-serif' } }
  };

  var manifest = null;
  var views = new Map(); // viewId -> { frame, kind, id, instanceId, launchData, visible, el }
  var themes = Object.assign({}, DEFAULT_THEMES);
  var currentTheme = 'launcher:dark';
  var granted = new Set();
  var mediaState = { available: true, playing: true, title: 'Fake song', artist: 'Dev harness', app: 'Harness', positionMs: 42000, durationMs: 180000 };
  var viewsVisible = true;
  var nextView = 1;
  var loadedOnce = false;
  var alarms = new Map();

  var $ = function (id) { return document.getElementById(id); };
  function log(line) {
    var el = $('log');
    el.textContent = (new Date().toLocaleTimeString() + ' ' + line + '\n' + el.textContent).slice(0, 8000);
  }

  // ---- storage (localStorage, namespaced like the launcher does per plugin) ----
  function storeKey() { return 'spk-harness:' + manifest.id; }
  function readStore() { try { return JSON.parse(localStorage.getItem(storeKey()) || '{}'); } catch (e) { return {}; } }
  function writeStore(obj) {
    var json = JSON.stringify(obj);
    if (json.length > 1024 * 1024) throw err('quota_exceeded', 'Plugin storage is limited to 1 MB');
    localStorage.setItem(storeKey(), json);
    renderStorage();
  }
  function renderStorage() { $('storage').textContent = JSON.stringify(readStore(), null, 2); }

  function err(code, message) { return { code: code, message: message }; }
  function need(perm) { if (!granted.has(perm)) throw err('permission_denied', 'Add "' + perm + '" to permissions in manifest.json (or the user said no)'); }

  function post(view, msg) { if (view.frame.contentWindow) view.frame.contentWindow.postMessage({ __spatial: msg }, '*'); }
  function event(view, name, data) { post(view, { v: 1, type: 'event', name: name, data: data }); }
  function broadcast(name, data, except) { views.forEach(function (v) { if (v !== except) event(v, name, data); }); }

  function themePayload() { var t = themes[currentTheme]; return { id: t.id, mode: t.mode || 'dark', tokens: Object.assign({}, DEFAULT_THEMES['launcher:' + (t.mode || 'dark')].tokens, t.tokens) }; }
  function permsPayload() {
    return { granted: Array.from(granted), optional: manifest.optionalPermissions || [] };
  }
  function contribution(kind, id) {
    if (kind === 'background') return { entry: manifest.background, size: { width: 0.4, height: 0.3 } };
    return (manifest.contributes[kind === 'widget' ? 'widgets' : 'panels'] || []).filter(function (c) { return c.id === id; })[0];
  }

  // ---- bridge methods ----
  var methods = {
    'host.hello': function (v) {
      return { protocol: 1, host: { name: 'Dev harness', version: '0.1.0', platform: 'desktop' },
        plugin: { id: manifest.id, name: manifest.name, version: manifest.version },
        contribution: { kind: v.kind, id: v.id }, instanceId: v.instanceId, launchData: v.launchData,
        theme: themePayload(), permissions: permsPayload(), locale: navigator.language };
    },
    'storage.get': function (v, p) { var s = readStore(); return Object.prototype.hasOwnProperty.call(s, p.key) ? { found: true, value: s[p.key] } : { found: false, value: null }; },
    'storage.set': function (v, p) { checkKey(p.key); var s = readStore(); s[p.key] = p.value; writeStore(s); broadcast('storage', { key: p.key }, v); return null; },
    'storage.remove': function (v, p) { var s = readStore(); delete s[p.key]; writeStore(s); broadcast('storage', { key: p.key }, v); return null; },
    'storage.keys': function () { return Object.keys(readStore()); },
    'storage.clear': function (v) { writeStore({}); broadcast('storage', { key: null }, v); return null; },
    'view.info': function (v) { var c = contribution(v.kind, v.id); return { viewId: v.viewId, instanceId: v.instanceId, width: v.width || c.size.width, height: v.height || c.size.height, visible: v.visible }; },
    'view.setTitle': function (v, p) { v.el.querySelector('.title').textContent = p.title; return null; },
    'view.resize': function (v, p) {
      var c = contribution(v.kind, v.id);
      if (c.resizable === false) throw err('not_resizable', 'This view has "resizable": false');
      var min = c.minSize || { width: 0.1, height: 0.1 }; var max = c.maxSize || { width: 3, height: 3 };
      v.width = Math.min(max.width, Math.max(min.width, p.width));
      v.height = Math.min(max.height, Math.max(min.height, p.height));
      sizeFrame(v);
      return null;
    },
    'view.close': function (v) { closeView(v.viewId); return null; },
    'panels.open': function (v, p) { var id = openView('panel', p.panel, p.data); if (!id) throw err('not_found', 'No panel "' + p.panel + '" in contributes.panels'); return { viewId: id }; },
    'permissions.list': function () { return permsPayload(); },
    'permissions.request': function (v, p) {
      if ((manifest.optionalPermissions || []).indexOf(p.permission) < 0) throw err('not_declared', p.permission + ' is not in optionalPermissions');
      if (!granted.has(p.permission) && window.confirm(manifest.name + ' asks for: ' + p.permission)) { granted.add(p.permission); renderPerms(); broadcast('permissions', permsPayload()); }
      return { granted: granted.has(p.permission) };
    },
    'notify.show': function (v, p) { need('notifications'); log('NOTIFICATION ' + p.title + ': ' + p.body); toast(p.title + (p.body ? ' — ' + p.body : '')); return null; },
    'alarms.set': function (v, p) {
      need('notifications');
      if (!(p.at > 0)) throw err('bad_request', 'at must be a time in milliseconds');
      if (!alarms.has(p.id) && alarms.size >= 20) throw err('quota_exceeded', 'At most 20 alarms per plugin');
      methods['alarms.cancel'](v, p);
      var a = { id: p.id, at: p.at, title: p.title, body: p.body };
      a.timer = setTimeout(function () { alarms.delete(p.id); toast('⏰ ' + a.title + (a.body ? ' — ' + a.body : '')); log('ALARM ' + p.id); broadcast('alarm', { id: p.id }); }, Math.max(0, p.at - Date.now()));
      alarms.set(p.id, a); return null;
    },
    'alarms.cancel': function (v, p) { var a = alarms.get(p.id); if (a) { clearTimeout(a.timer); alarms.delete(p.id); } return null; },
    'alarms.list': function () { need('notifications'); return Array.from(alarms.values()).map(function (a) { return { id: a.id, at: a.at, title: a.title, body: a.body }; }); },
    'clipboard.writeText': function (v, p) { need('clipboard.write'); if (navigator.clipboard) navigator.clipboard.writeText(p.text).catch(function () {}); return null; },
    'media.state': function () { need('media.control'); return mediaState; },
    'media.command': function (v, p) {
      need('media.control');
      if (p.command === 'play') mediaState.playing = true; else if (p.command === 'pause') mediaState.playing = false;
      else if (p.command === 'toggle') mediaState.playing = !mediaState.playing;
      else if (p.command === 'next' || p.command === 'previous') { mediaState.title = 'Fake song ' + Math.floor(Math.random() * 100); mediaState.positionMs = 0; }
      else throw err('bad_request', 'unknown media command');
      broadcast('media', mediaState); renderMediaButton(); return null;
    },
    'apps.list': function () { need('apps'); return [{ packageName: 'com.oculus.browser', label: 'Browser' }, { packageName: 'com.example.game', label: 'Some game' }]; },
    'apps.launch': function (v, p) { need('apps'); toast('Would launch ' + p.packageName); return null; },
    'input.focus': function () { return null; },
    'host.openUrl': function (v, p) { if (!/^https:\/\//.test(p.url)) throw err('bad_request', 'Only https links can be opened'); window.open(p.url, '_blank', 'noopener'); return null; }
  };
  // Lets tests and curious people add or replace methods from the console, e.g. launcher-only ones.
  window.spkHarness = { methods: methods, broadcast: broadcast };
  function checkKey(k) { if (typeof k !== 'string' || !k.length || k.length > 200) throw err('bad_request', 'storage keys are strings of 1 to 200 characters'); }

  window.addEventListener('message', function (e) {
    var msg = e.data && e.data.__spatial; if (!msg || msg.type !== 'call') return;
    var view = null; views.forEach(function (v) { if (v.frame.contentWindow === e.source) view = v; });
    if (!view) return;
    var reply = { v: 1, type: 'result', id: msg.id };
    try {
      var fn = methods[msg.method];
      if (!fn) throw err('unknown_method', 'No method ' + msg.method + ' (privileged or misspelled)');
      reply.ok = true; reply.value = fn(view, msg.params || {});
      if (reply.value === undefined) reply.value = null;
      log(view.id + ' → ' + msg.method + ' ✓');
    } catch (x) {
      reply.ok = false; reply.error = x && x.code ? x : err('internal', String(x));
      log(view.id + ' → ' + msg.method + ' ✗ ' + reply.error.code + ': ' + reply.error.message);
    }
    post(view, reply);
  });

  // ---- views ----
  function sizeFrame(v) {
    var c = contribution(v.kind, v.id);
    v.frame.style.width = Math.round((v.width || c.size.width) * PX_PER_METER) + 'px';
    v.frame.style.height = Math.round((v.height || c.size.height) * PX_PER_METER) + 'px';
  }
  function openView(kind, id, launchData) {
    var c = contribution(kind, id); if (!c) return null;
    var viewId = 'view-' + nextView++;
    var el = document.createElement('div');
    el.className = 'view' + (c.transparent ? '' : ' glass');
    el.innerHTML = '<header><span class="title"></span><button class="small-btn">close</button></header>';
    el.querySelector('.title').textContent = (kind === 'background' ? 'background page' : c.name) + ' (' + kind + ')';
    var frame = document.createElement('iframe');
    frame.src = '/' + c.entry;
    frame.setAttribute('allow', 'clipboard-write');
    el.appendChild(frame);
    var v = { viewId: viewId, kind: kind, id: kind === 'background' ? 'background' : id, instanceId: 'dev-' + kind + '-' + id, launchData: launchData === undefined ? null : launchData, visible: viewsVisible, frame: frame, el: el };
    el.querySelector('button').onclick = function () { closeView(viewId); };
    views.set(viewId, v);
    sizeFrame(v);
    $('views').appendChild(el);
    log('opened ' + kind + ' ' + id);
    return viewId;
  }
  function closeView(viewId) { var v = views.get(viewId); if (!v) return; v.el.remove(); views.delete(viewId); log('closed ' + v.kind + ' ' + v.id); }

  function toast(text) {
    var t = document.createElement('div');
    t.textContent = text;
    t.style.cssText = 'position:fixed;right:20px;bottom:20px;background:#222c;color:#fff;padding:12px 18px;border-radius:14px;z-index:9;';
    document.body.appendChild(t); setTimeout(function () { t.remove(); }, 3500);
  }

  // ---- sidebar ----
  function renderPerms() {
    var box = $('perms'); box.innerHTML = '';
    var all = (manifest.permissions || []).concat(manifest.optionalPermissions || []);
    if (!all.length) { box.innerHTML = '<p class="muted small">This plugin asks for none.</p>'; return; }
    all.forEach(function (p) {
      var l = document.createElement('label'); var cb = document.createElement('input');
      cb.type = 'checkbox'; cb.checked = granted.has(p);
      cb.onchange = function () { if (cb.checked) granted.add(p); else granted.delete(p); broadcast('permissions', permsPayload()); };
      l.appendChild(cb); l.appendChild(document.createTextNode(' ' + p + ((manifest.optionalPermissions || []).indexOf(p) >= 0 ? ' (optional)' : '')));
      box.appendChild(l);
    });
  }
  function renderMediaButton() { $('media-toggle').textContent = 'Media: ' + (mediaState.playing ? 'playing' : 'paused'); }

  function setup(data) {
    manifest = data.manifest;
    var problems = $('problems'); problems.innerHTML = '';
    (data.errors || []).forEach(function (e) { var d = document.createElement('div'); d.className = 'error'; d.textContent = e; problems.appendChild(d); });
    (data.warnings || []).forEach(function (e) { var d = document.createElement('div'); d.className = 'warning'; d.textContent = e; problems.appendChild(d); });
    if (!manifest) { $('plugin-name').textContent = 'manifest.json has problems'; return; }
    $('plugin-name').textContent = manifest.name || manifest.id;
    $('plugin-meta').textContent = manifest.id + ' · ' + manifest.version;
    granted = new Set(manifest.permissions || []);

    var c = manifest.contributes || {};
    var box = $('contribs'); box.innerHTML = '';
    var addBtn = function (kind, id, label) {
      var b = document.createElement('button');
      b.innerHTML = '<span class="kind"></span><span></span>';
      b.firstChild.textContent = kind; b.lastChild.textContent = label;
      b.onclick = function () { openView(kind, id, null); };
      box.appendChild(b);
    };
    (c.widgets || []).forEach(function (w) { addBtn('widget', w.id, w.name); });
    (c.panels || []).forEach(function (p) { addBtn('panel', p.id, p.name); });
    if (manifest.background) addBtn('background', 'background', manifest.background);

    themes = Object.assign({}, DEFAULT_THEMES);
    (c.themes || []).forEach(function (t) { themes[manifest.id + ':' + t.id] = { id: manifest.id + ':' + t.id, name: t.name + ' (this plugin)', mode: t.mode || 'dark', tokens: t.tokens }; });
    var sel = $('theme'); sel.innerHTML = '';
    Object.keys(themes).forEach(function (k) { var o = document.createElement('option'); o.value = k; o.textContent = themes[k].name; sel.appendChild(o); });
    sel.value = themes[currentTheme] ? currentTheme : 'launcher:dark';
    sel.onchange = function () { currentTheme = sel.value; broadcast('theme', themePayload()); };

    var cmds = $('commands'); cmds.innerHTML = '';
    (c.palmActions || []).forEach(function (a) {
      var b = document.createElement('button'); b.textContent = 'Palm: ' + a.label;
      b.onclick = function () {
        if (a.opens) { openView('panel', a.opens, null); return; }
        var bg = null; views.forEach(function (v) { if (v.kind === 'background') bg = v; });
        if (!bg) bg = views.get(openView('background', 'background', null));
        // The SDK holds events for a few seconds until a listener exists, so sending right away is safe.
        var send = function () { event(bg, 'command', { id: a.command, args: null }); };
        if (bg.frame.contentDocument && bg.frame.contentDocument.readyState === 'complete') send(); else bg.frame.addEventListener('load', send, { once: true });
      };
      cmds.appendChild(b);
    });
    renderPerms(); renderStorage(); renderMediaButton();
    var firstLoad = !loadedOnce; loadedOnce = true;
    // Open the first widget or panel so there is something to look at.
    if (firstLoad && !views.size) { var first = (c.widgets || [])[0] ? ['widget', c.widgets[0].id] : (c.panels || [])[0] ? ['panel', c.panels[0].id] : null; if (first) openView(first[0], first[1], null); }
  }

  $('toggle-visible').onclick = function () {
    viewsVisible = !viewsVisible;
    this.textContent = viewsVisible ? 'Hide views' : 'Show views';
    views.forEach(function (v) { v.visible = viewsVisible; v.el.classList.toggle('hidden', !viewsVisible); event(v, 'visibility', { visible: viewsVisible }); });
  };
  $('media-toggle').onclick = function () { mediaState.playing = !mediaState.playing; renderMediaButton(); broadcast('media', mediaState); };
  $('clear-storage').onclick = function () { localStorage.removeItem(storeKey()); renderStorage(); broadcast('storage', { key: null }); };

  function load() { return fetch('/__dev/manifest').then(function (r) { return r.json(); }).then(setup); }
  load();

  // Live reload: reopen the same views after an edit.
  var es = new EventSource('/__dev/events');
  es.onmessage = function () {
    var open = []; views.forEach(function (v) { open.push([v.kind, v.id, v.launchData]); closeView(v.viewId); });
    load().then(function () { open.forEach(function (o) { openView(o[0], o[1], o[2]); }); });
  };
})();
