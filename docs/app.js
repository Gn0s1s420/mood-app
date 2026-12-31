'use strict';
// Moods travel through an ntfy server as end-to-end encrypted messages.
// The pairing code produces both the (secret) topic name and the key, so
// android/.../Feed.java must derive and decrypt in exactly the same way.
const DEFAULT_SERVER = 'https://ntfy.sh';
const POLL_MS = 20000;
const ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
const CODE_LENGTH = 20;
// Only emoji from Unicode 11 or older, so Android 10 can draw them.
const MOODS = [
  ['😊', 'Happy'], ['🥰', 'Loved'], ['🤩', 'Excited'], ['😌', 'Calm'],
  ['😐', 'Meh'], ['😴', 'Tired'], ['😢', 'Sad'], ['😰', 'Stressed'],
  ['😠', 'Angry'], ['🤒', 'Sick'], ['🤗', 'Need a hug'], ['🥺', 'Miss you'],
];
const $ = id => document.getElementById(id);
const native = window.MoodNative; // only present inside the Android app
const enc = new TextEncoder(), dec = new TextDecoder();
let pair = JSON.parse(localStorage.getItem('pair') || 'null');
let channel = null, picked = null, timer = null;

const cleanCode = s => s.toUpperCase().replace(/[^A-Z0-9]/g, '');
const prettyCode = s => s.match(/.{1,4}/g).join('-');
const randomString = n => Array.from(crypto.getRandomValues(new Uint8Array(n)), b => ALPHABET[b % 32]).join('');
const sameName = (a, b) => a.trim().toLowerCase() === b.trim().toLowerCase();

async function openChannel(code) {
  const hash = async s => new Uint8Array(await crypto.subtle.digest('SHA-256', enc.encode(s)));
  const topic = Array.from((await hash('mood-topic:' + code)).slice(0, 16), b => b.toString(16).padStart(2, '0')).join('');
  const key = await crypto.subtle.importKey('raw', await hash('mood-key:' + code), 'AES-GCM', false, ['encrypt', 'decrypt']);
  return { topic: 'mood-' + topic, key };
}

async function seal(data) {
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const body = new Uint8Array(await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, channel.key, enc.encode(JSON.stringify(data))));
  return btoa(String.fromCharCode(...iv, ...body));
}

async function unseal(text) {
  const raw = Uint8Array.from(atob(text), c => c.charCodeAt(0));
  return JSON.parse(dec.decode(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: raw.slice(0, 12) }, channel.key, raw.slice(12))));
}

async function request(path, options) {
  const abort = new AbortController(), limit = setTimeout(() => abort.abort(), 15000);
  try {
    const res = await fetch(pair.server + '/' + channel.topic + path, { cache: 'no-store', signal: abort.signal, ...options });
    if (!res.ok) throw new Error('HTTP ' + res.status);
    return await res.text();
  } finally {
    clearTimeout(limit);
  }
}

async function refresh() {
  if (!pair) return;
  const text = await request('/json?poll=1&since=all');
  let latest = JSON.parse(localStorage.getItem('partner') || 'null');
  for (const line of text.split('\n')) {
    try {
      const event = JSON.parse(line);
      if (event.event !== 'message' || (latest && event.time < latest.time)) continue;
      const mood = await unseal(event.message);
      if (mood.from === pair.id || sameName(mood.name, pair.name)) continue;
      latest = { name: mood.name, emoji: mood.emoji, label: mood.label, note: mood.note, time: event.time };
    } catch { /* blank line, or not one of our messages */ }
  }
  if (!latest) return;
  localStorage.setItem('partner', JSON.stringify(latest));
  showPartner();
  native?.showMood(JSON.stringify(latest));
}

function formatTime(seconds) {
  const d = new Date(seconds * 1000), time = d.toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
  return d.toDateString() === new Date().toDateString() ? 'Today, ' + time
    : d.toLocaleDateString([], { weekday: 'short', day: 'numeric', month: 'short' }) + ', ' + time;
}

function showPartner() {
  const p = JSON.parse(localStorage.getItem('partner') || 'null');
  $('pEmoji').textContent = p ? p.emoji : '💌';
  $('pWho').textContent = p ? p.name + ' is feeling' : '';
  $('pLabel').textContent = p ? p.label : 'No mood yet';
  $('pNote').textContent = p ? p.note : 'Send your pairing code to your partner. Their mood shows up here once they share one.';
  $('pTime').textContent = p ? formatTime(p.time) : '';
  $('invite').hidden = !!p;
  $('showCode').hidden = !p;
}

async function poll() {
  clearTimeout(timer);
  if (!pair || document.hidden) return;
  try {
    await refresh();
    if ($('status').dataset.offline) setStatus('');
  } catch {
    setStatus('Can’t reach the mood server. Trying again shortly.', true);
  }
  clearTimeout(timer);
  timer = setTimeout(poll, POLL_MS);
}

function setStatus(text, offline) {
  $('status').textContent = text;
  if (offline) $('status').dataset.offline = '1'; else delete $('status').dataset.offline;
}

async function start() {
  $('setup').hidden = !!pair;
  $('home').hidden = !pair;
  if (!pair) {
    $('server').value = DEFAULT_SERVER;
    $('iosHint').hidden = !(/iPhone|iPad|iPod/.test(navigator.userAgent) && !navigator.standalone);
    return;
  }
  channel = await openChannel(pair.code);
  native?.pair(JSON.stringify(pair));
  $('addWidget').hidden = !native?.canAddWidget();
  showPartner();
  poll();
}

async function shareCode() {
  const text = prettyCode(pair.code);
  if (native) return native.share(text);
  try {
    if (navigator.share) await navigator.share({ text });
    else { await navigator.clipboard.writeText(text); setStatus('Pairing code copied'); }
  } catch (e) {
    if (e.name !== 'AbortError') prompt('Pairing code', text);
  }
}

$('newCode').onclick = () => { $('code').value = prettyCode(randomString(CODE_LENGTH)); };
$('setupForm').onsubmit = e => {
  e.preventDefault();
  const code = cleanCode($('code').value), name = $('name').value.trim();
  const server = $('server').value.trim().replace(/\/+$/, '') || DEFAULT_SERVER;
  if (!name) return void ($('setupError').textContent = 'Enter your name.');
  if (code.length !== CODE_LENGTH) return void ($('setupError').textContent = `That code should have ${CODE_LENGTH} letters and numbers.`);
  $('setupError').textContent = '';
  pair = { code, name, server, id: randomString(12) };
  localStorage.setItem('pair', JSON.stringify(pair));
  start();
};
$('leave').onclick = () => {
  if (!confirm('Disconnect this phone? You’ll need a pairing code to connect again.')) return;
  clearTimeout(timer);
  localStorage.clear();
  pair = channel = null;
  native?.unpair();
  $('code').value = '';
  start();
};
$('showCode').onclick = $('invite').onclick = shareCode;
$('addWidget').onclick = () => native.addWidget();

for (const [emoji, label] of MOODS) {
  const b = document.createElement('button');
  const face = document.createElement('span');
  b.type = 'button';
  face.textContent = emoji;
  b.append(face, label);
  b.setAttribute('aria-pressed', 'false');
  b.onclick = () => {
    for (const other of $('moods').children) other.setAttribute('aria-pressed', String(other === b));
    picked = { emoji, label };
    $('send').disabled = false;
  };
  $('moods').append(b);
}

$('moodForm').onsubmit = async e => {
  e.preventDefault();
  if (!picked) return;
  $('send').disabled = true;
  setStatus('Sharing…');
  try {
    await request('', { method: 'POST', body: await seal({ from: pair.id, name: pair.name, ...picked, note: $('note').value.trim() }) });
    $('note').value = '';
    setStatus(`Shared: ${picked.emoji} ${picked.label}`);
  } catch {
    setStatus('Couldn’t share it. Check your connection and try again.');
  }
  $('send').disabled = false;
};

document.addEventListener('visibilitychange', poll);
start();
