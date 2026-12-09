// SPDX-License-Identifier: GPL-3.0-or-later
const $ = (id) => document.getElementById(id);
let state = { available: false, playing: false };
let stateAt = Date.now();
let ticker = null;

function render() {
  const has = state.available && !!(state.title || state.app);
  $('meta').hidden = !has;
  $('empty').hidden = has;
  // Some launchers only know whether something plays, not what it is.
  $('empty').textContent = !state.available ? 'Media controls are not available on this device.'
    : state.playing ? 'Playing' : 'Controls whatever app is playing';
  for (const id of ['prev', 'play', 'next']) $(id).disabled = !state.available;
  $('play').textContent = state.playing ? '⏸' : '▶';
  $('title').textContent = state.title || state.app || '';
  $('artist').textContent = [state.artist, state.title ? state.app : null].filter(Boolean).join(' · ');
  $('bar').hidden = !state.durationMs;
  if (state.durationMs) {
    const pos = (state.positionMs || 0) + (state.playing ? Date.now() - stateAt : 0);
    $('fill').style.width = `${Math.min(100, (pos / state.durationMs) * 100)}%`;
  }
}
function update(s) { state = s || { available: false, playing: false }; stateAt = Date.now(); render(); }

(async () => {
  await spatial.ready();
  try { update(await spatial.media.state()); } catch { update(null); }
  spatial.on('media', update);
  const refresh = () => spatial.media.state().then(update).catch(() => {});
  const after = (p) => p.then(() => setTimeout(refresh, 400));
  $('play').onclick = () => after(spatial.media.toggle());
  $('next').onclick = () => after(spatial.media.next());
  $('prev').onclick = () => after(spatial.media.previous());
  // Redraw the progress bar every second and ask for fresh state every few seconds, only while visible.
  let n = 0;
  const start = () => { if (!ticker) ticker = setInterval(() => { render(); if (++n % 3 === 0) refresh(); }, 1000); };
  spatial.on('visibility', ({ visible }) => { if (visible) start(); else { clearInterval(ticker); ticker = null; } });
  start();
})();
