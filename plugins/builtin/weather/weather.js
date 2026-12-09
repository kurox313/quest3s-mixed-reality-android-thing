// SPDX-License-Identifier: GPL-3.0-or-later
// Weather from Open-Meteo (https://open-meteo.com), free and keyless.
const CACHE_MS = 30 * 60 * 1000; // never ask more than once per half hour
const $ = (id) => document.getElementById(id);

// WMO weather codes -> [emoji, words]
const CODES = {
  0: ['☀️', 'Clear'], 1: ['🌤️', 'Mostly clear'], 2: ['⛅', 'Partly cloudy'], 3: ['☁️', 'Cloudy'],
  45: ['🌫️', 'Fog'], 48: ['🌫️', 'Freezing fog'], 51: ['🌦️', 'Light drizzle'], 53: ['🌦️', 'Drizzle'], 55: ['🌧️', 'Heavy drizzle'],
  56: ['🌧️', 'Freezing drizzle'], 57: ['🌧️', 'Freezing drizzle'], 61: ['🌦️', 'Light rain'], 63: ['🌧️', 'Rain'], 65: ['🌧️', 'Heavy rain'],
  66: ['🌧️', 'Freezing rain'], 67: ['🌧️', 'Freezing rain'], 71: ['🌨️', 'Light snow'], 73: ['🌨️', 'Snow'], 75: ['❄️', 'Heavy snow'],
  77: ['🌨️', 'Snow grains'], 80: ['🌦️', 'Showers'], 81: ['🌧️', 'Showers'], 82: ['⛈️', 'Violent showers'], 85: ['🌨️', 'Snow showers'],
  86: ['❄️', 'Snow showers'], 95: ['⛈️', 'Thunderstorm'], 96: ['⛈️', 'Thunderstorm, hail'], 99: ['⛈️', 'Thunderstorm, hail'],
};
const describe = (code, isDay = 1) => {
  const c = CODES[code] || ['🌡️', 'Unknown'];
  if (code <= 1 && !isDay) return ['🌙', c[1]];
  return c;
};

let info; let city; let unit; let locale;

function show(which) {
  for (const id of ['view-weather', 'view-search', 'view-error']) $(id).hidden = id !== which;
}

async function getJson(url) {
  const r = await fetch(url);
  if (!r.ok) throw new Error(`The weather service answered ${r.status}`);
  return r.json();
}

async function load(force = false) {
  const cacheKey = `cache:${city.latitude},${city.longitude},${unit}`;
  let data = await spatial.storage.get(cacheKey, null);
  if (force || !data || Date.now() - data.fetchedAt > CACHE_MS) {
    const u = new URL('https://api.open-meteo.com/v1/forecast');
    u.search = new URLSearchParams({
      latitude: city.latitude, longitude: city.longitude, timezone: 'auto', forecast_days: '4',
      current: 'temperature_2m,apparent_temperature,weather_code,is_day',
      daily: 'weather_code,temperature_2m_max,temperature_2m_min',
      temperature_unit: unit === 'F' ? 'fahrenheit' : 'celsius',
    }).toString();
    data = { fetchedAt: Date.now(), body: await getJson(u) };
    // Keep only one cached forecast.
    for (const k of await spatial.storage.keys()) if (k.startsWith('cache:') && k !== cacheKey) await spatial.storage.remove(k);
    await spatial.storage.set(cacheKey, data);
  }
  render(data);
}

function render({ body, fetchedAt }) {
  const cur = body.current;
  const [emoji, words] = describe(cur.weather_code, cur.is_day);
  $('place').textContent = city.label;
  $('icon').textContent = emoji;
  $('temp').textContent = `${Math.round(cur.temperature_2m)}°`;
  $('desc').textContent = `${words} · feels like ${Math.round(cur.apparent_temperature)}°`;
  $('unit').textContent = `°${unit}`;
  const days = $('days'); days.textContent = '';
  const dayFmt = new Intl.DateTimeFormat(locale, { weekday: 'short' });
  for (let i = 1; i <= 3 && i < body.daily.time.length; i++) {
    const d = document.createElement('div'); d.className = 'day';
    const name = document.createElement('div'); name.className = 'd'; name.textContent = dayFmt.format(new Date(body.daily.time[i] + 'T12:00'));
    const e = document.createElement('div'); e.className = 'e'; e.textContent = describe(body.daily.weather_code[i])[0];
    const t = document.createElement('div'); t.textContent = `${Math.round(body.daily.temperature_2m_max[i])}° / ${Math.round(body.daily.temperature_2m_min[i])}°`;
    d.append(name, e, t); days.appendChild(d);
  }
  $('updated').textContent = `Updated ${new Intl.DateTimeFormat(locale, { hour: 'numeric', minute: '2-digit' }).format(fetchedAt)}`;
  show('view-weather');
}

function fail(e) {
  $('error-text').textContent = navigator.onLine === false ? 'No internet connection.' : `Could not load the weather. ${e.message || ''}`;
  show('view-error');
}

async function search(q) {
  const results = $('results');
  results.textContent = 'Searching…';
  try {
    const u = new URL('https://geocoding-api.open-meteo.com/v1/search');
    u.search = new URLSearchParams({ name: q, count: '6', language: locale.split('-')[0], format: 'json' }).toString();
    const body = await getJson(u);
    results.textContent = '';
    if (!body.results || !body.results.length) { results.textContent = 'No places found.'; return; }
    for (const r of body.results) {
      const label = [r.name, r.admin1, r.country].filter(Boolean).join(', ');
      const b = document.createElement('button'); b.className = 'sp-button'; b.textContent = label;
      b.onclick = async () => {
        city = { label: r.name, latitude: r.latitude, longitude: r.longitude };
        await spatial.storage.set('city', city);
        load(true).catch(fail);
      };
      results.appendChild(b);
    }
  } catch (e) { results.textContent = `Search failed. ${e.message}`; }
}

(async () => {
  info = await spatial.ready();
  locale = info.locale || 'en-US';
  const fahrenheitPlaces = /-(US|LR|MM|BS|BZ|KY|PW)$/i;
  unit = await spatial.storage.get('unit', fahrenheitPlaces.test(locale) ? 'F' : 'C');
  city = await spatial.storage.get('city', null);

  $('search-form').onsubmit = (e) => { e.preventDefault(); const q = $('q').value.trim(); if (q) search(q); };
  $('change').onclick = () => { show('view-search'); $('q').focus(); };
  $('unit').onclick = async () => { unit = unit === 'C' ? 'F' : 'C'; await spatial.storage.set('unit', unit); load().catch(fail); };
  $('retry').onclick = () => (city ? load(true).catch(fail) : show('view-search'));
  // Refresh when the widget comes back into view, if the cache is stale.
  spatial.on('visibility', ({ visible }) => { if (visible && city) load().catch(fail); });

  if (city) load().catch(fail); else show('view-search');
})();
