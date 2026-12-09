// SPDX-License-Identifier: GPL-3.0-or-later
const COLORS = { yellow: ['#ffd966', '#3a3214'], pink: ['#ffb3c7', '#4a1426'], blue: ['#b3d9ff', '#13314d'], green: ['#bdf0b0', '#1d4016'], dark: ['#2b2b33', '#f2f2f5'] };

(async () => {
  const info = await spatial.ready();
  const key = 'note:' + info.instanceId;
  const text = document.getElementById('text');
  const saved = document.getElementById('saved');
  let note = await spatial.storage.get(key, { text: '', color: 'yellow' });

  function paint() {
    const [paper, ink] = COLORS[note.color] || COLORS.yellow;
    document.body.style.setProperty('--paper', paper);
    document.body.style.setProperty('--ink', ink);
    document.querySelectorAll('.swatch').forEach((b) => b.setAttribute('aria-pressed', String(b.dataset.color === note.color)));
  }
  async function save() {
    await spatial.storage.set(key, note);
    saved.textContent = 'Saved';
    setTimeout(() => { saved.textContent = ''; }, 1200);
  }

  const swatches = document.getElementById('swatches');
  for (const name of Object.keys(COLORS)) {
    const b = document.createElement('button');
    b.className = 'swatch'; b.dataset.color = name; b.title = name; b.style.background = COLORS[name][0];
    b.onclick = () => { note.color = name; paint(); save(); };
    swatches.appendChild(b);
  }

  text.value = note.text;
  paint();

  // Save shortly after typing stops, and always when the note is hidden,
  // so nothing is lost if the headset goes to sleep.
  let pending = null;
  text.addEventListener('input', () => {
    note.text = text.value;
    clearTimeout(pending);
    pending = setTimeout(save, 600);
  });
  spatial.on('visibility', ({ visible }) => { if (!visible && pending) { clearTimeout(pending); pending = null; save(); } });

  document.getElementById('copy').onclick = async () => {
    if (!(await spatial.permissions.has('clipboard.write')) && !(await spatial.permissions.request('clipboard.write'))) return;
    await spatial.clipboard.writeText(text.value);
    saved.textContent = 'Copied';
  };
})();
