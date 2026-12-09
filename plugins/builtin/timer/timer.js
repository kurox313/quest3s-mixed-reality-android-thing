// SPDX-License-Identifier: GPL-3.0-or-later
// The launcher's alarm (spatial.alarms) does the ringing, so the timer works
// even while this page sleeps. The page only draws the countdown.
const PRESETS = [1, 5, 10, 25];
const CIRC = 276.46;
const $ = (id) => document.getElementById(id);

(async () => {
  const info = await spatial.ready();
  const key = 'timer:' + info.instanceId;
  const alarmId = info.instanceId;
  // state: { duration: ms, endsAt: ms|null, remaining: ms (when paused) }
  let s = await spatial.storage.get(key, { duration: 5 * 60000, endsAt: null, remaining: 5 * 60000 });
  let frame = null;
  let rang = false;

  const save = () => spatial.storage.set(key, s);
  const left = () => (s.endsAt ? Math.max(0, s.endsAt - Date.now()) : s.remaining);
  const fmt = (ms) => {
    const t = Math.ceil(ms / 1000); const h = Math.floor(t / 3600); const m = Math.floor((t % 3600) / 60); const sec = t % 60;
    return h ? `${h}:${String(m).padStart(2, '0')}:${String(sec).padStart(2, '0')}` : `${m}:${String(sec).padStart(2, '0')}`;
  };

  function chime() {
    try {
      const ctx = new AudioContext();
      [0, 0.35, 0.7].forEach((t) => {
        const o = ctx.createOscillator(); const g = ctx.createGain();
        o.frequency.value = 880; o.connect(g); g.connect(ctx.destination);
        g.gain.setValueAtTime(0.0001, ctx.currentTime + t);
        g.gain.exponentialRampToValueAtTime(0.3, ctx.currentTime + t + 0.02);
        g.gain.exponentialRampToValueAtTime(0.0001, ctx.currentTime + t + 0.3);
        o.start(ctx.currentTime + t); o.stop(ctx.currentTime + t + 0.32);
      });
    } catch { /* audio is a bonus; the launcher notification already fired */ }
  }

  function draw() {
    const ms = left();
    $('readout').textContent = fmt(ms);
    $('arc').setAttribute('stroke-dashoffset', String(CIRC * (1 - ms / Math.max(1, s.duration))));
    const done = s.endsAt !== null && ms === 0;
    $('start').textContent = done ? 'Dismiss' : s.endsAt ? 'Pause' : ms < s.duration && ms > 0 ? 'Resume' : 'Start';
    $('root').classList.toggle('done', done);
    if (done && !rang) { rang = true; chime(); }
  }
  function loop() { draw(); frame = s.endsAt ? setTimeout(loop, 250) : null; }
  function kick() { clearTimeout(frame); loop(); }

  async function setDuration(ms) {
    if (s.endsAt) return;
    s.duration = Math.min(Math.max(ms, 60000), 24 * 3600000); s.remaining = s.duration; rang = false;
    kick(); await save();
  }
  async function start() {
    if (s.remaining <= 0) s.remaining = s.duration;
    s.endsAt = Date.now() + s.remaining; rang = false;
    await spatial.alarms.set(alarmId, s.endsAt, { title: 'Timer done', body: `${fmt(s.duration)} timer finished` });
    kick(); await save();
  }
  async function pause() {
    s.remaining = left(); s.endsAt = null;
    await spatial.alarms.cancel(alarmId);
    kick(); await save();
  }
  async function reset() {
    s.endsAt = null; s.remaining = s.duration; rang = false;
    await spatial.alarms.cancel(alarmId);
    kick(); await save();
  }

  for (const m of PRESETS) {
    const b = document.createElement('button'); b.className = 'sp-button'; b.textContent = `${m}m`;
    b.onclick = () => setDuration(m * 60000);
    $('presets').appendChild(b);
  }
  $('start').onclick = () => (s.endsAt ? (left() === 0 ? reset() : pause()) : start());
  $('reset').onclick = reset;
  $('plus').onclick = () => setDuration(s.duration + 60000);
  $('minus').onclick = () => setDuration(s.duration - 60000);
  spatial.on('visibility', ({ visible }) => { if (visible) kick(); else { clearTimeout(frame); frame = null; } });
  spatial.on('alarm', ({ id }) => { if (id === alarmId) kick(); });

  // If the timer finished while the widget was closed, don't chime again on open.
  if (s.endsAt && left() === 0) rang = true;
  kick();
})();
