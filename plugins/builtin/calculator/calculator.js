// SPDX-License-Identifier: GPL-3.0-or-later
const KEYS = ['C', '( )', '%', '÷', '7', '8', '9', '×', '4', '5', '6', '-', '1', '2', '3', '+', '⌫', '0', '.', '='];
const $ = (id) => document.getElementById(id);

(async () => {
  const info = await spatial.ready();
  const locale = info.locale;
  const histKey = 'history:' + info.instanceId;
  let expr = '';
  let justEvaluated = false;
  let history = await spatial.storage.get(histKey, []);

  function preview() {
    $('expr').textContent = expr;
    $('out').classList.remove('error');
    try { $('out').textContent = expr ? CalcEngine.format(CalcEngine.evaluate(expr), locale) : '0'; } catch { /* incomplete: keep last */ }
  }
  function renderHistory() {
    const h = $('hist'); h.textContent = '';
    for (const item of history.slice(-3)) {
      const d = document.createElement('div'); d.textContent = `${item.expr} = ${item.result}`;
      d.onclick = () => { expr = String(item.value); justEvaluated = true; preview(); };
      h.appendChild(d);
    }
  }
  async function equals() {
    if (!expr) return;
    try {
      const value = CalcEngine.evaluate(expr);
      const result = CalcEngine.format(value, locale);
      history = [...history, { expr, result, value }].slice(-20);
      await spatial.storage.set(histKey, history);
      renderHistory();
      $('expr').textContent = expr + ' =';
      $('out').textContent = result;
      expr = String(Number.parseFloat(value.toPrecision(12)));
      justEvaluated = true;
    } catch (e) {
      $('out').textContent = e.message; $('out').classList.add('error');
    }
  }
  function press(k) {
    if (k === '=') return equals();
    if (k === 'C') { expr = ''; justEvaluated = false; return preview(); }
    if (k === '⌫') { expr = expr.slice(0, -1); justEvaluated = false; return preview(); }
    if (k === '( )') {
      const open = (expr.match(/\(/g) || []).length - (expr.match(/\)/g) || []).length;
      k = open > 0 && /[0-9)%]$/.test(expr) ? ')' : '(';
    }
    // Typing a digit right after "=" starts over; an operator continues from the result.
    if (justEvaluated && /[0-9.(]/.test(k)) expr = '';
    justEvaluated = false;
    if (/[+\-×÷]/.test(k) && /[+×÷]$/.test(expr)) expr = expr.slice(0, -1);
    if (expr.length < 120) expr += k;
    preview();
  }

  for (const k of KEYS) {
    const b = document.createElement('button');
    b.className = 'sp-button' + (/[÷×+\-=]/.test(k) && k.length === 1 ? ' op' : /^(C|\( \)|%|⌫)$/.test(k) ? ' fn' : '');
    b.textContent = k;
    b.onclick = () => press(k);
    $('keys').appendChild(b);
  }
  // Physical / Bluetooth keyboards work too.
  document.addEventListener('keydown', (e) => {
    const map = { '*': '×', '/': '÷', Enter: '=', Backspace: '⌫', Escape: 'C', Delete: 'C' };
    const k = map[e.key] || e.key;
    if (/^[0-9.+\-×÷%()=⌫C]$/.test(k)) { e.preventDefault(); press(k); }
  });
  renderHistory();
  preview();
})();
