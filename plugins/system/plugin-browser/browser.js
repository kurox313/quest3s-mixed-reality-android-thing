// Plugin browser. Uses the privileged plugins.* bridge methods listed in
// docs/plugins/architecture.md. SPDX-License-Identifier: GPL-3.0-or-later
(function () {
  'use strict';
  var $ = function (id) { return document.getElementById(id); };
  var state = { tab: 'discover', installed: [], catalog: null, appearance: null, settings: {}, filter: '' };
  var KIND_LABEL = { widgets: 'Widgets', panels: 'Panels', themes: 'Themes', environments: 'Room moods', palmActions: 'Palm menu' };

  function el(tag, cls, text) {
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text !== undefined) e.textContent = text;
    return e;
  }
  function button(label, cls, onClick) {
    var b = el('button', 'sp-button' + (cls ? ' ' + cls : ''), label);
    b.onclick = function () {
      b.disabled = true;
      Promise.resolve(onClick()).catch(showError).then(function () { b.disabled = false; });
    };
    return b;
  }
  function icon(src) {
    var i = el('img', 'icon'); i.alt = '';
    if (src && /^data:image\//.test(src)) i.src = src;
    return i;
  }
  function matches(p) {
    if (!state.filter) return true;
    var hay = (p.name + ' ' + (p.description || '') + ' ' + (p.author || '') + ' ' + (p.tags || []).join(' ')).toLowerCase();
    return hay.indexOf(state.filter) >= 0;
  }
  function showError(e) {
    openSheet({ title: 'Something went wrong', sub: '', body: [el('p', null, (e && e.message) || String(e))], ok: null });
  }

  // ---- tabs ----
  function selectTab(name) {
    state.tab = name;
    document.querySelectorAll('.tab').forEach(function (t) { t.setAttribute('aria-selected', String(t.dataset.tab === name)); });
    document.querySelectorAll('.page').forEach(function (p) { p.hidden = p.id !== name; });
    $('filter').hidden = name === 'look' || name === 'developer';
    if (name === 'discover' && !state.catalog) loadCatalog(false);
  }

  // ---- discover ----
  function loadCatalog(refresh) {
    $('discover-status').textContent = 'Loading the community list…';
    return spatial.call('plugins.catalog', { refresh: !!refresh }).then(function (c) {
      state.catalog = c; renderCatalog();
    }).catch(function (e) {
      $('discover-status').textContent = 'Could not load the community list: ' + e.message;
    });
  }
  function renderCatalog() {
    var c = state.catalog; var box = $('catalog'); box.textContent = '';
    if (!c) return;
    var status = c.error ? 'Showing the list saved ' + new Date(c.fetchedAt).toLocaleString() + ' (offline: ' + c.error + ')' :
      c.plugins.length + ' community plugins';
    $('discover-status').textContent = status;
    c.plugins.filter(matches).forEach(function (p) {
      var card = el('div', 'sp-card item');
      card.appendChild(icon(p.iconDataUrl));
      var body = el('div', 'sp-grow');
      body.appendChild(el('div', 'name', p.name));
      body.appendChild(el('div', 'sp-muted', 'by ' + p.author + ' · v' + p.version));
      body.appendChild(el('div', 'desc', p.description || ''));
      var chips = el('div', 'chips');
      (p.kinds || []).forEach(function (k) { chips.appendChild(el('span', 'sp-chip', KIND_LABEL[k] || k)); });
      body.appendChild(chips);
      var buttons = el('div', 'buttons');
      if (!p.compatible) buttons.appendChild(el('span', 'warn', 'Needs a newer launcher (' + p.minHostVersion + ')'));
      else if (!p.installedVersion) buttons.appendChild(button('Get', 'sp-primary', function () { return startInstall({ catalogId: p.id }); }));
      else if (p.updateAvailable) buttons.appendChild(button('Update to ' + p.version, 'sp-primary', function () { return startInstall({ catalogId: p.id }); }));
      else buttons.appendChild(el('span', 'sp-muted', 'Installed'));
      if (p.source) buttons.appendChild(button('Source', '', function () { return spatial.openUrl(p.source); }));
      body.appendChild(buttons);
      card.appendChild(body);
      box.appendChild(card);
    });
  }

  // ---- install flow: prepare (download + check) -> consent -> commit ----
  function startInstall(source) {
    openSheet({ title: 'Downloading…', sub: '', body: [el('p', 'sp-muted', 'Checking the package.')], ok: null });
    return spatial.call('plugins.prepare', source).then(function (prep) {
      var body = [];
      body.push(el('p', null, prep.plugin.description || ''));
      if (prep.warnings && prep.warnings.length) prep.warnings.forEach(function (w) { body.push(el('p', 'warn', w)); });
      if (prep.permissions.length) {
        body.push(el('h2', null, prep.installedVersion ? 'This update can:' : 'This plugin can:'));
        prep.permissions.forEach(function (perm) {
          var d = window.describePermission(perm);
          var row = el('div', 'perm' + (prep.newPermissions.indexOf(perm) >= 0 && prep.installedVersion ? ' new' : ''));
          row.appendChild(el('div', 'glyph', d.glyph));
          var t = el('div'); t.appendChild(el('div', 'what', d.what)); t.appendChild(el('div', 'why', d.why));
          row.appendChild(t); body.push(row);
        });
      } else body.push(el('p', 'sp-muted', 'It needs no special permissions.'));
      if (prep.optionalPermissions && prep.optionalPermissions.length) {
        body.push(el('p', 'sp-muted', 'It may also ask, later, to: ' + prep.optionalPermissions.map(function (o) { return window.describePermission(o).what.toLowerCase(); }).join(', ') + '.'));
      }
      openSheet({
        title: prep.plugin.name, sub: 'by ' + prep.plugin.author + ' · v' + prep.plugin.version, iconSrc: prep.plugin.iconDataUrl, body: body,
        ok: prep.installedVersion ? 'Update' : 'Install',
        onOk: function () { return spatial.call('plugins.commit', { token: prep.token, accept: prep.permissions }).then(function () { closeSheet(); return refreshAll(); }); },
        onCancel: function () { return spatial.call('plugins.discard', { token: prep.token }); }
      });
    }).catch(showError);
  }

  // ---- installed ----
  function renderInstalled() {
    var box = $('installed-list'); box.textContent = '';
    state.installed.filter(matches).forEach(function (p) {
      var card = el('div', 'sp-card item');
      card.appendChild(icon(p.iconDataUrl));
      var body = el('div', 'sp-grow');
      body.appendChild(el('div', 'name', p.name + (p.enabled ? '' : ' (off)')));
      body.appendChild(el('div', 'sp-muted', (p.builtin ? 'Built in' : 'by ' + p.author) + ' · v' + p.version));
      if (p.problem) body.appendChild(el('div', 'warn', p.problem));
      body.appendChild(el('div', 'desc', p.description || ''));
      var buttons = el('div', 'buttons');
      if (p.enabled) (p.widgets || []).forEach(function (w) {
        buttons.appendChild(button('Add ' + w.name, 'sp-primary', function () { return spatial.call('plugins.addWidget', { id: p.id, widget: w.id }); }));
      });
      if (p.enabled) (p.panels || []).forEach(function (w) {
        buttons.appendChild(button('Open ' + w.name, '', function () { return spatial.call('plugins.openPanel', { id: p.id, panel: w.id }); }));
      });
      if (p.id !== 'launcher.plugins') {
        buttons.appendChild(button(p.enabled ? 'Turn off' : 'Turn on', '', function () { return spatial.call('plugins.setEnabled', { id: p.id, enabled: !p.enabled }).then(refreshInstalled); }));
      }
      if (p.required.length || p.optional.length) buttons.appendChild(button('Permissions', '', function () { return showPermissions(p); }));
      if (!p.problem) buttons.appendChild(button('Clear data', '', function () {
        return confirmSheet('Clear ' + p.name + '’s data?', 'Its notes, settings and saved state are deleted.', 'Clear', function () { return spatial.call('plugins.clearData', { id: p.id }); });
      }));
      if (!p.builtin) buttons.appendChild(button('Uninstall', 'sp-danger', function () {
        return confirmSheet('Uninstall ' + p.name + '?', 'Its widgets are removed from your room and its data is deleted.', 'Uninstall', function () { return spatial.call('plugins.uninstall', { id: p.id }).then(refreshAll); });
      }));
      body.appendChild(buttons);
      card.appendChild(body);
      box.appendChild(card);
    });
  }
  function showPermissions(p) {
    var body = [];
    p.required.concat(p.optional).forEach(function (perm) {
      var d = window.describePermission(perm);
      var row = el('label', 'perm');
      var cb = el('input'); cb.type = 'checkbox'; cb.checked = p.granted.indexOf(perm) >= 0; cb.style.width = cb.style.height = '32px';
      cb.onchange = function () { spatial.call('plugins.setPermission', { id: p.id, permission: perm, granted: cb.checked }).then(refreshInstalled).catch(showError); };
      row.appendChild(cb);
      var t = el('div'); t.appendChild(el('div', 'what', d.what)); t.appendChild(el('div', 'why', d.why + (p.required.indexOf(perm) >= 0 ? ' Turning this off may break parts of the plugin.' : '')));
      row.appendChild(t); body.push(row);
    });
    openSheet({ title: p.name, sub: 'Permissions', iconSrc: p.iconDataUrl, body: body, ok: 'Done', onOk: closeSheet, hideCancel: true });
  }

  // ---- look ----
  function renderLook() {
    var a = state.appearance; if (!a) return;
    var themes = $('themes'); themes.textContent = '';
    a.themes.forEach(function (t) {
      var b = el('button', 'swatch');
      b.setAttribute('aria-pressed', String(t.key === a.theme));
      b.style.background = t.tokens.background; b.style.color = t.tokens.text;
      b.appendChild(el('div', null, t.name));
      var dots = el('div', 'dots');
      ['accent', 'surfaceStrong', 'text'].forEach(function (k) { var s = el('span'); s.style.background = t.tokens[k]; dots.appendChild(s); });
      b.appendChild(dots);
      b.onclick = function () { spatial.call('plugins.setTheme', { key: t.key }).then(refreshLook).catch(showError); };
      themes.appendChild(b);
    });
    var envs = $('environments'); envs.textContent = '';
    [{ key: null, name: 'Your room', tint: null }].concat(a.environments).forEach(function (e) {
      var b = el('button', 'swatch');
      b.setAttribute('aria-pressed', String(e.key === a.environment));
      b.style.background = e.tint ? '#' + e.tint.slice(1, 7) : 'var(--sp-surface)';
      b.style.color = '#fff';
      b.appendChild(el('div', null, e.name));
      b.onclick = function () { spatial.call('plugins.setEnvironment', { key: e.key }).then(refreshLook).catch(showError); };
      envs.appendChild(b);
    });
  }

  // ---- sheet (dialog) ----
  var sheetHandlers = {};
  function openSheet(o) {
    $('sheet-title').textContent = o.title; $('sheet-sub').textContent = o.sub || '';
    var ic = $('sheet-icon'); ic.hidden = !o.iconSrc; if (o.iconSrc) ic.src = o.iconSrc;
    var body = $('sheet-body'); body.textContent = ''; o.body.forEach(function (n) { body.appendChild(n); });
    $('sheet-ok').hidden = !o.ok; $('sheet-ok').textContent = o.ok || '';
    $('sheet-cancel').hidden = !!o.hideCancel; $('sheet-cancel').textContent = o.ok ? 'Cancel' : 'Close';
    sheetHandlers = { ok: o.onOk, cancel: o.onCancel };
    $('sheet').hidden = false;
  }
  function closeSheet() { $('sheet').hidden = true; sheetHandlers = {}; }
  function confirmSheet(title, text, ok, action) {
    openSheet({ title: title, body: [el('p', null, text)], ok: ok, onOk: function () { return Promise.resolve(action()).then(closeSheet); } });
  }
  $('sheet-ok').onclick = function () {
    var b = this; b.disabled = true;
    Promise.resolve(sheetHandlers.ok ? sheetHandlers.ok() : closeSheet()).catch(showError).then(function () { b.disabled = false; });
  };
  $('sheet-cancel').onclick = function () { var c = sheetHandlers.cancel; closeSheet(); if (c) Promise.resolve(c()).catch(function () {}); };

  // ---- data ----
  function refreshInstalled() { return spatial.call('plugins.installed').then(function (r) { state.installed = r.plugins; renderInstalled(); }); }
  function refreshLook() { return spatial.call('plugins.appearance').then(function (a) { state.appearance = a; renderLook(); }); }
  function refreshSettings() {
    return spatial.call('plugins.settings').then(function (s) {
      state.settings = s; $('tab-dev').hidden = !s.developerMode; $('dev-mode').checked = !!s.developerMode;
    });
  }
  function refreshAll() {
    return Promise.all([refreshInstalled(), refreshLook(), refreshSettings(), state.catalog ? loadCatalog(false) : null]);
  }

  spatial.ready().then(function () {
    document.querySelectorAll('.tab').forEach(function (t) { t.onclick = function () { selectTab(t.dataset.tab); }; });
    $('filter').oninput = function () { state.filter = this.value.trim().toLowerCase(); renderCatalog(); renderInstalled(); };
    $('url-form').onsubmit = function (e) { e.preventDefault(); var u = $('url').value.trim(); if (u) startInstall({ url: u }); };
    $('dev-mode').onchange = function () { spatial.call('plugins.setSettings', { developerMode: this.checked }).then(refreshSettings).catch(showError); };
    spatial.on('plugins', function () { refreshAll().catch(function () {}); });
    selectTab('discover');
    return refreshAll();
  }).catch(showError);
})();
