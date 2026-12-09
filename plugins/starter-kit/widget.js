// Widget script. `spatial` is the launcher API: see docs/plugins/api.md.
const countEl = document.getElementById('count');
const labelEl = document.getElementById('label');
let count = 0;

async function load() {
  // Always wait for ready() first: it applies the user's theme and tells you
  // which widget instance you are (handy if someone places two counters).
  const info = await spatial.ready();
  const key = 'count:' + info.instanceId;
  count = await spatial.storage.get(key, 0);
  labelEl.textContent = await spatial.storage.get('label', 'taps');
  render();

  async function change(by) {
    count += by;
    render();
    await spatial.storage.set(key, count); // saved on the headset, survives restarts
  }
  document.getElementById('plus').onclick = () => change(1);
  document.getElementById('minus').onclick = () => change(-1);

  // The settings panel writes "label"; every open view of this plugin hears about it.
  spatial.on('storage', async ({ key: changed }) => {
    if (changed === 'label' || changed === null) labelEl.textContent = await spatial.storage.get('label', 'taps');
  });

  // Pause work while nobody can see the widget. This is what keeps battery use low.
  spatial.on('visibility', ({ visible }) => console.log('visible?', visible));
}

function render() { countEl.textContent = count; }

load().catch((e) => { labelEl.textContent = 'Error: ' + e.message; });
