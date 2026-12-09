// SPDX-License-Identifier: GPL-3.0-or-later
// Safe calculator engine: a small parser, never eval(). Works in the browser
// (window.CalcEngine) and in Node for tests (module.exports).
(function (root) {
  'use strict';
  const OPS = { '+': [1, (a, b) => a + b], '-': [1, (a, b) => a - b], '×': [2, (a, b) => a * b], '÷': [2, (a, b) => { if (b === 0) throw new Error('Can’t divide by zero'); return a / b; }] };

  function tokenize(expr) {
    const out = []; let i = 0;
    const s = expr.replace(/\*/g, '×').replace(/\//g, '÷').replace(/\s+/g, '');
    while (i < s.length) {
      const c = s[i];
      if (/[0-9.]/.test(c)) {
        let j = i; while (j < s.length && /[0-9.]/.test(s[j])) j++;
        const text = s.slice(i, j);
        if ((text.match(/\./g) || []).length > 1) throw new Error('Too many decimal points');
        out.push({ t: 'num', v: parseFloat(text === '.' ? '0' : text) }); i = j;
      } else if (c === '%') { out.push({ t: 'pct' }); i++; }
      else if (c in OPS) {
        const prev = out[out.length - 1];
        // A minus at the start or after another operator / "(" is a sign.
        if (c === '-' && (!prev || prev.t === 'op' || prev.t === 'lp')) out.push({ t: 'neg' });
        else out.push({ t: 'op', v: c });
        i++;
      } else if (c === '(') { out.push({ t: 'lp' }); i++; }
      else if (c === ')') { out.push({ t: 'rp' }); i++; }
      else throw new Error(`Unexpected “${c}”`);
    }
    return out;
  }

  // Recursive descent: expr := term (('+'|'-') term)* ; term := factor (('×'|'÷') factor)* ;
  // factor := '-' factor | primary '%'? ; primary := num | '(' expr ')'
  function evaluate(expr) {
    const toks = tokenize(expr); let p = 0;
    const peek = () => toks[p];
    function expression() {
      let v = term();
      while (peek() && peek().t === 'op' && OPS[peek().v][0] === 1) {
        const op = toks[p++].v; const rhsStart = p; let rhs = term();
        // 50 + 10% means 50 + 5, like a desk calculator.
        if (toks[p - 1] && toks[p - 1].t === 'pct' && p - rhsStart === 2) rhs = v * rhs;
        v = OPS[op][1](v, rhs);
      }
      return v;
    }
    function term() {
      let v = factor();
      while (peek() && peek().t === 'op' && OPS[peek().v][0] === 2) { const op = toks[p++].v; v = OPS[op][1](v, factor()); }
      return v;
    }
    function factor() {
      if (peek() && peek().t === 'neg') { p++; return -factor(); }
      let v = primary();
      if (peek() && peek().t === 'pct') { p++; v = v / 100; }
      return v;
    }
    function primary() {
      const tok = toks[p++];
      if (!tok) throw new Error('Incomplete');
      if (tok.t === 'num') return tok.v;
      if (tok.t === 'lp') { const v = expression(); if (!peek() || peek().t !== 'rp') throw new Error('Missing )'); p++; return v; }
      throw new Error('Incomplete');
    }
    if (!toks.length) return 0;
    const v = expression();
    if (p !== toks.length) throw new Error('Unexpected input');
    if (!Number.isFinite(v)) throw new Error('Too big');
    return v;
  }

  function format(v, locale) {
    // Hide floating point noise like 0.1 + 0.2 = 0.30000000000000004.
    const rounded = Number.parseFloat(v.toPrecision(12));
    if (Math.abs(rounded) >= 1e15 || (rounded !== 0 && Math.abs(rounded) < 1e-9)) return rounded.toExponential(6);
    return new Intl.NumberFormat(locale || 'en-US', { maximumFractionDigits: 10 }).format(rounded);
  }

  const api = { evaluate, format, tokenize };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.CalcEngine = api;
})(typeof window !== 'undefined' ? window : globalThis);
