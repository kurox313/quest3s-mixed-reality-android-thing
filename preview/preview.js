// Roomtop preview: the launcher in a fake room, drawn with CSS 3D so real plugin pages
// (iframes) run inside the windows. It answers the same plugin bridge calls as the
// headset and the plugin dev harness.
// SPDX-License-Identifier: GPL-3.0-or-later
(function () {
  'use strict';
  var M = window.RoomMath, S = M.PX_PER_METER, V = M.v;
  var $ = function (id) { return document.getElementById(id); };
  var viewport = $('viewport'), world = $('world');
  var FOV = 90, EYE = 1.6, WALK = 1.6; // degrees, meters, meters per second
  var KEY = 'roomtop-preview:';

  // ---------------------------------------------------------------- rooms
  var ROOMS = {
    living: { name: 'Living room', minX: -2.6, maxX: 2.6, minZ: -3.2, maxZ: 1.6, height: 2.6, wall: '#d9d4cc', floor: 'wood',
      desks: [{ minX: 1.3, maxX: 2.55, minZ: -3.15, maxZ: -2.45, top: 0.75 }], sofa: true },
    bedroom: { name: 'Bedroom', minX: -1.8, maxX: 1.8, minZ: -2.4, maxZ: 1.4, height: 2.5, wall: '#c9d3dc', floor: 'carpet',
      desks: [{ minX: -1.75, maxX: -0.75, minZ: -2.35, maxZ: -1.8, top: 0.72 }], bed: true },
    studio: { name: 'Big studio', minX: -4, maxX: 4, minZ: -5, maxZ: 2, height: 3.2, wall: '#e8e4df', floor: 'concrete',
      desks: [{ minX: -1, maxX: 1, minZ: -1.2, maxZ: -0.4, top: 0.74 }], sofa: true }
  };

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

  var FAKE_APPS = [
    { packageName: 'com.oculus.browser', label: 'Browser', color: '#3b82f6', glyph: '🌐' },
    { packageName: 'com.oculus.tv', label: 'TV', color: '#ef4444', glyph: '📺' },
    { packageName: 'com.oculus.store', label: 'Store', color: '#8b5cf6', glyph: '🛍' },
    { packageName: 'com.oculus.camera', label: 'Camera', color: '#64748b', glyph: '📷' },
    { packageName: 'com.example.beatgame', label: 'Rhythm game', color: '#f59e0b', glyph: '🎵' },
    { packageName: 'com.example.paint', label: 'Paint', color: '#10b981', glyph: '🎨' }
  ];
  var DEFAULT_SITES = [
    { title: 'Wikipedia', url: 'https://en.m.wikipedia.org' },
    { title: 'Weather', url: 'https://wttr.in' },
    { title: 'YouTube', url: 'https://m.youtube.com' },
    { title: 'SideQuest', url: 'https://sidequestvr.com' }
  ];

  // ---------------------------------------------------------------- state
  function load(key, fallback) { try { var s = localStorage.getItem(KEY + key); return s ? JSON.parse(s) : fallback; } catch (e) { return fallback; } }
  function save(key, value) { try { localStorage.setItem(KEY + key, JSON.stringify(value)); } catch (e) { toast('Could not save: ' + e.message); } }

  var settings = Object.assign({ room: 'living', theme: 'launcher:dark', mood: null, sites: DEFAULT_SITES }, load('settings', {}));
  var room = ROOMS[settings.room] || ROOMS.living;
  var cam = { pos: V(0, EYE, 0), yaw: 0, pitch: -0.05 };
  var perspective = 1000;
  var plugins = [];          // from /api/plugins
  var pluginsById = {};      // manifest id -> plugin
  var themes = Object.assign({}, DEFAULT_THEMES);
  var moods = {};            // id -> environment
  var windows = new Map();   // wid -> win
  var frames = new Map();    // contentWindow -> win (plugin windows and background pages)
  var backgrounds = {};      // plugin id -> background "win"
  var nextWid = 1;
  var cinema = null;         // { wid, saved, others }
  var focused = null;
  var alarms = {};
  var mediaState = { available: true, playing: true, title: 'Preview song', artist: 'Roomtop preview', app: 'Preview', positionMs: 42000, durationMs: 180000 };

  // ---------------------------------------------------------------- helpers
  function css(m) { return 'matrix3d(' + m.map(function (x) { return Math.abs(x) < 1e-10 ? 0 : +x.toFixed(6); }).join(',') + ')'; }
  function el(tag, cls, text) { var e = document.createElement(tag); if (cls) e.className = cls; if (text != null) e.textContent = text; return e; }
  function toast(text) {
    var t = el('div', 'toast', text);
    $('toasts').appendChild(t);
    setTimeout(function () { t.classList.add('gone'); setTimeout(function () { t.remove(); }, 400); }, 3200);
  }
  function ask(text) {
    return new Promise(function (resolve) {
      $('dialog-text').textContent = text;
      $('dialog').classList.remove('hidden');
      $('dialog-yes').onclick = function () { $('dialog').classList.add('hidden'); resolve(true); };
      $('dialog-no').onclick = function () { $('dialog').classList.add('hidden'); resolve(false); };
    });
  }
  function themePayload() {
    var t = themes[settings.theme] || themes['launcher:dark'];
    var mode = t.mode === 'light' ? 'light' : 'dark';
    return { id: t.id, mode: mode, tokens: Object.assign({}, DEFAULT_THEMES['launcher:' + mode].tokens, t.tokens) };
  }
  function applyLauncherTheme() {
    var t = themePayload(), rootStyle = document.documentElement.style;
    Object.keys(t.tokens).forEach(function (k) { rootStyle.setProperty('--sp-' + k.replace(/[A-Z]/g, function (c) { return '-' + c.toLowerCase(); }), t.tokens[k]); });
    document.documentElement.dataset.spTheme = t.mode;
  }

  // ---------------------------------------------------------------- the room
  function plane(q, w, h, R, U, cls, style) {
    var e = el('div', 'surface ' + (cls || ''));
    e.style.width = (w * S) + 'px'; e.style.height = (h * S) + 'px';
    e.style.transform = css(M.placeMatrixAxes(q, w, h, R, U));
    if (style) Object.assign(e.style, style);
    world.appendChild(e);
    return e;
  }
  function box(min, max, color, cls) {
    var cx = (min.x + max.x) / 2, cy = (min.y + max.y) / 2, cz = (min.z + max.z) / 2;
    var w = max.x - min.x, h = max.y - min.y, d = max.z - min.z, X = V(1, 0, 0), Y = V(0, 1, 0), Z = V(0, 0, 1);
    var c = cls || 'box';
    plane(V(cx, max.y, cz), w, d, X, V(0, 0, -1), c + ' top', { background: color });
    plane(V(cx, cy, max.z), w, h, X, Y, c + ' side', { background: color });
    plane(V(cx, cy, min.z), w, h, V(-1, 0, 0), Y, c + ' side', { background: color });
    plane(V(min.x, cy, cz), d, h, Z, Y, c + ' side dark', { background: color });
    plane(V(max.x, cy, cz), d, h, V(0, 0, -1), Y, c + ' side dark', { background: color });
  }
  function buildRoom() {
    world.querySelectorAll('.surface').forEach(function (e) { e.remove(); });
    var r = room, W = r.maxX - r.minX, D = r.maxZ - r.minZ, H = r.height, cx = (r.minX + r.maxX) / 2, cz = (r.minZ + r.maxZ) / 2;
    var X = V(1, 0, 0), Y = V(0, 1, 0);
    plane(V(cx, 0, cz), W, D, X, V(0, 0, -1), 'floor ' + r.floor);
    plane(V(cx, H, cz), W, D, X, V(0, 0, 1), 'ceiling');
    plane(V(cx, H / 2, r.minZ), W, H, X, Y, 'wall', { backgroundColor: r.wall });
    plane(V(cx, H / 2, r.maxZ), W, H, V(-1, 0, 0), Y, 'wall', { backgroundColor: r.wall });
    plane(V(r.minX, H / 2, cz), D, H, V(0, 0, 1), Y, 'wall side-wall', { backgroundColor: r.wall });
    plane(V(r.maxX, H / 2, cz), D, H, V(0, 0, -1), Y, 'wall side-wall', { backgroundColor: r.wall });
    // A real window on the left wall, so the room feels like a room.
    plane(V(r.minX + 0.005, 1.5, cz - 0.4), 1.6, 1.2, V(0, 0, 1), Y, 'room-window');
    plane(V(cx, 0.003, cz - 0.6), Math.min(3, W - 1), Math.min(2, D - 1.5), X, V(0, 0, -1), 'rug');
    (r.desks || []).forEach(function (d) {
      box(V(d.minX, d.top - 0.04, d.minZ), V(d.maxX, d.top, d.maxZ), '#8a6a4a', 'box desk');
      [[d.minX + 0.03, d.minZ + 0.03], [d.maxX - 0.07, d.minZ + 0.03], [d.minX + 0.03, d.maxZ - 0.07], [d.maxX - 0.07, d.maxZ - 0.07]].forEach(function (p) {
        box(V(p[0], 0, p[1]), V(p[0] + 0.04, d.top - 0.04, p[1] + 0.04), '#5d4632');
      });
    });
    if (r.sofa) {
      box(V(-1.2, 0, r.maxZ - 0.9), V(1.2, 0.42, r.maxZ - 0.05), '#7d8a99');
      box(V(-1.2, 0.42, r.maxZ - 0.25), V(1.2, 0.85, r.maxZ - 0.05), '#6f7c8b');
    }
    if (r.bed) {
      box(V(-0.8, 0, r.maxZ - 2.1), V(0.8, 0.5, r.maxZ - 0.05), '#e9e4dc');
      box(V(-0.8, 0.5, r.maxZ - 0.3), V(0.8, 1.0, r.maxZ - 0.05), '#b9a58c');
    }
    // A plant in a corner.
    box(V(r.maxX - 0.45, 0, r.maxZ - 0.45), V(r.maxX - 0.15, 0.35, r.maxZ - 0.15), '#c96f4a');
    plane(V(r.maxX - 0.3, 0.75, r.maxZ - 0.3), 0.6, 0.8, V(-0.7071, 0, 0.7071), Y, 'leaves');
  }

  // ---------------------------------------------------------------- camera
  function resize() {
    perspective = M.perspectiveFor(viewport.clientWidth, FOV);
    viewport.style.perspective = perspective + 'px';
    render();
  }
  var renderQueued = false;
  function render() {
    if (renderQueued) return;
    renderQueued = true;
    requestAnimationFrame(function () {
      renderQueued = false;
      world.style.transform = 'translateZ(' + perspective + 'px) ' + css(M.viewMatrix(cam));
      updateVisibility();
    });
  }

  // ---------------------------------------------------------------- windows
  function placeWin(win) {
    win.el.style.width = Math.round(win.w * S) + 'px';
    win.el.style.height = Math.round(win.h * S) + 'px';
    win.el.style.transform = css(M.placeMatrix(win.q, win.w, win.h, win.ry, 0));
  }
  function saveLayout() {
    var list = [];
    windows.forEach(function (w) {
      if (w.transient) return;
      var q = cinema && cinema.wid === w.wid ? cinema.saved.q : w.q;
      var size = cinema && cinema.wid === w.wid ? cinema.saved : w;
      list.push({ type: w.type, plugin: w.plugin && w.plugin.manifest.id, kind: w.kind, cid: w.cid, instanceId: w.instanceId,
        launchData: w.launchData, url: w.url, title: w.title, q: q, ry: cinema && cinema.wid === w.wid ? cinema.saved.ry : w.ry, w: size.w, h: size.h });
    });
    save('layout:' + settings.room, list);
  }
  function inFront(dist, y) {
    var B = M.basis(cam.yaw, 0);
    var q = M.add(cam.pos, M.scale(B.f, dist));
    q.y = y == null ? cam.pos.y - 0.05 : y;
    return M.clampToRoom(q, room, 0.2);
  }
  /** New windows go on an arc around you, beside the home window instead of on top of it. */
  var SLOTS = [1, -1, 2, -2, 3, -3, 0];
  function freeSpot(win) {
    for (var i = 0; i < SLOTS.length; i++) {
      var B = M.basis(cam.yaw - SLOTS[i] * 0.6, 0);
      var q = M.clampToRoom(V(cam.pos.x + B.f.x * 1.2, cam.pos.y - 0.1, cam.pos.z + B.f.z * 1.2), room, 0.2);
      var taken = false;
      windows.forEach(function (o) { if (M.len(M.sub(o.q, q)) < Math.max(0.3, (o.w + win.w) / 2 - 0.05)) taken = true; });
      if (!taken) return q;
    }
    return M.add(inFront(1.0), V(0, 0.05 * (windows.size % 5), 0));
  }
  function contribution(plugin, kind, cid) {
    var c = plugin.manifest.contributes || {};
    if (kind === 'background') return { entry: plugin.manifest.background, size: { width: 0.4, height: 0.3 } };
    return ((kind === 'widget' ? c.widgets : c.panels) || []).filter(function (x) { return x.id === cid; })[0] || null;
  }

  /** Creates a window. opts: { type, title, w, h, q, ry, plugin, kind, cid, url, instanceId, launchData } */
  function openWindow(opts) {
    var wid = 'w' + nextWid++;
    var win = Object.assign({ wid: wid, w: 0.8, h: 0.6 }, opts);
    if (!win.q) win.q = freeSpot(win);
    if (win.ry == null) win.ry = M.faceYaw(win.q, cam.pos);

    var e = el('div', 'win');
    e.dataset.wid = wid;
    var glass = el('div', 'glass' + (win.transparent ? ' transparent' : ''));
    var body = el('div', 'win-body');
    glass.appendChild(body);
    e.appendChild(glass);
    var bar = el('div', 'win-bar');
    var close = el('button', 'win-btn close', '✕'); close.title = 'Close';
    var grab = el('div', 'win-grab'); grab.title = 'Drag to move. Scroll while dragging to push or pull.';
    var more = el('button', 'win-btn more', '⋯'); more.title = 'Cinema mode';
    bar.appendChild(close); bar.appendChild(grab); bar.appendChild(more);
    e.appendChild(bar);
    var corner = el('div', 'win-resize'); corner.title = 'Drag to resize';
    e.appendChild(corner);
    var title = el('div', 'win-title', win.title || '');
    e.appendChild(title);
    win.el = e; win.body = body; win.titleEl = title;

    close.onclick = function () { closeWindow(wid); };
    more.onclick = function () { toggleCinema(wid); };
    grab.addEventListener('pointerdown', function (ev) { startMove(win, ev); });
    corner.addEventListener('pointerdown', function (ev) { startResize(win, ev); });
    e.addEventListener('pointerdown', function () { focused = win; }, true);

    if (win.type === 'home') buildHome(win);
    else if (win.type === 'plugin') buildPluginFrame(win);
    else if (win.type === 'web') buildWeb(win);

    windows.set(wid, win);
    world.appendChild(e);
    placeWin(win);
    focused = win;
    saveLayout();
    render();
    return win;
  }
  function closeWindow(wid) {
    var win = windows.get(wid);
    if (!win) return;
    if (cinema && cinema.wid === wid) exitCinema();
    if (win.frame) frames.delete(win.frame.contentWindow);
    win.el.remove();
    windows.delete(wid);
    if (focused === win) focused = null;
    saveLayout();
  }

  // ---- moving and resizing
  var drag = null;
  function screenPoint(ev) {
    var r = viewport.getBoundingClientRect();
    return { x: ev.clientX - r.left - r.width / 2, y: ev.clientY - r.top - r.height / 2 };
  }
  function startMove(win, ev) {
    ev.preventDefault(); ev.stopPropagation();
    if (cinema && cinema.wid === win.wid) exitCinema();
    var offset = win.h / 2 + 0.05; // the grab bar sits just under the window
    var handle = M.sub(win.q, V(0, offset, 0));
    drag = { type: 'move', win: win, dist: M.len(M.sub(handle, cam.pos)), offset: offset };
    document.body.classList.add('dragging');
    win.el.classList.add('moving');
  }
  function startResize(win, ev) {
    ev.preventDefault(); ev.stopPropagation();
    drag = { type: 'resize', win: win };
    document.body.classList.add('dragging');
  }
  function sizeLimits(win) {
    if (win.type === 'plugin' && win.plugin) {
      var c = contribution(win.plugin, win.kind, win.cid) || {};
      if (c.resizable === false) return null;
      return { min: c.minSize || { width: 0.1, height: 0.1 }, max: c.maxSize || { width: 3, height: 3 } };
    }
    return { min: { width: 0.3, height: 0.25 }, max: { width: 3, height: 2 } };
  }
  function onDragMove(ev) {
    if (!drag) return;
    var p = screenPoint(ev), dir = M.rayDir(cam, p.x, p.y, perspective), win = drag.win;
    if (drag.type === 'move') {
      var handle = M.add(cam.pos, M.scale(dir, drag.dist));
      win.q = M.clampToRoom(M.add(handle, V(0, drag.offset, 0)), room, 0.05);
      win.ry = M.faceYaw(win.q, cam.pos);
      placeWin(win);
    } else if (drag.type === 'resize') {
      var A = M.axes(win.ry, 0);
      var hit = M.hitPlane(cam.pos, dir, win.q, A.N);
      var lim = sizeLimits(win);
      if (!hit || !lim) return;
      var rel = M.sub(hit, win.q);
      var w = M.clamp(Math.abs(M.dot(rel, A.R)) * 2, lim.min.width, lim.max.width);
      var h = M.clamp(Math.abs(M.dot(rel, A.U)) * 2, lim.min.height, lim.max.height);
      win.w = w; win.h = h;
      placeWin(win);
    }
  }
  function onDragEnd() {
    if (!drag) return;
    var win = drag.win;
    if (drag.type === 'move') {
      var s = M.snap(win, room);
      win.q = s.q; win.ry = s.ry;
      win.el.classList.remove('moving');
      if (s.snapped) { win.el.classList.add('snapped'); setTimeout(function () { win.el.classList.remove('snapped'); }, 500); }
      placeWin(win);
    } else if (win.frame) {
      sendEvent(win, 'resize', { width: win.w, height: win.h });
    }
    drag = null;
    document.body.classList.remove('dragging');
    saveLayout();
  }
  window.addEventListener('pointermove', onDragMove);
  window.addEventListener('pointerup', onDragEnd);
  window.addEventListener('wheel', function (ev) {
    if (drag && drag.type === 'move') {
      ev.preventDefault();
      drag.dist = M.clamp(drag.dist * (ev.deltaY > 0 ? 1.08 : 1 / 1.08), 0.4, 8);
      onDragMove(ev);
    }
  }, { passive: false });

  // ---- cinema mode
  function toggleCinema(wid) { if (cinema && cinema.wid === wid) exitCinema(); else enterCinema(wid); }
  function enterCinema(wid) {
    if (cinema) exitCinema();
    var win = windows.get(wid); if (!win) return;
    cinema = { wid: wid, saved: { q: win.q, ry: win.ry, w: win.w, h: win.h } };
    var aspect = win.w / win.h, w = Math.min(3.2, (room.maxX - room.minX) * 0.8);
    var h = Math.min(w / aspect, room.height * 0.75);
    win.w = h * aspect; win.h = h;
    if (win.type === 'plugin') { var lim = sizeLimits(win); if (lim) { win.w = Math.min(win.w, lim.max.width); win.h = Math.min(win.h, lim.max.height); } }
    win.q = inFront(Math.min(3.2, -room.minZ + cam.pos.z - 0.2), Math.max(1.45, win.h / 2 + 0.3));
    win.ry = M.faceYaw(win.q, cam.pos);
    placeWin(win);
    document.body.classList.add('cinema');
    win.el.classList.add('cinema-win');
    applyMood();
    toast('Cinema mode. Press Esc to leave.');
  }
  function exitCinema() {
    if (!cinema) return;
    var win = windows.get(cinema.wid);
    if (win) { Object.assign(win, cinema.saved); placeWin(win); win.el.classList.remove('cinema-win'); }
    cinema = null;
    document.body.classList.remove('cinema');
    applyMood();
    saveLayout();
  }

  // ---- visibility: windows you are not looking at stop drawing, like on the headset
  function updateVisibility() {
    windows.forEach(function (win) {
      var visible = M.angleFromView(cam, win.q) < 70 && !(cinema && cinema.wid !== win.wid);
      if (visible !== win.visible) {
        win.visible = visible;
        win.el.classList.toggle('asleep', !visible);
        if (win.frame) sendEvent(win, 'visibility', { visible: visible });
      }
    });
  }

  // ---------------------------------------------------------------- home window
  function tile(label, glyph, color, onClick, iconUrl) {
    var t = el('button', 'tile');
    var ic = el('div', 'tile-icon');
    if (iconUrl) { var img = el('img'); img.src = iconUrl; img.alt = ''; ic.appendChild(img); }
    else { ic.textContent = glyph; ic.style.background = color; }
    t.appendChild(ic);
    t.appendChild(el('div', 'tile-label', label));
    t.onclick = onClick;
    return t;
  }
  function buildHome(win) {
    var b = win.body; b.innerHTML = '';
    b.classList.add('home');
    var head = el('div', 'home-head');
    head.appendChild(el('div', 'home-clock'));
    var search = el('input', 'home-search'); search.placeholder = 'Search apps, sites and widgets'; search.type = 'search';
    head.appendChild(search);
    b.appendChild(head);
    var list = el('div', 'home-list');
    b.appendChild(list);
    function section(name, tiles) {
      var q = search.value.trim().toLowerCase();
      tiles = tiles.filter(function (t) { return !q || t.label.toLowerCase().indexOf(q) >= 0; });
      if (!tiles.length) return;
      list.appendChild(el('h3', null, name));
      var g = el('div', 'grid');
      tiles.forEach(function (t) { g.appendChild(tile(t.label, t.glyph, t.color, t.onClick, t.icon)); });
      list.appendChild(g);
    }
    function fill() {
      list.innerHTML = '';
      section('Apps', FAKE_APPS.map(function (a) {
        return { label: a.label, glyph: a.glyph, color: a.color, onClick: function () { toast('On the headset this opens ' + a.label + ' (' + a.packageName + ').'); } };
      }));
      var sites = settings.sites.map(function (s) {
        return { label: s.title, glyph: s.title.charAt(0).toUpperCase(), color: '#334155', onClick: function () { openWeb(s.url, s.title); } };
      });
      sites.push({ label: 'Add website', glyph: '+', color: 'rgba(255,255,255,0.15)', onClick: addSite });
      section('Websites', sites);
      var widgets = [];
      plugins.forEach(function (p) {
        if (!p.manifest) return;
        var c = p.manifest.contributes || {};
        (c.widgets || []).forEach(function (w) { widgets.push({ label: w.name, icon: '/api/plugin-icon/' + p.host, onClick: function () { openPlugin(p, 'widget', w.id); } }); });
        (c.panels || []).forEach(function (w) { if (!w.hidden) widgets.push({ label: w.name, icon: '/api/plugin-icon/' + p.host, onClick: function () { openPlugin(p, 'panel', w.id); } }); });
      });
      widgets.push({ label: 'Get plugins', glyph: '🧩', color: '#6366f1', onClick: function () {
        toast('On the headset this opens the plugin browser. Here, start the preview with --plugins <folder> to load your own.');
      } });
      section('Widgets and plugins', widgets);
    }
    search.oninput = fill;
    win.refresh = fill;
    fill();
    var clock = head.firstChild;
    (function tick() { clock.textContent = new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }); if (win.el && win.el.isConnected !== false) setTimeout(tick, 15000); })();
  }
  function addSite() {
    var url = window.prompt('Website address (https://…)', 'https://');
    if (!url || !/^https:\/\/[^ ]+\.[^ ]+/.test(url)) { if (url) toast('Use a full https:// address.'); return; }
    var title = url.replace(/^https:\/\/(www\.|m\.)?/, '').split(/[/.]/)[0];
    title = title.charAt(0).toUpperCase() + title.slice(1);
    settings.sites = settings.sites.concat([{ title: title, url: url }]);
    save('settings', settings);
    refreshHomes();
  }
  function refreshHomes() { windows.forEach(function (w) { if (w.refresh) w.refresh(); }); }
  function openHome() {
    var existing = null; windows.forEach(function (w) { if (w.type === 'home') existing = w; });
    if (existing) { existing.q = inFront(1.2); existing.ry = M.faceYaw(existing.q, cam.pos); placeWin(existing); saveLayout(); return existing; }
    return openWindow({ type: 'home', title: 'Home', w: 1.05, h: 0.8, q: inFront(1.2) });
  }

  // ---------------------------------------------------------------- website windows
  function openWeb(url, title) { return openWindow({ type: 'web', title: title || url, url: url, w: 1.1, h: 0.75 }); }
  function buildWeb(win) {
    var b = win.body;
    var top = el('div', 'web-top');
    top.appendChild(el('span', 'web-url', win.url));
    var ext = el('button', 'small', 'Open in a tab'); ext.onclick = function () { window.open(win.url, '_blank', 'noopener'); };
    top.appendChild(ext);
    b.appendChild(top);
    var f = el('iframe', 'web-frame');
    f.src = win.url;
    f.referrerPolicy = 'no-referrer';
    f.setAttribute('sandbox', 'allow-scripts allow-same-origin allow-forms allow-popups');
    b.appendChild(f);
    b.appendChild(el('div', 'web-note', 'Blank? Many sites refuse to be shown inside other pages on a computer. On the headset they open normally.'));
  }

  // ---------------------------------------------------------------- plugin windows and bridge
  function storeKey(p) { return 'store:' + p.manifest.id; }
  function grantedFor(p) {
    var g = load('perms:' + p.manifest.id, null);
    return new Set(g || (p.manifest.permissions || []));
  }
  function setGranted(p, set) { save('perms:' + p.manifest.id, Array.from(set)); }
  function instanceId() { return 'pv-' + Math.random().toString(36).slice(2, 10); }

  function openPlugin(p, kind, cid, launchData, near) {
    var c = contribution(p, kind, cid);
    if (!c) { toast('No ' + kind + ' "' + cid + '" in ' + p.manifest.name); return null; }
    var q = near ? M.add(near.q, M.scale(M.axes(near.ry).R, near.w / 2 + c.size.width / 2 + 0.05)) : null;
    return openWindow({ type: 'plugin', title: c.name, plugin: p, kind: kind, cid: cid, w: c.size.width, h: c.size.height,
      transparent: !!c.transparent, instanceId: instanceId(), launchData: launchData === undefined ? null : launchData, q: q });
  }
  function buildPluginFrame(win) {
    var c = contribution(win.plugin, win.kind, win.cid);
    var f = el('iframe', 'plugin-frame');
    f.src = win.plugin.origin + '/' + (c ? c.entry : 'index.html');
    f.setAttribute('allow', 'clipboard-write');
    win.frame = f;
    win.visible = true;
    win.body.appendChild(f);
    f.addEventListener('load', function () { win.loaded = true; frames.set(f.contentWindow, win); });
    // contentWindow exists right away for a same-document iframe; register early too.
    setTimeout(function () { if (f.contentWindow) frames.set(f.contentWindow, win); }, 0);
  }
  function backgroundFor(p) {
    if (backgrounds[p.manifest.id]) return backgrounds[p.manifest.id];
    var f = el('iframe', 'background-frame');
    f.src = p.origin + '/' + p.manifest.background;
    var win = { wid: 'bg-' + p.host, type: 'plugin', kind: 'background', cid: 'background', plugin: p, frame: f, visible: false, instanceId: 'bg', launchData: null, w: 0.4, h: 0.3, transparent: true, loaded: false, queue: [] };
    f.addEventListener('load', function () { win.loaded = true; win.queue.splice(0).forEach(function (fn) { fn(); }); });
    document.body.appendChild(f);
    setTimeout(function () { frames.set(f.contentWindow, win); }, 0);
    backgrounds[p.manifest.id] = win;
    return win;
  }

  function post(win, msg) {
    // Before the plugin page has loaded, the frame still holds a blank page from our own origin.
    if (win.loaded && win.frame && win.frame.contentWindow) win.frame.contentWindow.postMessage({ __spatial: msg }, win.plugin.origin);
  }
  function sendEvent(win, name, data) { post(win, { v: 1, type: 'event', name: name, data: data }); }
  function pluginViews(p) {
    var out = [];
    windows.forEach(function (w) { if (w.plugin === p) out.push(w); });
    if (backgrounds[p.manifest.id]) out.push(backgrounds[p.manifest.id]);
    return out;
  }
  function broadcastPlugin(p, name, data, except) { pluginViews(p).forEach(function (w) { if (w !== except) sendEvent(w, name, data); }); }
  function broadcastAll(name, data) { windows.forEach(function (w) { if (w.frame) sendEvent(w, name, data); }); Object.keys(backgrounds).forEach(function (k) { sendEvent(backgrounds[k], name, data); }); }

  function err(code, message) { return { code: code, message: message }; }
  function need(win, perm) { if (!grantedFor(win.plugin).has(perm)) throw err('permission_denied', 'Needs "' + perm + '"'); }
  function permsPayload(p) { return { granted: Array.from(grantedFor(p)), optional: p.manifest.optionalPermissions || [] }; }
  function readStore(p) { return load(storeKey(p), {}); }
  function writeStore(p, obj) {
    if (JSON.stringify(obj).length > 1024 * 1024) throw err('quota_exceeded', 'Plugin storage is limited to 1 MB');
    save(storeKey(p), obj);
  }

  var methods = {
    'host.hello': function (win) {
      var p = win.plugin;
      return { protocol: 1, host: { name: 'Roomtop preview', version: '0.1.0', platform: 'desktop' },
        plugin: { id: p.manifest.id, name: p.manifest.name, version: p.manifest.version },
        contribution: { kind: win.kind, id: win.cid }, instanceId: win.instanceId, launchData: win.launchData,
        theme: themePayload(), permissions: permsPayload(p), locale: navigator.language };
    },
    'storage.get': function (win, a) { var s = readStore(win.plugin); return Object.prototype.hasOwnProperty.call(s, a.key) ? { found: true, value: s[a.key] } : { found: false, value: null }; },
    'storage.set': function (win, a) {
      if (typeof a.key !== 'string' || !a.key.length || a.key.length > 200) throw err('bad_request', 'storage keys are strings of 1 to 200 characters');
      var s = readStore(win.plugin); s[a.key] = a.value; writeStore(win.plugin, s); broadcastPlugin(win.plugin, 'storage', { key: a.key }, win); return null;
    },
    'storage.remove': function (win, a) { var s = readStore(win.plugin); delete s[a.key]; writeStore(win.plugin, s); broadcastPlugin(win.plugin, 'storage', { key: a.key }, win); return null; },
    'storage.keys': function (win) { return Object.keys(readStore(win.plugin)); },
    'storage.clear': function (win) { writeStore(win.plugin, {}); broadcastPlugin(win.plugin, 'storage', { key: null }, win); return null; },
    'view.info': function (win) { return { viewId: win.wid, instanceId: win.instanceId, width: win.w, height: win.h, visible: !!win.visible }; },
    'view.setTitle': function (win, a) { win.title = a.title; if (win.titleEl) win.titleEl.textContent = a.title; return null; },
    'view.resize': function (win, a) {
      var lim = sizeLimits(win);
      if (!lim) throw err('not_resizable', 'This view has "resizable": false');
      if (!(a.width > 0 && a.height > 0)) throw err('bad_request', 'width and height are meters');
      win.w = M.clamp(a.width, lim.min.width, lim.max.width); win.h = M.clamp(a.height, lim.min.height, lim.max.height);
      if (win.el) { placeWin(win); saveLayout(); }
      return null;
    },
    'view.close': function (win) { if (win.kind === 'background') return null; closeWindow(win.wid); return null; },
    'panels.open': function (win, a) {
      var w = openPlugin(win.plugin, 'panel', a.panel, a.data, win.el ? win : null);
      if (!w) throw err('not_found', 'No panel "' + a.panel + '"');
      return { viewId: w.wid };
    },
    'permissions.list': function (win) { return permsPayload(win.plugin); },
    'permissions.request': function (win, a) {
      var p = win.plugin;
      if ((p.manifest.optionalPermissions || []).indexOf(a.permission) < 0) throw err('not_declared', a.permission + ' is not in optionalPermissions');
      var g = grantedFor(p);
      if (g.has(a.permission)) return { granted: true };
      return ask(p.manifest.name + ' asks for: ' + a.permission).then(function (yes) {
        if (yes) { g.add(a.permission); setGranted(p, g); broadcastPlugin(p, 'permissions', permsPayload(p)); }
        return { granted: yes };
      });
    },
    'notify.show': function (win, a) { need(win, 'notifications'); toast('🔔 ' + a.title + (a.body ? ': ' + a.body : '')); return null; },
    'alarms.set': function (win, a) {
      need(win, 'notifications');
      if (!(a.at > 0)) throw err('bad_request', 'at must be a time in milliseconds');
      var p = win.plugin, mine = alarms[p.manifest.id] = alarms[p.manifest.id] || {};
      if (!mine[a.id] && Object.keys(mine).length >= 20) throw err('quota_exceeded', 'At most 20 alarms per plugin');
      if (mine[a.id]) clearTimeout(mine[a.id].timer);
      var al = { id: a.id, at: a.at, title: a.title, body: a.body };
      al.timer = setTimeout(function () { delete mine[a.id]; toast('⏰ ' + (al.title || 'Alarm') + (al.body ? ': ' + al.body : '')); broadcastPlugin(p, 'alarm', { id: a.id }); }, Math.max(0, a.at - Date.now()));
      mine[a.id] = al; return null;
    },
    'alarms.cancel': function (win, a) { var mine = alarms[win.plugin.manifest.id] || {}; if (mine[a.id]) { clearTimeout(mine[a.id].timer); delete mine[a.id]; } return null; },
    'alarms.list': function (win) { need(win, 'notifications'); var mine = alarms[win.plugin.manifest.id] || {}; return Object.keys(mine).map(function (k) { var x = mine[k]; return { id: x.id, at: x.at, title: x.title, body: x.body }; }); },
    'clipboard.writeText': function (win, a) { need(win, 'clipboard.write'); if (navigator.clipboard) navigator.clipboard.writeText(a.text).catch(function () {}); toast('Copied'); return null; },
    'media.state': function (win) { need(win, 'media.control'); return mediaState; },
    'media.command': function (win, a) {
      need(win, 'media.control');
      if (a.command === 'play') mediaState.playing = true; else if (a.command === 'pause') mediaState.playing = false;
      else if (a.command === 'toggle') mediaState.playing = !mediaState.playing;
      else if (a.command === 'next' || a.command === 'previous') { mediaState.title = 'Preview song ' + (1 + Math.floor(Math.random() * 99)); mediaState.positionMs = 0; }
      else throw err('bad_request', 'unknown media command');
      broadcastAll('media', mediaState); return null;
    },
    'apps.list': function (win) { need(win, 'apps'); return FAKE_APPS.map(function (a) { return { packageName: a.packageName, label: a.label }; }); },
    'apps.launch': function (win, a) { need(win, 'apps'); toast('On the headset this opens ' + a.packageName); return null; },
    'input.focus': function () { return null; }, // your computer keyboard types into plugin fields directly
    'host.openUrl': function (win, a) { if (!/^https:\/\//.test(a.url)) throw err('bad_request', 'Only https links can be opened'); openWeb(a.url); return null; }
  };
  window.roomtopPreview = { methods: methods, windows: windows, cam: cam, render: render, openHome: openHome, openPlugin: openPlugin, plugins: function () { return plugins; } };

  window.addEventListener('message', function (e) {
    var msg = e.data && e.data.__spatial;
    if (!msg || msg.type !== 'call') return;
    var win = frames.get(e.source);
    if (!win || e.origin !== win.plugin.origin) return;
    win.loaded = true; // a call from the plugin page means it is there, even before its load event
    var reply = { v: 1, type: 'result', id: msg.id };
    Promise.resolve().then(function () {
      var fn = methods[msg.method];
      if (!fn) throw err('unknown_method', 'No method ' + msg.method);
      return fn(win, msg.params || {});
    }).then(function (value) {
      reply.ok = true; reply.value = value === undefined ? null : value; post(win, reply);
    }, function (x) {
      reply.ok = false; reply.error = x && x.code ? x : err('internal', String(x)); post(win, reply);
      console.warn('[preview] ' + win.plugin.manifest.id + ' ' + msg.method + ' failed:', reply.error);
    });
  });

  // ---------------------------------------------------------------- moods and themes
  function applyMood() {
    var m = settings.mood && moods[settings.mood];
    var color = m ? m.tint : 'transparent', pass = m ? (m.passthrough == null ? 1 : m.passthrough) : 1;
    if (cinema) { color = '#000000b8'; pass = Math.min(pass, 0.6); }
    // Moods tint the room (passthrough on the headset), never the windows.
    document.documentElement.style.setProperty('--room-tint', color);
    document.documentElement.style.setProperty('--room-opacity', String(pass));
  }

  // ---------------------------------------------------------------- palm menu
  function palmItem(label, fn, active) {
    var b = el('button', 'palm-item' + (active ? ' active' : ''), label);
    b.onclick = function () { closePalm(); fn(); };
    return b;
  }
  function openPalm() {
    var menu = $('palm-menu'); menu.innerHTML = '';
    var row = el('div', 'palm-row');
    row.appendChild(palmItem('🏠 Home', openHome));
    row.appendChild(palmItem('🧲 Gather windows', gather));
    row.appendChild(palmItem(cinema ? '🎬 Leave cinema' : '🎬 Cinema', function () {
      if (cinema) exitCinema(); else if (focused && focused.el) enterCinema(focused.wid); else toast('Click a window first, then choose Cinema.');
    }));
    menu.appendChild(row);

    menu.appendChild(el('h4', null, 'Room mood'));
    var moodsRow = el('div', 'palm-row');
    moodsRow.appendChild(palmItem('Clear', function () { settings.mood = null; save('settings', settings); applyMood(); }, !settings.mood));
    Object.keys(moods).forEach(function (k) {
      moodsRow.appendChild(palmItem(moods[k].name, function () { settings.mood = k; save('settings', settings); applyMood(); }, settings.mood === k));
    });
    menu.appendChild(moodsRow);

    menu.appendChild(el('h4', null, 'Theme'));
    var themeRow = el('div', 'palm-row');
    Object.keys(themes).forEach(function (k) {
      themeRow.appendChild(palmItem(themes[k].name, function () { settings.theme = k; save('settings', settings); applyLauncherTheme(); broadcastAll('theme', themePayload()); }, settings.theme === k));
    });
    menu.appendChild(themeRow);

    var actions = [];
    plugins.forEach(function (p) {
      ((p.manifest && p.manifest.contributes && p.manifest.contributes.palmActions) || []).forEach(function (a) { actions.push({ p: p, a: a }); });
    });
    if (actions.length) {
      menu.appendChild(el('h4', null, 'Plugins'));
      var pr = el('div', 'palm-row');
      actions.forEach(function (x) {
        pr.appendChild(palmItem(x.a.label, function () {
          if (x.a.opens) { openPlugin(x.p, 'panel', x.a.opens); return; }
          var bg = backgroundFor(x.p);
          var fire = function () { sendEvent(bg, 'command', { id: x.a.command, args: null }); };
          if (bg.loaded) fire(); else bg.queue.push(fire);
        }));
      });
      menu.appendChild(pr);
    }

    menu.appendChild(el('h4', null, 'This room'));
    var rr = el('div', 'palm-row');
    rr.appendChild(palmItem('🧹 Clear layout', function () { Array.from(windows.keys()).forEach(closeWindow); openHome(); }));
    rr.appendChild(palmItem('🔄 Reset storage', resetEverything));
    menu.appendChild(rr);
    menu.classList.remove('hidden');
  }
  function closePalm() { $('palm-menu').classList.add('hidden'); }
  function togglePalm() { if ($('palm-menu').classList.contains('hidden')) openPalm(); else closePalm(); }
  function gather() {
    var i = 0, n = windows.size;
    windows.forEach(function (w) {
      var B = M.basis(cam.yaw + (i - (n - 1) / 2) * 0.45, 0);
      w.q = M.clampToRoom(V(cam.pos.x + B.f.x * 1.3, cam.pos.y - 0.05, cam.pos.z + B.f.z * 1.3), room, 0.2);
      w.ry = M.faceYaw(w.q, cam.pos); placeWin(w); i++;
    });
    saveLayout(); render();
  }
  function resetEverything() {
    ask('Delete the saved layouts, settings and plugin data of the preview?').then(function (yes) {
      if (!yes) return;
      Object.keys(localStorage).filter(function (k) { return k.indexOf(KEY) === 0; }).forEach(function (k) { localStorage.removeItem(k); });
      location.reload();
    });
  }
  $('palm-button').onclick = togglePalm;

  // ---------------------------------------------------------------- looking and walking
  var look = null, keys = {};
  viewport.addEventListener('pointerdown', function (ev) {
    if (ev.target.closest('.win')) return;
    closePalm();
    look = { x: ev.clientX, y: ev.clientY, yaw: cam.yaw, pitch: cam.pitch };
    viewport.setPointerCapture(ev.pointerId);
    document.body.classList.add('looking');
  });
  viewport.addEventListener('pointermove', function (ev) {
    if (!look) return;
    var k = (FOV * Math.PI / 180) / viewport.clientWidth;
    cam.yaw = look.yaw + (ev.clientX - look.x) * k;
    cam.pitch = M.clamp(look.pitch + (ev.clientY - look.y) * k, -1.3, 1.3);
    render();
  });
  viewport.addEventListener('pointerup', function () { look = null; document.body.classList.remove('looking'); saveCam(); });
  function typing() { var a = document.activeElement; return a && (a.tagName === 'INPUT' || a.tagName === 'TEXTAREA' || a.tagName === 'IFRAME' || a.isContentEditable); }
  window.addEventListener('keydown', function (ev) {
    if (ev.key === 'Escape') { if (cinema) exitCinema(); closePalm(); return; }
    if (typing()) return;
    if (ev.key === 'Tab') { ev.preventDefault(); togglePalm(); return; }
    if (ev.key === 'h' || ev.key === 'H') { openHome(); return; }
    keys[ev.key.toLowerCase()] = true;
  });
  window.addEventListener('keyup', function (ev) { keys[ev.key.toLowerCase()] = false; if (/^[wasd]$|arrow/.test(ev.key.toLowerCase())) saveCam(); });
  window.addEventListener('blur', function () { keys = {}; });
  var last = performance.now();
  (function walk(now) {
    var dt = Math.min(0.05, (now - last) / 1000); last = now;
    var fwd = (keys.w || keys.arrowup ? 1 : 0) - (keys.s || keys.arrowdown ? 1 : 0);
    var side = (keys.d || keys.arrowright ? 1 : 0) - (keys.a || keys.arrowleft ? 1 : 0);
    if ((fwd || side) && !typing()) {
      var B = M.basis(cam.yaw, 0);
      var step = M.add(M.scale(B.f, fwd * WALK * dt), M.scale(B.r, side * WALK * dt));
      var p = M.clampToRoom(M.add(cam.pos, step), room, 0.3); p.y = EYE;
      cam.pos = p; render();
    }
    requestAnimationFrame(walk);
  })(last);
  function saveCam() { save('camera:' + settings.room, { pos: cam.pos, yaw: cam.yaw, pitch: cam.pitch }); }

  // ---------------------------------------------------------------- rooms
  function fillRoomSelect() {
    var sel = $('room-select'); sel.innerHTML = '';
    Object.keys(ROOMS).forEach(function (k) { var o = el('option', null, ROOMS[k].name); o.value = k; sel.appendChild(o); });
    sel.value = settings.room;
    sel.onchange = function () { switchRoom(sel.value); sel.blur(); };
  }
  function switchRoom(k) {
    exitCinema();
    Array.from(windows.values()).forEach(function (w) { if (w.frame) frames.delete(w.frame.contentWindow); w.el.remove(); });
    windows.clear();
    settings.room = k; room = ROOMS[k]; save('settings', settings);
    enterRoom();
    toast('Welcome to the ' + room.name.toLowerCase() + '. Each room keeps its own layout.');
  }
  function enterRoom() {
    var c = load('camera:' + settings.room, null);
    cam.pos = c ? V(c.pos.x, EYE, c.pos.z) : V((room.minX + room.maxX) / 2, EYE, Math.min(0, room.maxZ - 1.2));
    cam.yaw = c ? c.yaw : 0; cam.pitch = c ? c.pitch : -0.05;
    buildRoom();
    var layout = load('layout:' + settings.room, null);
    if (!layout || !layout.length) { openHome(); render(); return; }
    layout.forEach(function (s) {
      var base = { title: s.title, q: s.q, ry: s.ry, w: s.w, h: s.h };
      if (s.type === 'home') openWindow(Object.assign(base, { type: 'home' }));
      else if (s.type === 'web') openWindow(Object.assign(base, { type: 'web', url: s.url }));
      else if (s.type === 'plugin' && pluginsById[s.plugin]) {
        var p = pluginsById[s.plugin], c = contribution(p, s.kind, s.cid);
        if (c) openWindow(Object.assign(base, { type: 'plugin', plugin: p, kind: s.kind, cid: s.cid, transparent: !!c.transparent, instanceId: s.instanceId, launchData: s.launchData }));
      }
    });
    render();
  }

  // ---------------------------------------------------------------- plugins
  function loadPlugins() {
    return fetch('/api/plugins').then(function (r) { return r.json(); }).then(function (list) {
      plugins = list.filter(function (p) { return p.manifest; });
      list.forEach(function (p) {
        if (p.errors && p.errors.length) { console.warn('[preview] plugin problems in ' + p.host + ':', p.errors); toast('Plugin "' + p.host + '" has problems: ' + p.errors[0]); }
      });
      pluginsById = {}; themes = Object.assign({}, DEFAULT_THEMES); moods = {};
      plugins.forEach(function (p) {
        pluginsById[p.manifest.id] = p;
        var c = p.manifest.contributes || {};
        (c.themes || []).forEach(function (t) { themes[p.manifest.id + ':' + t.id] = { id: p.manifest.id + ':' + t.id, name: t.name, mode: t.mode || 'dark', tokens: t.tokens }; });
        (c.environments || []).forEach(function (e) { moods[p.manifest.id + ':' + e.id] = e; });
      });
      // Keep the same objects for open windows when plugins reload.
      windows.forEach(function (w) { if (w.plugin && pluginsById[w.plugin.manifest.id]) w.plugin = pluginsById[w.plugin.manifest.id]; });
      applyLauncherTheme();
      applyMood();
    });
  }

  // ---------------------------------------------------------------- start
  window.addEventListener('resize', resize);
  fillRoomSelect();
  loadPlugins().catch(function (e) { toast('Could not load plugins: ' + e.message); }).then(function () {
    resize();
    enterRoom();
  });
  // Live reload of plugin windows when their files change.
  try {
    var es = new EventSource('/api/events');
    es.onmessage = function () {
      loadPlugins().then(function () {
        windows.forEach(function (w) { if (w.frame) { w.loaded = false; frames.delete(w.frame.contentWindow); w.frame.src = w.frame.src; setTimeout(function () { frames.set(w.frame.contentWindow, w); }, 0); } });
        refreshHomes();
      });
    };
  } catch (e) { /* no live reload */ }
})();
