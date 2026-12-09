// SPDX-License-Identifier: GPL-3.0-or-later
(async () => {
  const info = await spatial.ready();
  const key = 'style:' + info.instanceId;
  let style = await spatial.storage.get(key, 'analog');

  const ticks = document.getElementById('ticks');
  for (let i = 0; i < 60; i++) {
    const major = i % 5 === 0;
    const l = document.createElementNS('http://www.w3.org/2000/svg', 'line');
    l.setAttribute('x1', 50); l.setAttribute('x2', 50);
    l.setAttribute('y1', major ? 6 : 7); l.setAttribute('y2', major ? 12 : 9.5);
    l.setAttribute('class', major ? 'tick major' : 'tick');
    l.setAttribute('transform', `rotate(${i * 6} 50 50)`);
    ticks.appendChild(l);
  }
  const hand = (id, deg) => document.getElementById(id).setAttribute('transform', `rotate(${deg} 50 50)`);
  const fmtTime = new Intl.DateTimeFormat(info.locale, { hour: 'numeric', minute: '2-digit' });
  const fmtDate = new Intl.DateTimeFormat(info.locale, { weekday: 'long', month: 'short', day: 'numeric' });

  function apply() { document.body.classList.toggle('digital', style === 'digital'); }
  function tick() {
    const now = new Date();
    const s = now.getSeconds() + now.getMilliseconds() / 1000;
    const m = now.getMinutes() + s / 60;
    const h = (now.getHours() % 12) + m / 60;
    hand('s', s * 6); hand('m', m * 6); hand('h', h * 30);
    document.getElementById('dtime').textContent = fmtTime.format(now);
    document.getElementById('ddate').textContent = fmtDate.format(now);
  }

  // Redraw once a second, only while visible: an unseen clock costs nothing.
  let timer = null;
  function start() { if (!timer) { tick(); timer = setInterval(tick, 1000); } }
  function stop() { clearInterval(timer); timer = null; }
  spatial.on('visibility', ({ visible }) => (visible ? start() : stop()));

  document.body.addEventListener('click', async () => {
    style = style === 'analog' ? 'digital' : 'analog';
    apply();
    await spatial.storage.set(key, style);
  });
  apply();
  start();
})();
