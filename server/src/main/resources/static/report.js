// Focus Fence partner pages (D-023, plan 13). The phone seals each report slice with a report key the server never
// sees. This browser joins as one of the partner's devices: it makes its own P-256 key pair (the private half can't
// leave this browser, IndexedDB holds it), sends only the public half, and the owner's phone seals the report key to
// it. Here we open that sealed key, then the slices (WebCrypto AES-GCM), and merge them into one 7-day report. All
// output is built with textContent, never innerHTML: the report text comes from the phone, so it is treated as data.
'use strict';
(function () {
  var STORE = 'ff_report_keys';

  function loadKeys() {
    try { var v = JSON.parse(localStorage.getItem(STORE) || '[]'); return Array.isArray(v) ? v : []; } catch (e) { return []; }
  }
  function saveKey(k) {
    if (!/^[A-Za-z0-9_-]{43}$/.test(k)) return false;
    var ks = loadKeys().filter(function (x) { return x !== k; });
    ks.unshift(k);
    try { localStorage.setItem(STORE, JSON.stringify(ks.slice(0, 10))); } catch (e) { return false; }
    return true;
  }
  function b64u(s) {
    s = s.replace(/-/g, '+').replace(/_/g, '/');
    while (s.length % 4) s += '=';
    var bin = atob(s), out = new Uint8Array(bin.length);
    for (var i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  }
  function el(tag, text, cls) {
    var e = document.createElement(tag);
    if (text != null) e.textContent = String(text);
    if (cls) e.className = cls;
    return e;
  }

  // ---- this browser as a partner device (plan 13) ----
  // One record per report link: { deviceId, priv }, priv a non-extractable ECDH CryptoKey.
  function idb() {
    return new Promise(function (res, rej) {
      var r = indexedDB.open('ff_devices', 1);
      r.onupgradeneeded = function () { r.result.createObjectStore('d'); };
      r.onsuccess = function () { res(r.result); };
      r.onerror = function () { rej(r.error); };
    });
  }
  function idbDo(mode, fn) {
    return idb().then(function (db) {
      return new Promise(function (res, rej) {
        var tx = db.transaction('d', mode), req = fn(tx.objectStore('d'));
        tx.oncomplete = function () { res(req && req.result); };
        tx.onerror = function () { rej(tx.error); };
      });
    });
  }
  function devGet(token) { return idbDo('readonly', function (st) { return st.get(token); }).catch(function () { return null; }); }
  function devPut(token, rec) { return idbDo('readwrite', function (st) { return st.put(rec, token); }); }
  function devDel(token) { return idbDo('readwrite', function (st) { return st.delete(token); }).catch(function () {}); }
  function b64(buf) { var b = new Uint8Array(buf), s = ''; for (var i = 0; i < b.length; i++) s += String.fromCharCode(b[i]); return btoa(s); }

  async function newDeviceKey() {
    var kp = await crypto.subtle.generateKey({ name: 'ECDH', namedCurve: 'P-256' }, false, ['deriveBits']);
    return { priv: kp.privateKey, spki: b64(await crypto.subtle.exportKey('spki', kp.publicKey)) };
  }
  // dns/Ecies with the "focusfence-key-v1" label: "FFS1" | u16 len | ephemeral SPKI | iv[12] | AES-GCM ciphertext.
  async function unseal(priv, sealed, label) {
    var raw = b64u(sealed);
    if (raw.length < 6 || String.fromCharCode(raw[0], raw[1], raw[2], raw[3]) !== 'FFS1') throw new Error('not sealed');
    var n = (raw[4] << 8) | raw[5], eph = raw.slice(6, 6 + n), iv = raw.slice(6 + n, 18 + n), ct = raw.slice(18 + n);
    var pub = await crypto.subtle.importKey('spki', eph, { name: 'ECDH', namedCurve: 'P-256' }, false, []);
    var shared = await crypto.subtle.deriveBits({ name: 'ECDH', public: pub }, priv, 256);
    var hk = await crypto.subtle.importKey('raw', shared, 'HKDF', false, ['deriveBits']);
    var k = await crypto.subtle.deriveBits({ name: 'HKDF', hash: 'SHA-256', salt: new Uint8Array(32), info: new TextEncoder().encode(label || 'focusfence-key-v1') }, hk, 256);
    var aes = await crypto.subtle.importKey('raw', k, 'AES-GCM', false, ['decrypt']);
    return new TextDecoder().decode(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: iv }, aes, ct));
  }
  function browserLabel() {
    var u = navigator.userAgent, b = /Edg\//.test(u) ? 'Edge' : /Firefox\//.test(u) ? 'Firefox' : /Chrome\//.test(u) ? 'Chrome' : /Safari\//.test(u) ? 'Safari' : 'Browser';
    var os = /Android/.test(u) ? 'Android' : /iPhone|iPad/.test(u) ? 'iPhone' : /Windows/.test(u) ? 'Windows' : /Mac OS/.test(u) ? 'Mac' : /Linux/.test(u) ? 'Linux' : '';
    return os ? b + ' on ' + os : b;
  }
  async function errorText(r) { try { var j = await r.json(); if (j && j.error) return String(j.error); } catch (e) {} return 'Something went wrong (' + r.status + '). Try again.'; }

  // Plan 12 §5: quiet hours and the daily message use the partner's own time zone, which only the browser knows.
  var tzIn = document.getElementById('tz');
  if (tzIn) {
    try {
      var zone = Intl.DateTimeFormat().resolvedOptions().timeZone;
      if (zone) { tzIn.value = zone; var tzName = document.getElementById('tzname'); if (tzName) tzName.textContent = zone; }
    } catch (e) { /* the stored zone stays */ }
  }

  var page = document.body.getAttribute('data-page');
  if (page === 'home') {
    // Reports this browser joined: one device key per report link, so the list needs nothing from the server.
    var mine = document.getElementById('mine'), mineList = document.getElementById('minelist');
    if (!mine || !mineList || !window.indexedDB) return;
    idbDo('readonly', function (st) { return st.getAllKeys(); }).then(function (tokens) {
      (tokens || []).forEach(function (token) {
        if (!/^[A-Za-z0-9_-]+$/.test(String(token))) return;
        devGet(token).then(function (rec) {
          var row = el('p'), a = el('a', rec && rec.owner ? 'Open ' + rec.owner + '\u2019s report' : 'Open a report');
          a.href = '/p/' + token;
          var forget = el('button', 'Forget'); forget.type = 'button'; forget.style.marginLeft = '12px';
          forget.addEventListener('click', function () {
            if (!window.confirm('This browser drops its key to that report. To see it here again, open the report link and add the browser.')) return;
            devDel(token).then(function () { row.remove(); if (!mineList.children.length) mine.hidden = true; });
          });
          row.appendChild(a); row.appendChild(forget); mineList.appendChild(row); mine.hidden = false;
        });
      });
    }).catch(function () { /* no storage: nothing to list */ });
    return;
  }
  if (page === 'join') {
    var j = document.getElementById('join');
    if (!j) return;
    var link = j.getAttribute('data-link') || '', code = j.getAttribute('data-code') || '';
    var msg = document.getElementById('jmsg');
    // On Android, offer the app: the invite goes to it in an intent (focusfence://join), and it joins as an app device.
    var oa = document.getElementById('openapp');
    if (oa && /Android/i.test(navigator.userAgent)) {
      var pkg = (j.getAttribute('data-package') || '').replace(/[^A-Za-z0-9_.]/g, '');
      var q = 'server=' + encodeURIComponent(location.origin) + (link ? '&link=' + encodeURIComponent(link) : '&code=' + encodeURIComponent(code));
      var a = el('a', 'Open in the Focus Fence app');
      a.href = 'intent://join?' + q + '#Intent;scheme=focusfence;package=' + pkg +
        ';S.browser_fallback_url=' + encodeURIComponent('https://github.com/flyboy-byte/focusfence/releases/latest') + ';end';
      var b = el('b'); b.appendChild(a); oa.appendChild(b);
      oa.appendChild(el('span', ' Have the app? Join there, and alerts arrive as notifications.', 'muted'));
    }
    var go = document.getElementById('jgo');
    if (!window.crypto || !crypto.subtle || !window.indexedDB) { go.disabled = true; msg.textContent = 'This browser can\u2019t make the key. Open the link in Chrome, Firefox or Safari.'; return; }
    go.addEventListener('click', async function () {
      go.disabled = true; msg.textContent = 'Setting up this browser\u2026';
      try {
        var k = await newDeviceKey();
        var r = await fetch('/v1/join', { method: 'POST', credentials: 'omit', headers: { 'Content-Type': 'application/json', 'X-FF-Protocol': '2' },
          body: JSON.stringify({ link: link, code: code, name: (document.getElementById('jname') || {}).value || '', kind: 'web', label: browserLabel(), publicKeySpki: k.spki }) });
        if (!r.ok) { msg.textContent = await errorText(r); go.disabled = false; return; }
        var res = await r.json();
        await devPut(res.token, { deviceId: res.deviceId, priv: k.priv });
        location.href = '/p/' + res.token;
      } catch (e) { msg.textContent = 'Something went wrong. Try again.'; go.disabled = false; }
    });
    return;
  }
  if (page !== 'report') return;

  // ---- the report (plan 22): one answer, the week day by day, then what happened ----
  var M = window.reportModel;
  var box = document.getElementById('report');
  var hero = document.getElementById('hero');
  function show(nodes) { box.textContent = ''; nodes.forEach(function (n) { if (n) box.appendChild(n); }); }

  function ago(t) {
    var m = Math.round((Date.now() - t) / 60000);
    if (m < 1) return 'just now';
    if (m < 60) return m + ' min ago';
    if (m < 48 * 60) return Math.round(m / 60) + ' h ago';
    return Math.round(m / 1440) + ' days ago';
  }
  function hm(t) { return new Date(t).toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' }); }
  function dayName(t) { return new Date(t).toLocaleDateString(undefined, { weekday: 'long', month: 'short', day: 'numeric' }); }
  function when(t) {
    var d = new Date(t), today = new Date();
    if (d.toDateString() === today.toDateString()) return 'today ' + hm(t);
    var y = new Date(today.getTime() - 864e5);
    if (d.toDateString() === y.toDateString()) return 'yesterday ' + hm(t);
    return d.toLocaleDateString(undefined, { weekday: 'short' }) + ' ' + hm(t);
  }

  // Line icons, drawn from fixed paths (never from report text).
  var PATHS = {
    clear: 'M5 12.5l4.5 4.5L19 7.5',
    look: 'M12 6.5v7M12 17.5v.01',
    off: 'M12 3l7.5 3v5.5c0 4.6-3.1 8.2-7.5 9.5-4.4-1.3-7.5-4.9-7.5-9.5V6zM4 4l16 16',
    silent: 'M9.2 9.5a2.8 2.8 0 1 1 3.9 2.6c-.7.3-1.1.9-1.1 1.6v.6M12 17.5v.01',
    partial: 'M5 12h3M10.5 12h3M16 12h3',
    none: 'M7 12h10',
    missed: 'M7 7l10 10M17 7L7 17',
    picture: 'M4 6h16v12H4zM4 15l4.5-4 4 3.5 2.5-2 5 4.5M15.5 9.5v.01',
    chevron: 'M9 6l6 6-6 6',
  };
  function icon(name, cls) {
    var ns = 'http://www.w3.org/2000/svg', s = document.createElementNS(ns, 'svg'), p = document.createElementNS(ns, 'path');
    s.setAttribute('viewBox', '0 0 24 24'); s.setAttribute('aria-hidden', 'true');
    if (cls) s.setAttribute('class', cls);
    p.setAttribute('d', PATHS[name] || PATHS.none);
    s.appendChild(p);
    return s;
  }
  var STATE_WORDS = { clear: 'All clear', look: 'Needs a look', off: 'Protection off', none: 'No data' };

  // ---- the headline (the server drew a first version without the key; this replaces it) ----
  var seenAt = hero ? +hero.getAttribute('data-seen') || 0 : 0;
  function drawHero(v) {
    if (!hero) return;
    hero.className = 'hero ' + v.state;
    hero.textContent = '';
    var ic = el('span', null, 'ic'); ic.appendChild(icon(v.state === 'partial' ? 'partial' : v.state)); hero.appendChild(ic);
    var body = el('div', null, 'hb');
    body.appendChild(el('b', v.title, 'ht'));
    var detail = v.detail || '';
    if (v.since) detail = 'Since ' + when(v.since) + ' (' + ago(v.since) + '). ' + detail;
    if (detail) body.appendChild(el('p', detail, 'hd'));
    if (seenAt > 0 && v.state !== 'silent') body.appendChild(el('p', 'Last check-in ' + ago(seenAt) + ' · ' + hm(seenAt), 'hm'));
    hero.appendChild(body);
  }
  // Before the report opens: the server's words, in the reader's own time.
  var seen = document.getElementById('seen');
  if (seen && seenAt > 0) seen.textContent = (seen.getAttribute('data-online') === '1' ? 'Last check-in ' : 'Silent since ') + ago(seenAt) + ' (' + hm(seenAt) + ')';

  // ---- the week ----
  var view = { day: null, routine: false, tab: 0 };
  var data = null; // the built model

  function weekCard(model) {
    var card = el('section', null, 'card week');
    var head = el('div', null, 'head');
    head.appendChild(el('h2', 'This week'));
    head.appendChild(el('span', view.day == null ? 'Tap a day' : '', 'muted'));
    card.appendChild(head);
    var row = el('div', null, 'wk');
    // The graph: each day's phone time (minutes of apps in front) as a bar under its status. Tapping a bar is tapping the day.
    var tallest = model.days.reduce(function (a, d) { return Math.max(a, d.appMin || 0); }, 0);
    model.days.forEach(function (d, i) {
      var b = el('button', null, 'wd ' + d.state + (view.day === i ? ' sel' : '') + (d.today ? ' today' : ''));
      b.type = 'button';
      b.setAttribute('aria-pressed', view.day === i ? 'true' : 'false');
      b.setAttribute('aria-label', dayName(d.start) + ': ' + STATE_WORDS[d.state]);
      b.appendChild(el('span', d.today ? 'Today' : new Date(d.start).toLocaleDateString(undefined, { weekday: 'short' }), 'wl'));
      var sq = el('span', null, 'sq'); sq.appendChild(icon(d.state)); b.appendChild(sq);
      b.appendChild(el('span', new Date(d.start).getDate(), 'wn'));
      if (tallest > 0) {
        var g = el('span', null, 'gb'); var fill = el('i'); fill.style.height = Math.max(d.appMin ? 6 : 0, Math.round(100 * (d.appMin || 0) / tallest)) + '%';
        g.appendChild(fill); b.appendChild(g);
        b.appendChild(el('span', d.appMin ? M.duration(d.appMin) : '–', 'gv'));
        b.setAttribute('aria-label', b.getAttribute('aria-label') + (d.appMin ? ', ' + M.duration(d.appMin) + ' on the phone' : ''));
      }
      b.addEventListener('click', function () { view.day = view.day === i ? null : i; view.routine = false; draw(); });
      row.appendChild(b);
    });
    card.appendChild(row);
    var legend = el('div', null, 'legend');
    ['clear', 'look', 'off', 'none'].forEach(function (s) {
      if (!model.days.some(function (d) { return d.state === s; })) return;
      var l = el('span', null, 'lg ' + s); l.appendChild(el('i')); l.appendChild(document.createTextNode(STATE_WORDS[s]));
      legend.appendChild(l);
    });
    card.appendChild(legend);
    if (model.checks) card.appendChild(el('p', model.checks.text, 'muted small checks'));
    return card;
  }

  // ---- replies (plan 22 step 3): a fixed reply the server words for the owner, and a note only their phone opens ----
  var REPLIES = [['proud', 'Proud of you'], ['talk', 'Let’s talk tonight'], ['call', 'Call me when you can'], ['here', 'I’m here for you'], ['cheer', 'Cheering you on']];
  var reply = { key: null, deviceId: null, sent: {} };
  function replyButton(about, label, first) {
    if (!reply.key) return null;
    var done = reply.sent[about];
    var b = el('button', done ? 'Sent ✓' : label, 'link reply' + (done ? ' sent' : '')); b.type = 'button';
    b.setAttribute('aria-expanded', view.replyTo === about ? 'true' : 'false');
    b.addEventListener('click', function () { view.replyTo = view.replyTo === about ? null : about; view.replyFirst = first || null; draw(); });
    return b;
  }
  async function sealNote(text) {
    var k = await crypto.subtle.importKey('raw', b64u(reply.key), 'AES-GCM', false, ['encrypt']);
    var iv = crypto.getRandomValues(new Uint8Array(12));
    var ct = new Uint8Array(await crypto.subtle.encrypt({ name: 'AES-GCM', iv: iv, additionalData: new TextEncoder().encode('ff-reply|' + reply.deviceId) }, k, new TextEncoder().encode(text)));
    var all = new Uint8Array(12 + ct.length); all.set(iv); all.set(ct, 12);
    return b64(all).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  }
  function replyPanel(about) {
    if (view.replyTo !== about || !reply.key) return null;
    var p = el('div', null, 'rp');
    var picked = view.replyFirst || null;
    var chips = el('div', null, 'rk');
    var order = REPLIES.slice();
    if (view.replyFirst) order.sort(function (a, b) { return (b[0] === view.replyFirst) - (a[0] === view.replyFirst); });
    order.forEach(function (k) {
      var c = el('button', k[1], 'rc' + (picked === k[0] ? ' on' : '')); c.type = 'button';
      c.setAttribute('aria-pressed', picked === k[0] ? 'true' : 'false');
      c.addEventListener('click', function () {
        picked = k[0];
        Array.prototype.forEach.call(chips.children, function (x) { x.className = 'rc'; x.setAttribute('aria-pressed', 'false'); });
        c.className = 'rc on'; c.setAttribute('aria-pressed', 'true'); send.disabled = false;
      });
      chips.appendChild(c);
    });
    p.appendChild(chips);
    var note = el('textarea', null, 'rn'); note.maxLength = 500; note.rows = 2;
    note.placeholder = 'Add a note (optional)';
    note.value = view.replyNote || '';
    note.addEventListener('input', function () { view.replyNote = note.value; });
    p.appendChild(note);
    p.appendChild(el('p', 'Only ' + owner + '’s phone can read the note. The server sees which reply you picked.', 'muted small'));
    var row = el('div', null, 'rrow');
    var send = el('button', 'Send'); send.type = 'button'; send.disabled = !picked;
    var cancel = el('button', 'Cancel', 'quiet'); cancel.type = 'button';
    var msg = el('span', '', 'muted small');
    cancel.addEventListener('click', function () { view.replyTo = null; view.replyNote = ''; draw(); });
    send.addEventListener('click', async function () {
      if (!picked) return;
      send.disabled = true; msg.textContent = 'Sending…';
      try {
        var text = note.value.trim().slice(0, 500);
        var body = { kind: picked, about: about, note: text ? await sealNote(text) : '' };
        var r = await fetch(base + '/replies', { method: 'POST', credentials: 'omit', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
        if (!r.ok) { msg.textContent = await errorText(r); send.disabled = false; return; }
        reply.sent[about] = true; view.replyTo = null; view.replyNote = ''; draw();
      } catch (e) { msg.textContent = 'Couldn’t send. Try again.'; send.disabled = false; }
    });
    row.appendChild(send); row.appendChild(cancel); row.appendChild(msg);
    p.appendChild(row);
    return p;
  }

  // ---- goals (plan 23): the owner's own, ticked on the phone; each on the same 7 days as the week above ----
  // ---- apps: the week's biggest by name, today against the usual day, and what was installed this week ----
  function appsSection(model) {
    var a = model.apps;
    if (!a || (!a.top.length && !(a.installed && a.installed.length))) return null;
    var c = el('section', null, 'card apps');
    var head = el('div', null, 'head');
    head.appendChild(el('h2', 'Apps this week'));
    if (a.totalMin) head.appendChild(el('span', M.duration(a.totalMin) + ' in total', 'muted'));
    c.appendChild(head);
    var max = a.top.reduce(function (m, x) { return Math.max(m, x.min); }, 1);
    a.top.forEach(function (x) {
      var row = el('div', null, 'app');
      var line = el('div', null, 'al');
      line.appendChild(el('span', x.name, 'an'));
      line.appendChild(el('span', M.duration(x.min), 'av'));
      row.appendChild(line);
      var bar = el('span', null, 'bar'); bar.style.width = Math.max(2, Math.round(100 * x.min / max)) + '%'; row.appendChild(bar);
      if (x.change) row.appendChild(el('span', 'Today ' + M.duration(Math.abs(x.change)) + (x.change > 0 ? ' more' : ' less') +
        ' than usual', x.change > 0 ? 'ac up' : 'ac down'));
      c.appendChild(row);
    });
    if (a.installed) {
      c.appendChild(el('h3', a.installed.length ? 'Installed this week' : 'No new apps this week'));
      if (a.installed.length) {
        var ul = el('ul', null, 'new');
        a.installed.forEach(function (x) {
          var li = el('li'); li.appendChild(el('span', x.name)); li.appendChild(el('span', ' · ' + ago(x.t), 'muted')); ul.appendChild(li);
        });
        c.appendChild(ul);
      }
    }
    return c;
  }

  function goalsSection(model) {
    if (!model.goals.length) return null;
    var sec = el('section', null, 'card goals');
    var head = el('div', null, 'head');
    head.appendChild(el('h2', 'Goals'));
    var met = model.goals.filter(function (g) { return g.daily ? g.done[M.epochDay(model.days[model.days.length - 1].start)] : g.week >= g.perWeek; }).length;
    head.appendChild(el('span', met + ' of ' + model.goals.length + ' on track', 'muted'));
    sec.appendChild(head);
    // One set of weeks for every goal, paged together; as far back as the oldest goal and the report's days reach.
    var todayEd = M.epochDay(model.days[model.days.length - 1].start);
    var allWeeks = model.goals.map(function (g) { return M.goalWeeks(g, todayEd); });
    var maxBack = 0;
    allWeeks.forEach(function (w, i) {
      var back = 0;
      w.forEach(function (x, k) { if (x.days.some(function (d) { return d.mark !== 'before' && d.mark !== 'future'; })) back = k; });
      maxBack = Math.max(maxBack, back);
    });
    var wk = Math.min(view.goalWeek || 0, maxBack);
    var first = allWeeks[0][wk] || allWeeks[0][0];
    if (maxBack > 0) {
      var nav = el('div', null, 'gnav');
      var prev = el('button', null, 'quiet gnb'); prev.type = 'button'; prev.setAttribute('aria-label', 'Earlier week');
      prev.appendChild(icon('chevron', 'flip')); prev.disabled = wk >= maxBack;
      prev.addEventListener('click', function () { view.goalWeek = wk + 1; draw(); });
      var next = el('button', null, 'quiet gnb'); next.type = 'button'; next.setAttribute('aria-label', 'Later week');
      next.appendChild(icon('chevron')); next.disabled = wk <= 0;
      next.addEventListener('click', function () { view.goalWeek = wk - 1; draw(); });
      var fmt = function (ed) { return new Date(ed * 864e5 + 12 * 36e5).toLocaleDateString(undefined, { month: 'short', day: 'numeric', timeZone: 'UTC' }); };
      nav.appendChild(prev); nav.appendChild(el('span', fmt(first.start) + ' – ' + fmt(first.start + 6), 'gwk')); nav.appendChild(next);
      sec.appendChild(nav);
    }
    model.goals.forEach(function (g, gi) {
      var weeks = allWeeks[gi];
      var row = el('div', null, 'goal');
      var top = el('div', null, 'gtop');
      top.appendChild(el('b', g.title, 'gt'));
      var streak = g.streak > 0 ? (g.streak + (g.daily ? (g.streak === 1 ? ' day' : ' days') : (g.streak === 1 ? ' week' : ' weeks')) + ' in a row') : null;
      top.appendChild(el('span', g.daily ? 'Every day' : g.week + ' of ' + g.perWeek + ' this week', 'gp' + (!g.daily && g.week >= g.perWeek ? ' met' : '')));
      row.appendChild(top);
      var sub = el('div', null, 'gsub');
      sub.appendChild(el('span', streak || '', 'gs'));
      if (g.id) { var cb = replyButton('goal:' + g.id, 'Cheer', 'cheer'); if (cb) sub.appendChild(cb); }
      row.appendChild(sub);
      var dots = el('div', null, 'gd');
      (weeks[wk] || weeks[weeks.length - 1]).days.forEach(function (d) {
        var cell = el('div', null, 'gc');
        var dt = new Date(d.ed * 864e5 + 12 * 36e5);
        cell.appendChild(el('span', dt.toLocaleDateString(undefined, { weekday: 'narrow', timeZone: 'UTC' }) + ' ' + dt.getUTCDate(), 'gl' + (d.today ? ' today' : '')));
        var dot = el('span', null, 'dot' + (d.mark === 'done' ? ' on' : d.mark === 'missed' ? ' miss' : d.mark === 'blank' ? ' blank' : '') + (d.today ? ' today' : '') + (d.mark === 'before' || d.mark === 'future' ? ' pre' : ''));
        if (d.mark === 'done') dot.appendChild(icon('clear'));
        if (d.mark === 'missed') dot.appendChild(icon('missed'));
        var name = dt.toLocaleDateString(undefined, { weekday: 'long', month: 'short', day: 'numeric', timeZone: 'UTC' });
        dot.setAttribute('title', name + (d.mark === 'done' ? ': done' : d.mark === 'missed' ? ': missed' : d.mark === 'before' ? ': before this goal' : d.mark === 'future' ? '' : ': not marked'));
        cell.appendChild(dot);
        dots.appendChild(cell);
      });
      row.appendChild(dots);
      if (g.id) { var gp = replyPanel('goal:' + g.id); if (gp) row.appendChild(gp); }
      sec.appendChild(row);
    });
    sec.appendChild(el('p', 'Goals are their own, in their words, marked on their phone: green done, red missed, outline not marked yet (they can fill in the last week). Changing or removing one tells you.', 'muted small'));
    return sec;
  }

  // ---- pictures: at most 48 px, painted pixel by pixel (no image decoder, no img-src) ----
  var SHOT_MAX = 48;
  function canvasOf(s) {
    var w = +s.w, h = +s.h, raw;
    if (!(w >= 1 && h >= 1 && w <= SHOT_MAX && h <= SHOT_MAX)) return null;
    try { raw = atob(String(s.rgb || '')); } catch (e) { return null; }
    if (raw.length !== w * h * 3) return null;
    var c = el('canvas'); c.width = w; c.height = h;
    var ctx = c.getContext('2d'), img = ctx.createImageData(w, h);
    for (var i = 0; i < w * h; i++) {
      img.data[i * 4] = raw.charCodeAt(i * 3); img.data[i * 4 + 1] = raw.charCodeAt(i * 3 + 1);
      img.data[i * 4 + 2] = raw.charCodeAt(i * 3 + 2); img.data[i * 4 + 3] = 255;
    }
    ctx.putImageData(img, 0, 0);
    return c;
  }
  function pictureCard(s) {
    var c = canvasOf(s);
    if (!c) return null;
    var card = el('figure', null, 'pic');
    card.appendChild(c);
    var cap = el('figcaption');
    cap.appendChild(el('b', s.auto ? 'Flagged' : 'Shared by them', s.auto ? 'tag look' : 'tag'));
    cap.appendChild(el('span', String(s.app || 'An app') + ' · ' + when(+s.shot_t || +s.t || 0), 'muted'));
    if (s.note) cap.appendChild(el('q', String(s.note).slice(0, 200)));
    card.appendChild(cap);
    return card;
  }
  function picturesSection(pics) {
    if (!pics.length) return null;
    var sec = el('section', null, 'card');
    var head = el('div', null, 'head');
    head.appendChild(el('h2', 'Pictures'));
    head.appendChild(el('span', pics.length + '', 'count'));
    sec.appendChild(head);
    var strip = el('div', null, 'pics');
    pics.slice(0, 30).forEach(function (s) { var n = pictureCard(s); if (n) strip.appendChild(n); });
    sec.appendChild(strip);
    var more = el('details', null, 'about');
    more.appendChild(el('summary', 'About these pictures'));
    more.appendChild(el('p', 'A flagged picture comes to you about 10 minutes after the phone’s check finds it. It is shrunk to 48 pixels on the phone on purpose, so the clear picture never leaves it. The checks are sometimes wrong: read any note before assuming the worst.', 'muted'));
    sec.appendChild(more);
    return sec;
  }

  // ---- what happened ----
  function itemRow(it) {
    var row = el('div', null, 'it ' + it.kind);
    row.appendChild(el('span', hm(it.t), 'tm'));
    var b = el('div', null, 'tx');
    var text = it.text;
    if (it.offMin) text = text.replace(/\.$/, '') + ' (off for ' + M.duration(it.offMin) + ')';
    b.appendChild(el('span', text));
    var sub = [];
    if (it.n > 1) sub.push(it.n + ' times since ' + hm(it.first));
    if (!it.exact) sub.push('around then, from the activity summary');
    if (sub.length) b.appendChild(el('span', sub.join(' · '), 'sub'));
    // Replies go on what needs a look, and only on lines the phone sent as alerts (they have an exact time).
    if (it.exact && (it.kind === 'look' || it.kind === 'off' || it.kind === 'silent')) {
      var rb = replyButton('alert:' + it.t, 'Reply'); if (rb) b.appendChild(rb);
      var rp = replyPanel('alert:' + it.t); if (rp) b.appendChild(rp);
    }
    row.appendChild(b);
    return row;
  }
  function happenedSection(model) {
    var sec = el('section', null, 'card');
    var head = el('div', null, 'head');
    var day = view.day == null ? null : model.days[view.day];
    head.appendChild(el('h2', day ? dayName(day.start) : 'What happened'));
    if (day) {
      var back = el('button', 'Whole week', 'link'); back.type = 'button';
      back.addEventListener('click', function () { view.day = null; draw(); });
      head.appendChild(back);
    }
    sec.appendChild(head);
    if (day) {
      var facts = [STATE_WORDS[day.state]];
      if (day.offMin) facts.push('filter off ' + M.duration(day.offMin));
      if (day.digests.length) facts.push(day.blocked + ' blocked');
      sec.appendChild(el('p', facts.join(' · '), 'chip ' + day.state));
    }
    var all = (day ? day.items : model.items).filter(function (it) { return !it.picture; }).slice().reverse();
    var routine = all.filter(function (it) { return it.kind === 'info'; });
    var shown = view.routine ? all : all.filter(function (it) { return it.kind !== 'info'; });
    if (!shown.length) {
      var empty = day && day.state === 'none' ? 'No report covers this day. The phone may have been off, out of signal, or not set up yet.'
        : day ? 'Nothing that needs a look on this day.' : 'Nothing that needs a look this week.';
      sec.appendChild(el('p', empty, 'empty'));
    }
    var lastDay = '';
    shown.slice(0, 150).forEach(function (it) {
      var dn = dayName(it.t);
      if (!day && dn !== lastDay) { sec.appendChild(el('p', dn, 'dayhead')); lastDay = dn; }
      sec.appendChild(itemRow(it));
    });
    if (routine.length) {
      var t = el('button', view.routine ? 'Hide routine lines' : 'Show ' + routine.length + ' routine line' + (routine.length === 1 ? '' : 's'), 'link more');
      t.type = 'button';
      t.addEventListener('click', function () { view.routine = !view.routine; draw(); });
      sec.appendChild(t);
    }
    if (truncated) sec.appendChild(el('p', 'Older alerts are no longer kept on the server.', 'muted'));
    return sec;
  }

  function gapsSection(model) {
    if (model.coverage.state === 'available' || model.verdict.state === 'silent') return null;
    var d = el('details', null, 'card gaps');
    var s = el('summary'); s.appendChild(el('span', 'Some of this week is missing')); d.appendChild(s);
    var ul = el('ul');
    model.coverage.reasons.forEach(function (r) { ul.appendChild(el('li', r)); });
    d.appendChild(ul);
    return d;
  }

  // ---- more detail: sortable lists, for the week or the chosen day ----
  function list(title, acc, unit, heading) {
    var rows = Object.keys(acc).map(function (k) { return [k, acc[k]]; });
    var wrap = el('div', null, 'list');
    if (heading) wrap.appendChild(el('h3', heading));
    if (!rows.length) { wrap.appendChild(el('p', 'Nothing here.', 'muted')); return wrap; }
    var by = 1, desc = true, q = '';
    var max = rows.reduce(function (a, r) { return Math.max(a, r[1]); }, 1);
    var input = el('input', null, 'filter'); input.placeholder = 'Filter'; input.type = 'search';
    var t = el('table', null, 'sort');
    function paint() {
      t.textContent = '';
      var head = el('tr');
      [[title, 0, ''], [unit, 1, 'n']].forEach(function (h) {
        var th = el('th', h[0] + (by === h[1] ? (desc ? ' ↓' : ' ↑') : ''), h[2]);
        th.addEventListener('click', function () { if (by === h[1]) desc = !desc; else { by = h[1]; desc = h[1] === 1; } paint(); });
        head.appendChild(th);
      });
      t.appendChild(head);
      rows.filter(function (r) { return !q || r[0].toLowerCase().indexOf(q) >= 0; })
        .sort(function (a, b) { var c = by === 1 ? a[1] - b[1] : a[0].localeCompare(b[0]); return desc ? -c : c; })
        .slice(0, 100).forEach(function (r) {
          var tr = el('tr'), name = el('td'), bar = el('span', null, 'bar');
          name.appendChild(el('span', r[0]));
          bar.style.width = Math.max(2, Math.round(100 * r[1] / max)) + '%';
          name.appendChild(bar);
          tr.appendChild(name); tr.appendChild(el('td', Number(r[1]).toLocaleString(), 'n')); t.appendChild(tr);
        });
    }
    input.addEventListener('input', function () { q = input.value.trim().toLowerCase(); paint(); });
    paint();
    if (rows.length > 8) wrap.appendChild(input);
    wrap.appendChild(t);
    return wrap;
  }
  function detailSection(model) {
    var day = view.day == null ? null : model.days[view.day];
    var digests = day ? day.digests : model.digests;
    if (!digests.length) return null;
    var x = M.details(digests);
    var d = el('details', null, 'card more');
    if (view.detailOpen) d.open = true;
    d.addEventListener('toggle', function () { view.detailOpen = d.open; });
    var s = el('summary'); s.appendChild(el('span', 'More detail' + (day ? ' for this day' : ''))); d.appendChild(s);
    var stats = el('div', null, 'stats');
    [[x.lookups, 'lookups'], [x.blocked, 'blocked'], [x.net + model.net, 'bad network']].forEach(function (p) {
      var c = el('div', null, 'stat'); c.appendChild(el('b', Number(p[0]).toLocaleString())); c.appendChild(el('span', p[1])); stats.appendChild(c);
    });
    d.appendChild(stats);
    var tabs = el('div', null, 'seg');
    ['Apps', 'Sites', 'Blocked'].forEach(function (name, i) {
      var b = el('button', name, i === view.tab ? 'on' : ''); b.type = 'button';
      b.addEventListener('click', function () { view.tab = i; draw(); });
      tabs.appendChild(b);
    });
    d.appendChild(tabs);
    if (view.tab === 0) {
      var named = {};
      Object.keys(x.apps).forEach(function (k) { var n = model.apps ? model.apps.name(k) : k; named[n] = (named[n] || 0) + x.apps[k]; });
      d.appendChild(list('App', named, 'Minutes'));
    }
    else if (view.tab === 1) d.appendChild(list('Site', x.sites, 'Visits'));
    else {
      d.appendChild(list('Category', x.cats, 'Blocked', 'By category'));
      d.appendChild(list('Site', x.catSites, 'Blocked', 'Sites on a block list'));
      d.appendChild(list('Address', x.topBlocked, 'Blocked', 'Most blocked addresses'));
    }
    if (x.net + model.net > 0) d.appendChild(el('p', 'Bad network is the phone’s connection, not the filter being off.', 'muted'));
    return d;
  }

  function noteCard() {
    if (!reply.key) return null;
    var c = el('section', null, 'card say');
    var head = el('div', null, 'head');
    head.appendChild(el('h2', 'Say something to ' + owner));
    var b = replyButton('', 'Write', null); if (b) head.appendChild(b);
    c.appendChild(head);
    var p = replyPanel('');
    if (p) c.appendChild(p); else c.appendChild(el('p', 'Encouragement counts. It reaches their phone as a notification.', 'muted small'));
    return c;
  }

  function draw() {
    if (!data) return;
    drawHero(data.verdict);
    var day = view.day == null ? null : data.days[view.day];
    var pics = day ? data.pictures.filter(function (s) { var t = +s.shot_t || +s.t || 0; return t >= day.start && t < day.end; }) : data.pictures;
    var foot = data.latest ? el('p', 'Latest summary ' + ago(data.latest) + ' (' + hm(data.latest) + '). Summaries arrive about every 15 minutes; alerts come at once.', 'foot') : null;
    show([weekCard(data), goalsSection(data), picturesSection(pics), happenedSection(data), appsSection(data), noteCard(), gapsSection(data), detailSection(data), foot]);
  }

  var truncated = false;
  var reportStatus = { online: hero ? hero.getAttribute('data-online') === '1' : null, alertsAvailable: false, truncated: false,
    unreadable: [], lastSeen: seenAt, filterOffSince: hero ? +hero.getAttribute('data-off') || null : null };

  function render(digests, shots, alerts) {
    data = M.build({ digests: digests, shots: shots, alerts: alerts, now: Date.now(), days: 7, status: reportStatus });
    draw();
  }

  var base = location.pathname.replace(/\/$/, '');
  // A script error in a partner's browser is otherwise invisible: send the server its kind and place only (no page
  // text), at most 3 a page load. The server writes them to its partner journal.
  var oops = 0;
  function reportOops(msg, src, line) {
    if (++oops > 3) return;
    try {
      var where = String(src || '').split('/').pop().split('?')[0].split('#')[0].slice(0, 40) + ':' + (+line || 0);
      fetch(base + '/oops', { method: 'POST', credentials: 'omit', headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ what: String(msg || '').slice(0, 160), where: where }) }).catch(function () {});
    } catch (e) {}
  }
  window.addEventListener('error', function (e) { reportOops(e.message, e.filename, e.lineno); });
  window.addEventListener('unhandledrejection', function (e) { reportOops('rejection: ' + (e.reason && e.reason.message || e.reason), '', 0); });
  var token = base.split('/').pop();
  // The Focus Fence app opens this page with its own copy of the key after '#' (never sent to a server), and app=1:
  // it isn't a browser device, so it is never offered "Add this browser".
  var hashParams = new URLSearchParams(location.hash.slice(1));
  var appMode = hashParams.get('app') === '1';
  // A saved form comes back without the fragment, so this tab remembers that it is the app's.
  try {
    if (appMode) sessionStorage.setItem('ff_app', '1'); else appMode = sessionStorage.getItem('ff_app') === '1';
  } catch (e) { /* no storage: the fragment is all there is */ }
  if (appMode) document.body.classList.add('app');
  if (hashParams.get('k')) { saveKey(hashParams.get('k')); history.replaceState(null, '', location.pathname + location.search); }
  var owner = box.getAttribute('data-owner') || 'They';

  function note(title, text, cls) {
    var c = el('section', null, 'card notice ' + (cls || ''));
    c.appendChild(el('h2', title)); if (text) c.appendChild(el('p', text, 'muted'));
    return c;
  }

  // This browser's copy of the report key: 'ok' (saved), 'waiting' (the owner's phone hasn't sent it yet), 'none'.
  async function deviceKey() {
    var rec = await devGet(token);
    if (!rec || !rec.deviceId) return 'none';
    // The front page names the report by this.
    if (rec.owner !== owner) { rec.owner = owner; await devPut(token, rec).catch(function () {}); }
    var r = await fetch(base + '/key?d=' + encodeURIComponent(rec.deviceId), { cache: 'no-store', credentials: 'omit' });
    if (r.status === 404) { await devDel(token); return 'none'; }
    if (!r.ok) return 'waiting';
    var k = await r.json();
    if (!k.ready) return 'waiting';
    try { saveKey(await unseal(rec.priv, k.sealed)); return 'ok'; } catch (e) { return 'none'; }
  }
  var waitedSince = Date.now(), wasWaiting = false;
  function waiting() {
    wasWaiting = true;
    show([note('Waiting for ' + owner + '’s phone…', 'You’re in. ' + owner + '’s phone sends this browser the key to the report the next time it checks in, usually within a minute. This page opens the report by itself.')]);
    // Every 20 s for 30 minutes; after that the phone is probably off, and a reload tries again.
    if (Date.now() - waitedSince < 30 * 60e3) setTimeout(load, 20e3);
  }
  function notADevice() {
    var add = el('button', 'Add this browser'); add.type = 'button';
    var msg = el('p', '', 'muted');
    add.addEventListener('click', async function () {
      add.disabled = true; msg.textContent = 'Setting up this browser…';
      try {
        var k = await newDeviceKey();
        var r = await fetch(base + '/devices', { method: 'POST', credentials: 'omit', headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ kind: 'web', label: browserLabel(), publicKeySpki: k.spki }) });
        if (!r.ok) { msg.textContent = await errorText(r); add.disabled = false; return; }
        await devPut(token, { deviceId: (await r.json()).deviceId, priv: k.priv });
        waitedSince = Date.now(); load();
      } catch (e) { msg.textContent = 'Something went wrong. Try again.'; add.disabled = false; }
    });
    var c = note('This browser can’t open the report yet', 'Add it, and ' + owner + '’s phone sends it the key at its next check-in. ' + owner + ' and you are both told a device was added.');
    c.appendChild(add); c.appendChild(msg);
    show([c]);
  }

  function load() {
    // Alerts are the plain lines partners are emailed (no key needed); a failure here must not hide the report.
    var alertsReq = fetch(base + '/alerts', { cache: 'no-store', credentials: 'omit' })
      .then(function (r) { if (!r.ok) throw new Error('Alerts HTTP ' + r.status); return r.json(); })
      .then(function (a) {
        if (!Array.isArray(a.alerts)) throw new Error('Alerts response is missing the feed');
        reportStatus.alertsAvailable = true;
        truncated = a.truncated === true;
        reportStatus.truncated = truncated;
        return (a.alerts || []).filter(function (x) { return x && typeof x.text === 'string' && +x.t > 0; });
      })
      .catch(function () { reportStatus.alertsAvailable = false; return []; });
    if (!window.crypto || !crypto.subtle || !window.indexedDB) {
      show([note('This browser can’t open encrypted reports', 'Open the link in Chrome, Firefox or Safari.', 'bad')]);
      return;
    }
    // The device key first, every load: after the owner starts a new key, the old one opens only older slices.
    deviceKey().catch(function () { return 'waiting'; }).then(function (dk) {
      // The key just arrived: reload once, so the server-drawn parts (the devices list) say so too.
      if (dk === 'ok' && wasWaiting) { location.reload(); return; }
      return fetch(base + '/data', { cache: 'no-store', credentials: 'omit' })
        .then(function (r) { if (!r.ok) throw new Error('HTTP ' + r.status); return r.json(); })
        .then(async function (res) {
          var serverAlerts = await alertsReq;
          reportStatus.online = res.online;
          if (+res.lastSeenMs > 0) { seenAt = +res.lastSeenMs; reportStatus.lastSeen = seenAt; }
          var keys = loadKeys();
          if (!keys.length) return dk === 'none' && !appMode ? notADevice() : waiting();
          var reports = res.reports || [];
          if (!reports.length) { render([], [], serverAlerts); return; }
          var readable = await window.readReport(crypto.subtle, keys, res.deviceId, reports);
          reply.key = readable.key || null; reply.deviceId = res.deviceId;
          reportStatus.unreadable = readable.unreadable;
          var digests = readable.items;
          if (!digests.length && dk === 'none' && !appMode) return notADevice();
          // One picture once: versions up to 3.4.x could store a share twice when the server's reply was lost.
          var seenShots = {};
          var shots = digests.filter(function (d) {
            if (d.kind !== 'shot') return false;
            var key = d.t + '|' + d.shot_t;
            if (seenShots[key]) return false;
            return (seenShots[key] = true);
          });
          render(digests.filter(function (d) { return d.kind !== 'shot'; }), shots, serverAlerts);
        });
    }).catch(function () { show([note('Couldn’t load the report', 'Try again in a minute.', 'bad')]); });
  }

  // Plan 28: approving a new phone when the old one is gone. The server seals a number to this browser's key, and opening
  // it shows the approval comes from a device the old phone trusted, not from anyone who has the link.
  (async function () {
    var area = document.getElementById('newphone');
    var rec = area && !appMode && window.crypto && crypto.subtle ? await devGet(token) : null;
    if (!rec || !rec.priv) return;
    area.hidden = false;
    var code = document.getElementById('mcode'), go = document.getElementById('mgo'), yes = document.getElementById('myes');
    var msg = document.getElementById('mmsg'), confirmBox = document.getElementById('mconfirm'), found = null;
    function post(path, body) {
      return fetch(base + path, { method: 'POST', credentials: 'omit', cache: 'no-store', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
    }
    code.addEventListener('input', function () { found = null; confirmBox.hidden = true; });
    go.addEventListener('click', async function () {
      go.disabled = true; found = null; confirmBox.hidden = true; msg.textContent = 'Checking\u2026';
      try {
        var r = await post('/move/check', { code: code.value, device: rec.deviceId });
        if (!r.ok) { msg.textContent = await errorText(r); return; }
        var m = await r.json();
        found = { id: m.moveId, answer: await unseal(rec.priv, m.proof, 'focusfence-move-proof-v1') };
        msg.textContent = 'New phone: ' + m.label + '. The old phone last checked in ' + ago(+m.lastSeenMs) + '.' +
          (m.waits ? ' That is recent, so if you approve, it gets an hour to stop this.' : '') + ' Every partner is told you approved it.';
        confirmBox.hidden = false;
      } catch (e) { msg.textContent = 'Something went wrong. Try again.'; }
      finally { go.disabled = false; }
    });
    yes.addEventListener('click', async function () {
      if (!found) return;
      yes.disabled = true;
      try {
        var r = await post('/move/approve', { moveId: found.id, device: rec.deviceId, answer: found.answer });
        if (!r.ok) { msg.textContent = await errorText(r); return; }
        var d = await r.json();
        msg.textContent = d.state === 'waiting' ? 'Approved. It happens in an hour, unless the old phone stops it.' : 'Approved. The new phone takes over now.';
        confirmBox.hidden = true; code.value = '';
      } catch (e) { msg.textContent = 'Something went wrong. Try again.'; }
      finally { yes.disabled = false; }
    });
  })();
  load();
})();
