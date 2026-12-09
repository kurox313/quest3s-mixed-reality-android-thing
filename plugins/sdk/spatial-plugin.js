/*
 * Spatial plugin SDK, protocol v1.
 *
 * Plugins load this file with:
 *   <script src="/__host/spatial-plugin.js"></script>
 *
 * The launcher serves it at that path for every plugin, and the dev harness
 * (plugins/tools/spk.mjs serve) does the same, so plugins never ship a copy.
 *
 * It exposes one global, `spatial`. Every call returns a Promise.
 * See docs/plugins/api.md for the full reference.
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
(function () {
  'use strict';
  if (window.spatial) return;

  var PROTOCOL = 1;
  var EVENT_BUFFER_MS = 5000;

  var nextId = 1;
  var pending = new Map();
  var listeners = new Map();
  // Events that arrive before anyone listens (for example a palm-menu
  // command that starts a background page) are held for a few seconds.
  var buffered = [];
  var helloPromise = null;
  var send = null;

  function SpatialError(code, message) {
    var err = new Error(message || code);
    err.name = 'SpatialError';
    err.code = code;
    return err;
  }

  function applyTheme(theme) {
    if (!theme || !theme.tokens) return;
    var root = document.documentElement;
    Object.keys(theme.tokens).forEach(function (key) {
      var cssName = '--sp-' + key.replace(/[A-Z]/g, function (c) { return '-' + c.toLowerCase(); });
      root.style.setProperty(cssName, String(theme.tokens[key]));
    });
    root.dataset.spTheme = theme.mode === 'light' ? 'light' : 'dark';
  }

  function emit(name, data) {
    var set = listeners.get(name);
    if (!set || set.size === 0) {
      buffered.push({ name: name, data: data, at: Date.now() });
      return;
    }
    set.forEach(function (fn) {
      try { fn(data); } catch (e) { console.error('[spatial] listener for "' + name + '" threw', e); }
    });
  }

  function receive(raw) {
    var msg = raw;
    if (typeof raw === 'string') {
      try { msg = JSON.parse(raw); } catch (e) { return; }
    }
    if (!msg || msg.v !== PROTOCOL) return;
    if (msg.type === 'result') {
      var p = pending.get(msg.id);
      if (!p) return;
      pending.delete(msg.id);
      if (msg.ok) p.resolve(msg.value);
      else p.reject(SpatialError((msg.error && msg.error.code) || 'error', msg.error && msg.error.message));
    } else if (msg.type === 'event') {
      if (msg.name === 'theme') applyTheme(msg.data);
      emit(msg.name, msg.data);
    }
  }

  if (window.__spatialHost && typeof window.__spatialHost.postMessage === 'function') {
    // Running inside the launcher: Android WebMessageListener channel.
    var hostPort = window.__spatialHost;
    send = function (m) { hostPort.postMessage(JSON.stringify(m)); };
    hostPort.addEventListener('message', function (e) { receive(e.data); });
  } else if (window.parent && window.parent !== window) {
    // Running inside the desktop dev harness (an iframe).
    send = function (m) { window.parent.postMessage({ __spatial: m }, '*'); };
    window.addEventListener('message', function (e) {
      if (e.source === window.parent && e.data && e.data.__spatial) receive(e.data.__spatial);
    });
  } else {
    console.warn('[spatial] No launcher found. Open this plugin with `node plugins/tools/spk.mjs serve <folder>` to test it on a computer.');
  }

  function call(method, params) {
    if (!send) return Promise.reject(SpatialError('no_host', 'Not running inside the launcher or the dev harness'));
    var id = nextId++;
    return new Promise(function (resolve, reject) {
      pending.set(id, { resolve: resolve, reject: reject });
      send({ v: PROTOCOL, type: 'call', id: id, method: method, params: params === undefined ? {} : params });
    });
  }

  function on(name, fn) {
    if (typeof fn !== 'function') throw new TypeError('listener must be a function');
    var set = listeners.get(name);
    if (!set) { set = new Set(); listeners.set(name, set); }
    set.add(fn);
    // Flush buffered events for this name.
    var now = Date.now();
    buffered = buffered.filter(function (ev) {
      if (now - ev.at > EVENT_BUFFER_MS) return false;
      if (ev.name !== name) return true;
      try { fn(ev.data); } catch (e) { console.error(e); }
      return false;
    });
    return function () { off(name, fn); };
  }

  function off(name, fn) {
    var set = listeners.get(name);
    if (set) set.delete(fn);
  }

  function ready() {
    if (!helloPromise) {
      helloPromise = call('host.hello', { protocol: PROTOCOL }).then(function (info) {
        applyTheme(info.theme);
        return info;
      });
    }
    return helloPromise;
  }

  var spatial = Object.freeze({
    protocol: PROTOCOL,
    ready: ready,
    on: on,
    off: off,
    call: call,
    storage: Object.freeze({
      get: function (key, fallback) {
        return call('storage.get', { key: key }).then(function (r) { return r.found ? r.value : fallback; });
      },
      set: function (key, value) { return call('storage.set', { key: key, value: value === undefined ? null : value }); },
      remove: function (key) { return call('storage.remove', { key: key }); },
      keys: function () { return call('storage.keys'); },
      clear: function () { return call('storage.clear'); }
    }),
    view: Object.freeze({
      info: function () { return call('view.info'); },
      setTitle: function (title) { return call('view.setTitle', { title: String(title) }); },
      resize: function (size) { return call('view.resize', { width: size.width, height: size.height }); },
      close: function () { return call('view.close'); }
    }),
    panels: Object.freeze({
      open: function (panelId, options) {
        return call('panels.open', { panel: panelId, data: options && options.data !== undefined ? options.data : null });
      }
    }),
    permissions: Object.freeze({
      list: function () { return call('permissions.list'); },
      has: function (permission) { return call('permissions.list').then(function (l) { return l.granted.indexOf(permission) >= 0; }); },
      request: function (permission) { return call('permissions.request', { permission: permission }).then(function (r) { return r.granted; }); }
    }),
    notify: function (options) {
      return call('notify.show', { title: String(options.title || ''), body: String(options.body || '') });
    },
    alarms: Object.freeze({
      set: function (id, at, options) {
        var when = at instanceof Date ? at.getTime() : Number(at);
        return call('alarms.set', { id: String(id), at: when, title: String((options && options.title) || ''), body: String((options && options.body) || '') });
      },
      cancel: function (id) { return call('alarms.cancel', { id: String(id) }); },
      list: function () { return call('alarms.list'); }
    }),
    clipboard: Object.freeze({
      writeText: function (text) { return call('clipboard.writeText', { text: String(text) }); }
    }),
    media: Object.freeze({
      state: function () { return call('media.state'); },
      play: function () { return call('media.command', { command: 'play' }); },
      pause: function () { return call('media.command', { command: 'pause' }); },
      toggle: function () { return call('media.command', { command: 'toggle' }); },
      next: function () { return call('media.command', { command: 'next' }); },
      previous: function () { return call('media.command', { command: 'previous' }); }
    }),
    apps: Object.freeze({
      list: function () { return call('apps.list'); },
      launch: function (packageName) { return call('apps.launch', { packageName: packageName }); }
    }),
    openUrl: function (url) { return call('host.openUrl', { url: String(url) }); },
    SpatialError: SpatialError
  });

  Object.defineProperty(window, 'spatial', { value: spatial, writable: false, configurable: false });

  // Tell the launcher when a text field gets or loses focus, so its keyboard can appear
  // under this window. Plugins get this for free by loading the SDK.
  function editable(el) {
    if (!el) return false;
    var tag = (el.tagName || '').toLowerCase();
    if (tag === 'textarea') return !el.readOnly && !el.disabled;
    if (tag === 'input') {
      var type = (el.type || 'text').toLowerCase();
      return ['text', 'search', 'email', 'url', 'tel', 'password', 'number', ''].indexOf(type) >= 0 && !el.readOnly && !el.disabled;
    }
    return !!el.isContentEditable;
  }
  function quiet() {}
  document.addEventListener('focusin', function (e) {
    if (editable(e.target)) call('input.focus', { editing: true }).catch(quiet);
  }, true);
  document.addEventListener('focusout', function (e) {
    if (!editable(e.target)) return;
    setTimeout(function () { if (!editable(document.activeElement)) call('input.focus', { editing: false }).catch(quiet); }, 150);
  }, true);
})();
