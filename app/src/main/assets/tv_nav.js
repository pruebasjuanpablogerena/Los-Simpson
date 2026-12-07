/* Navegación "por saltos" para control remoto + detector de temporadas/capítulos.
   Se inyecta en cada página. Todo cuelga de window.__tv */
(function () {
  'use strict';
  if (window.__tv && window.__tv.v === 7) return;
  var T = { v: 7, born: Date.now(), cur: null, saved: null, list: null, t: 0, dirty: true, seasonEls: {} };
  window.__tv = T;

  try {
    new MutationObserver(function () { T.dirty = true; setTimeout(sched, 400); })
      .observe(document.documentElement, { childList: true, subtree: true });
  } catch (e) {}

  var STRONG = 'a[href],button,input:not([type=hidden]),select,textarea,summary,iframe,video,' +
    '[role=button],[role=link],[role=tab],[role=menuitem],[role=option],[onclick],' +
    '[tabindex]:not([tabindex="-1"]),[data-season]';

  function visStyle(el) {
    var cs = getComputedStyle(el);
    return cs.visibility !== 'hidden' && cs.display !== 'none' && parseFloat(cs.opacity) > 0.05;
  }
  function usable(b) { return b.width >= 6 && b.height >= 6; }
  function gap(a1, a2, b1, b2) { return Math.max(0, Math.max(a1, b1) - Math.min(a2, b2)); }


  /* ---------- limpieza: ventana de Telegram y publicidad ---------- */
  var HELP = /(ayuda con tu cuenta|necesitas ayuda|canal de telegram|unete a nuestro canal|únete ahora|ir a telegram)/i;
  var AD_SEL = 'ins.adsbygoogle,.adsbygoogle,[id^="google_ads"],[id*="div-gpt-ad"],[class~="ad"],[class~="ads"],' +
    '[class~="advert"],[class~="advertisement"],[class~="ad-banner"],[class~="banner-ad"],[class~="banner-ads"],' +
    '[id~="ads"],[id^="ad-"],[id^="ads-"],[class^="ad-"],iframe[src*="doubleclick"],iframe[src*="googlesyndication"],' +
    'iframe[src*="adsterra"],iframe[src*="exoclick"],iframe[src*="popads"],iframe[src*="propeller"],a[href*="doubleclick.net"]';

  function hideEl(el) {
    try {
      el.style.setProperty('display', 'none', 'important');
      el.style.setProperty('visibility', 'hidden', 'important');
      el.style.setProperty('pointer-events', 'none', 'important');
    } catch (e) {}
  }
  function findClose(root) {
    var c = root.querySelectorAll('button,a,div,span,[role=button],i');
    for (var i = 0; i < c.length; i++) {
      var t = (c[i].textContent || '').replace(/\s+/g, ' ').trim().toLowerCase();
      var al = ((c[i].getAttribute && c[i].getAttribute('aria-label')) || '').toLowerCase();
      if (t === 'cerrar' || t === '×' || t === '✕' || t === 'x' || t === 'close' || /cerrar|close/.test(al)) return c[i];
    }
    return null;
  }

  function clean() {
    if (!document.body) return;
    var i, el, n = 0;
    try {
      var ads = document.querySelectorAll(AD_SEL);
      for (i = 0; i < ads.length; i++) {
        el = ads[i];
        if (!el.__tvh && !el.querySelector('video')) { el.__tvh = 1; hideEl(el); n++; }
      }
    } catch (e) {}
    var pool = document.querySelectorAll('div,section,aside,dialog,form,a');
    var vw = window.innerWidth, vh = window.innerHeight, tg = false;
    for (i = 0; i < pool.length && i < 5000; i++) {
      el = pool[i];
      if (el.__tvh) continue;
      var cs = getComputedStyle(el), pos = cs.position;
      if (pos !== 'fixed' && pos !== 'absolute' && pos !== 'sticky') continue;
      if (cs.display === 'none' || cs.visibility === 'hidden') continue;
      var b = el.getBoundingClientRect();
      if (b.width < 40 || b.height < 40) continue;
      var tx = el.textContent || '';
      // ventana "¿Necesitas ayuda con tu cuenta?" / canal de Telegram
      if (tx.length < 1500 && HELP.test(tx)) {
        el.__tvh = 1;
        var cb = findClose(el);
        if (cb) { try { cb.click(); } catch (e) {} }
        hideEl(el);
        tg = true; n++;
        continue;
      }
      // capa invisible a pantalla completa que roba los clics (abre anuncios)
      var z = parseInt(cs.zIndex, 10) || 0;
      if (b.width >= vw * 0.7 && b.height >= vh * 0.7 && z >= 100 && tx.trim().length < 30 &&
          !el.querySelector('video,iframe,input,textarea,select')) {
        var bg = cs.backgroundColor, am = /rgba\(.*,\s*([\d.]+)\)$/.exec(bg);
        var clear = bg === 'transparent' || (am && parseFloat(am[1]) < 0.05) || parseFloat(cs.opacity) < 0.05;
        if (clear || (el.tagName === 'A' && el.hostname && el.hostname !== location.hostname)) { el.__tvh = 1; hideEl(el); n++; }
      }
    }
    if (tg) {
      document.documentElement.style.setProperty('overflow', 'auto', 'important');
      document.body.style.setProperty('overflow', 'auto', 'important');
    }
    return n;
  }
  var lastClean = 0;
  function sched() {
    var now = Date.now(), gap = (now - T.born < 60000) ? 700 : 4000;
    if (now - lastClean < gap) return;
    lastClean = now;
    try { clean(); } catch (e) {}
  }
  T.clean = function () { try { return String(clean()); } catch (e) { return '0'; } };
  [300, 1200, 3000, 6000, 10000, 20000].forEach(function (ms) { setTimeout(sched, ms); });

  /* ---------- elementos seleccionables ---------- */
  function gather() {
    var now = Date.now();
    if (!T.dirty && T.list && now - T.t < 2500) return T.list;
    var out = [], seen = new Set(), i;
    var strong = document.querySelectorAll(STRONG);
    for (i = 0; i < strong.length; i++) {
      var el = strong[i];
      if (el.disabled) continue;
      if (visStyle(el)) { out.push(el); seen.add(el); }
    }
    var all = document.body ? document.body.getElementsByTagName('*') : [];
    for (i = 0; i < all.length && i < 9000; i++) {
      var e = all[i], tn = e.tagName;
      if (seen.has(e) || tn !== tn.toUpperCase()) continue;
      if (tn === 'SCRIPT' || tn === 'STYLE' || tn === 'NOSCRIPT' || tn === 'HTML' || tn === 'BODY') continue;
      if (e.children.length === 0 && tn !== 'IMG' && !(e.textContent || '').trim()) continue;
      var cs = getComputedStyle(e);
      if (cs.cursor !== 'pointer') continue;
      var p = e.parentElement;
      if (p && getComputedStyle(p).cursor === 'pointer') continue;   // solo el más externo
      if (e.querySelector(STRONG)) continue;
      if (cs.visibility !== 'hidden' && cs.display !== 'none') out.push(e);
    }
    T.list = out; T.t = now; T.dirty = false;
    return out;
  }

  function hit(el, b) {
    var vw = window.innerWidth, vh = window.innerHeight;
    var l = Math.max(b.left, 0), r = Math.min(b.right, vw), t = Math.max(b.top, 0), bt = Math.min(b.bottom, vh);
    if (r - l < 2 || bt - t < 2) return true;               // fuera de pantalla: no se puede probar
    var x = (l + r) / 2, y = (t + bt) / 2;
    var o = document.elementFromPoint(x, y);
    return !!o && (o === el || el.contains(o) || o.contains(el));
  }

  /* ---------- resaltado (CSSOM, compatible con CSP) ---------- */
  function clear() {
    var el = T.cur, s = T.saved;
    if (el && el.style && s) {
      ['outline', 'outline-offset', 'box-shadow'].forEach(function (k) {
        if (s[k] && s[k][0]) el.style.setProperty(k, s[k][0], s[k][1]); else el.style.removeProperty(k);
      });
    }
    T.cur = null; T.saved = null;
  }
  function setCur(el) {
    clear();
    T.cur = el;
    if (el.style) {
      var s = {};
      ['outline', 'outline-offset', 'box-shadow'].forEach(function (k) {
        s[k] = [el.style.getPropertyValue(k), el.style.getPropertyPriority(k)];
      });
      T.saved = s;
      el.style.setProperty('outline', '5px solid #FFB020', 'important');
      el.style.setProperty('outline-offset', '3px', 'important');
      el.style.setProperty('box-shadow', '0 0 0 3px rgba(0,0,0,.65), 0 0 22px 6px rgba(255,176,32,.6)', 'important');
    }
    var b = el.getBoundingClientRect();
    if (b.top < 70 || b.bottom > window.innerHeight - 70 || b.left < 0 || b.right > window.innerWidth) {
      try { el.scrollIntoView({ block: 'center', inline: 'nearest' }); } catch (e) { el.scrollIntoView(); }
    }
  }

  function pickCenter() {
    var list = gather(), vw = window.innerWidth, vh = window.innerHeight, best = null, bs = 1e18;
    for (var i = 0; i < list.length; i++) {
      var b = list[i].getBoundingClientRect();
      if (!usable(b) || b.bottom < 0 || b.top > vh || b.right < 0 || b.left > vw) continue;
      var d = Math.abs((b.left + b.right) / 2 - vw / 2) + Math.abs((b.top + b.bottom) / 2 - vh * 0.4) * 1.5;
      if (d < bs && hit(list[i], b)) { bs = d; best = list[i]; }
    }
    return best;
  }

  /* ---------- mover el foco con las flechas ---------- */
  T.move = function (dir, retry) {
    var list = gather(), cur = T.cur, r = null;
    if (cur && !document.contains(cur)) cur = null;
    if (cur) { r = cur.getBoundingClientRect(); if (!usable(r)) cur = null; }
    if (!cur) {
      var f = pickCenter();
      if (!f) return JSON.stringify({ r: 'empty' });
      setCur(f);
      return JSON.stringify({ r: 'ok' });
    }
    var rx = (r.left + r.right) / 2, ry = (r.top + r.bottom) / 2, cand = [];
    for (var i = 0; i < list.length; i++) {
      var el = list[i];
      if (el === cur) continue;
      var b = el.getBoundingClientRect();
      if (!usable(b)) continue;
      var cx = (b.left + b.right) / 2, cy = (b.top + b.bottom) / 2, prim, sec, off;
      if (dir === 'down') {
        if (cy <= ry + 3) continue;
        prim = Math.max(0, b.top - r.bottom) + 0.15 * Math.abs(cy - ry);
        sec = gap(b.left, b.right, r.left, r.right); off = Math.abs(cx - rx);
      } else if (dir === 'up') {
        if (cy >= ry - 3) continue;
        prim = Math.max(0, r.top - b.bottom) + 0.15 * Math.abs(cy - ry);
        sec = gap(b.left, b.right, r.left, r.right); off = Math.abs(cx - rx);
      } else if (dir === 'right') {
        if (cx <= rx + 3) continue;
        prim = Math.max(0, b.left - r.right) + 0.15 * Math.abs(cx - rx);
        sec = gap(b.top, b.bottom, r.top, r.bottom); off = Math.abs(cy - ry);
      } else {
        if (cx >= rx - 3) continue;
        prim = Math.max(0, r.left - b.right) + 0.15 * Math.abs(cx - rx);
        sec = gap(b.top, b.bottom, r.top, r.bottom); off = Math.abs(cy - ry);
      }
      cand.push({ el: el, s: prim + sec * 3 + off * 0.25 });
    }
    cand.sort(function (a, b) { return a.s - b.s; });
    for (var k = 0; k < cand.length && k < 10; k++) {
      if (hit(cand[k].el, cand[k].el.getBoundingClientRect())) { setCur(cand[k].el); return JSON.stringify({ r: 'ok' }); }
    }
    if ((dir === 'down' || dir === 'up') && !retry) {
      var before = window.pageYOffset;
      window.scrollBy(0, (dir === 'down' ? 1 : -1) * window.innerHeight * 0.6);
      if (window.pageYOffset !== before) return T.move(dir, true);
    }
    return JSON.stringify({ r: dir === 'up' ? 'edge' : 'none' });
  };

  /* ---------- pulsar OK ---------- */
  T.activate = function () {
    var el = T.cur;
    if (!el || !document.contains(el)) return JSON.stringify({ r: 'none' });
    var tn = el.tagName, type = (el.type || '').toLowerCase();
    var textInput = tn === 'INPUT' && ['', 'text', 'search', 'email', 'url', 'tel', 'number', 'password'].indexOf(type) >= 0;
    var player = tn === 'IFRAME' || tn === 'VIDEO' || tn === 'EMBED' || tn === 'OBJECT' || tn === 'CANVAS';
    if (textInput || tn === 'TEXTAREA' || tn === 'SELECT' || el.isContentEditable || player) {
      var b = el.getBoundingClientRect();
      return JSON.stringify({ r: 'tap', x: (b.left + b.right) / 2, y: (b.top + b.bottom) / 2, vw: window.innerWidth, player: player });
    }
    el.click();
    return JSON.stringify({ r: 'click' });
  };

  T.scrollBy = function (dy) { window.scrollBy(0, dy); return '1'; };
  T.clear = function () { clear(); return '1'; };

  /* ---------- temporadas y capítulos ---------- */
  var SE1 = /(?:^|[^0-9])(\d{1,2})\s*[x×]\s*(\d{1,3})(?![0-9])/i;
  var SE2 = /(?:^|[^a-z0-9])s\s*0?(\d{1,2})\s*[._: \-]?\s*e\s*0?(\d{1,3})(?![0-9])/i;
  var SE3 = /(?:temporada|season|temp)[\s._\-]*0?(\d{1,2})[\s\S]{0,40}?(?:episodio|episode|capitulo|capítulo|cap|ep)[\s._\-]*0?(\d{1,3})/i;
  var SE4 = /(?:^|[^a-z0-9])t\s*0?(\d{1,2})\s*[._ :\-]?\s*(?:e|ep|cap|c)\s*0?(\d{1,3})(?![0-9])/i;
  var LBL = /^(?:temporada|season|temp\.?|t)\s*0?(\d{1,2})(?:\s*\(\d+\))?$/i;
  var EPONLY = /^(?:episodio|episode|capitulo|capítulo|cap|ep)\.?\s*0?(\d{1,3})(?![0-9])\s*[-–:.·]*\s*(.*)$/i;

  function matchSE(s) { return SE3.exec(s) || SE1.exec(s) || SE2.exec(s) || SE4.exec(s); }
  function cleanTitle(t) {
    return t.replace(/^\s*(?:(?:temporada|season)\s*\d+\s*)?(?:\d{1,2}\s*[x×]\s*\d{1,3}|s\s*\d+\s*e\s*\d+|(?:episodio|episode|capitulo|capítulo|cap|ep)\.?\s*\d+)\s*[-–:.·]*\s*/i, '')
            .replace(/\s+/g, ' ').trim().slice(0, 90);
  }
  function isActive(el) {
    var c = typeof el.className === 'string' ? el.className : '';
    var pc = el.parentElement && typeof el.parentElement.className === 'string' ? el.parentElement.className : '';
    return /(^|\s)(active|current|selected)(\s|$)/i.test(c) || /(^|\s)(active|current|selected)(\s|$)/i.test(pc) ||
      el.getAttribute('aria-selected') === 'true';
  }

  /* Listados tipo "1 - 5" / "1x5" junto al enlace (p.ej. <div class="numerando">1 - 5</div>) */
  var NUMER = /^\s*(\d{1,2})\s*[-–x×]\s*(\d{1,3})\s*$/;
  function numerando(a) {
    var box = a.closest ? a.closest('li,article,tr') : null;
    if (!box) return null;
    var n = box.querySelector('.numerando,.numerando-ep,.epnum,.ep-num,[class*=numerando]');
    return n ? NUMER.exec((n.textContent || '').trim()) : null;
  }

  T.scan = function () {
    var res = { title: document.title, key: '', episodes: [], tabs: [], active: 0 };
    T.seasonEls = {};
    var nodes = document.querySelectorAll('a[href],h1,h2,h3,h4,h5,h6,button,li,span,div,option,summary,p,b,strong');
    var curS = 0, run = 0, activeS = 0, items = [], keyCount = {};
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i], tn = el.tagName;
      if (tn === 'A') {
        var href = el.href;
        if (!/^https?:/i.test(href)) continue;
        var text = (el.textContent || el.getAttribute('title') || el.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim();
        if (!text) { var im = el.querySelector('img'); if (im) text = (im.alt || '').trim(); }
        var m = matchSE(href + ' ' + text.slice(0, 120));
        var s = 0, e = 0, key = '', title = '';
        if (m) {
          s = +m[1]; e = +m[2];
          var mh = matchSE(href);
          key = mh ? href.slice(0, mh.index) : '';
          title = cleanTitle(text);
        } else if ((m = numerando(el))) {
          s = +m[1]; e = +m[2]; title = cleanTitle(text);
        } else {
          var m2 = EPONLY.exec(text);
          var numOnly = /^0?(\d{1,3})$/.exec(text);
          var nmEl = el.closest ? el.closest('li,article') : null;
          var nm = nmEl ? nmEl.querySelector('.numerando') : null;
          var nmm = nm ? /(\d{1,2})\s*[-–x]\s*(\d{1,3})/.exec(nm.textContent || '') : null;
          if (nmm) { s = +nmm[1]; e = +nmm[2]; title = text.slice(0, 90); }
          else if (m2) { e = +m2[1]; title = (m2[2] || '').trim().slice(0, 90); }
          else if (numOnly && /episod|capitul|[\/\-_]ep/i.test(href)) { e = +numOnly[1]; }
          if (e > 0 && s === 0) s = (run >= 2 && activeS) ? activeS : curS;
        }
        if (s > 0 && e > 0) {
          items.push({ s: s, e: e, t: title, u: href.split('#')[0], k: key });
          keyCount[key] = (keyCount[key] || 0) + 1;
          run = 0;
        }
      } else {
        var tx = tn === 'OPTION' ? el.textContent : (el.children.length <= 1 ? el.textContent : '');
        if (!tx || tx.length > 30) continue;
        tx = tx.replace(/\s+/g, ' ').trim();
        var lm = LBL.exec(tx);
        if (!lm) continue;
        var n = +lm[1];
        curS = n; run++;
        if (!T.seasonEls[n]) T.seasonEls[n] = el;
        if (isActive(el)) activeS = n;
      }
    }
    var mainKey = '', best = -1;
    Object.keys(keyCount).forEach(function (k) { if (k !== '' && keyCount[k] > best) { best = keyCount[k]; mainKey = k; } });
    var seen = {};
    items.forEach(function (it) {
      if (mainKey !== '' && it.k !== mainKey && it.k !== '') return;
      if (seen[it.u]) return;
      seen[it.u] = 1;
      res.episodes.push({ s: it.s, e: it.e, t: it.t, u: it.u });
    });
    res.key = mainKey;
    res.active = activeS;
    res.tabs = Object.keys(T.seasonEls).map(Number).sort(function (a, b) { return a - b; });
    return JSON.stringify(res);
  };

  T.selectSeason = function (n) {
    var el = T.seasonEls[n];
    if (!el) return 'no';
    if (el.tagName === 'OPTION') {
      var sel = el.parentNode;
      while (sel && sel.tagName !== 'SELECT') sel = sel.parentNode;
      if (sel) {
        sel.value = el.value;
        sel.dispatchEvent(new Event('input', { bubbles: true }));
        sel.dispatchEvent(new Event('change', { bubbles: true }));
        return 'ok';
      }
    }
    ['mousedown', 'mouseup', 'click'].forEach(function (t) {
      el.dispatchEvent(new MouseEvent(t, { bubbles: true, cancelable: true, view: window }));
    });
    return 'ok';
  };

  /* ---------- resalta el reproductor para que un OK lo inicie ---------- */
  T.focusPlayer = function () {
    var c = document.querySelectorAll('iframe,video'), best = null, ba = 0;
    for (var i = 0; i < c.length; i++) {
      var b = c[i].getBoundingClientRect();
      if (b.width < 280 || b.height < 150 || !visStyle(c[i])) continue;
      if (b.width * b.height > ba) { ba = b.width * b.height; best = c[i]; }
    }
    if (!best) return JSON.stringify({ r: 'none' });
    T.dirty = true;
    setCur(best);
    return JSON.stringify({ r: 'ok' });
  };

  /* ---------- lista de todos los enlaces (plan B) ---------- */
  T.links = function () {
    var out = [], seen = {}, as = document.querySelectorAll('a[href]');
    for (var i = 0; i < as.length && out.length < 300; i++) {
      var a = as[i], h = a.href;
      if (!/^https?:/i.test(h) || seen[h.split('#')[0]]) continue;
      var b = a.getBoundingClientRect();
      if (b.width < 2 || b.height < 2) continue;
      var t = (a.innerText || a.getAttribute('aria-label') || a.title || '').replace(/\s+/g, ' ').trim();
      if (!t) { var im = a.querySelector('img'); if (im) t = (im.alt || '').trim(); }
      if (t.length < 2) continue;
      seen[h.split('#')[0]] = 1;
      out.push({ t: t.slice(0, 90), u: h });
    }
    return JSON.stringify(out);
  };

  /* ---------- orden al reproductor (la recibe el agente de cada marco) ---------- */
  T.player = function (cmd, arg) {
    window.postMessage({ __tv: 1, cmd: cmd, arg: arg }, '*');
    return '1';
  };

  /* ---------- modo cine: el reproductor ocupa toda la pantalla (sin pedir pantalla completa) ---------- */
  T.cineSaved = null;
  T.cine = function (on) {
    if (!on) {
      if (T.cineSaved) {
        T.cineSaved.forEach(function (it) {
          if (it[1] === null) it[0].removeAttribute('style'); else it[0].setAttribute('style', it[1]);
        });
        T.cineSaved = null;
      }
      return JSON.stringify({ r: 'off' });
    }
    if (T.cineSaved) return JSON.stringify({ r: 'on' });
    var c = document.querySelectorAll('iframe,video'), best = null, ba = 0, i;
    for (i = 0; i < c.length; i++) {
      var b = c[i].getBoundingClientRect();
      if (b.width < 280 || b.height < 150 || !visStyle(c[i])) continue;
      if (b.width * b.height > ba) { ba = b.width * b.height; best = c[i]; }
    }
    if (!best) return JSON.stringify({ r: 'none' });
    clear();
    var saved = [];
    var p;
    for (p = best.parentElement; p && p !== document.documentElement; p = p.parentElement) {   // quita lo que atrapa a "fixed"
      saved.push([p, p.getAttribute('style')]);
      ['transform', 'filter', 'will-change', 'contain', 'perspective', 'clip-path'].forEach(function (k) {
        p.style.setProperty(k, 'none', 'important');
      });
      p.style.setProperty('overflow', 'visible', 'important');
    }
    saved.push([best, best.getAttribute('style')]);
    saved.push([document.documentElement, document.documentElement.getAttribute('style')]);
    var css = { position: 'fixed', top: '0', left: '0', width: '100vw', height: '100vh', 'max-width': 'none',
      'max-height': 'none', 'z-index': '2147483647', background: '#000', margin: '0', border: '0', transform: 'none' };
    Object.keys(css).forEach(function (k) { best.style.setProperty(k, css[k], 'important'); });
    document.documentElement.style.setProperty('overflow', 'hidden', 'important');
    T.cineSaved = saved;
    return JSON.stringify({ r: 'on' });
  };

  /* ---------- diagnóstico: resumen de la página para afinar la detección ---------- */
  T.diag = function () {
    var o = [], i;
    o.push('URL: ' + location.href);
    o.push('Título: ' + document.title);
    o.push('Ventana: ' + innerWidth + 'x' + innerHeight + '  dpr=' + window.devicePixelRatio);
    var fr = document.getElementsByTagName('iframe');
    o.push('Iframes (' + fr.length + '):');
    for (i = 0; i < fr.length && i < 10; i++) {
      var fb = fr[i].getBoundingClientRect();
      o.push('  ' + (fr[i].src || '(sin src)').slice(0, 110) + '  ' + Math.round(fb.width) + 'x' + Math.round(fb.height));
    }
    o.push('Videos en la página: ' + document.getElementsByTagName('video').length);
    try {
      var sc = JSON.parse(T.scan());
      o.push('Capítulos detectados: ' + sc.episodes.length + '  key=' + sc.key + '  pestañas=' + sc.tabs.join(','));
      sc.episodes.slice(0, 6).forEach(function (e) { o.push('  T' + e.s + 'E' + e.e + ' ' + e.t + ' ' + e.u.slice(0, 80)); });
    } catch (e) { o.push('scan() falló: ' + e); }
    o.push('Enlaces de muestra:');
    var as = document.querySelectorAll('a[href]'), n = 0;
    for (i = 0; i < as.length && n < 25; i++) {
      var t = (as[i].textContent || '').replace(/\s+/g, ' ').trim();
      if (t.length < 2) continue;
      o.push('  ' + t.slice(0, 40) + ' -> ' + as[i].getAttribute('href').slice(0, 70));
      n++;
    }
    o.push('Estructura:');
    function outline(el, depth, pad) {
      if (depth > 3 || o.length > 170) return;
      var kids = el.children;
      for (var k = 0; k < kids.length && k < 8; k++) {
        var c = kids[k], tn = c.tagName.toLowerCase();
        if (tn === 'script' || tn === 'style' || tn === 'link' || tn === 'meta') continue;
        var cls = (typeof c.className === 'string' && c.className) ? '.' + c.className.trim().split(/\s+/).slice(0, 3).join('.') : '';
        o.push(pad + tn + (c.id ? '#' + c.id : '') + cls);
        outline(c, depth + 1, pad + '  ');
      }
    }
    if (document.body) outline(document.body, 0, '  ');
    return o.join('\n');
  };


  /* ---------- sondeo: ¿cómo son las URLs de los capítulos de este sitio? ---------- */
  T.probe = function () {
    var segs = location.pathname.split('/').filter(Boolean);
    if (!segs.length) return '0';
    var slug = segs[segs.length - 1];
    var noYear = slug.replace(/-(19|20)\d\d$/, '');
    var slugs = noYear === slug ? [slug] : [noYear, slug];
    var dirs = ['episodios', 'episodes', 'episodio', 'episode', 'capitulo', 'ver'];
    var fmts = [
      ['{slug}-1x1', '{slug}-{s}x{e}'],
      ['{slug}-temporada-1-capitulo-1', '{slug}-temporada-{s}-capitulo-{e}'],
      ['{slug}-temporada-1-episodio-1', '{slug}-temporada-{s}-episodio-{e}'],
      ['{slug}-s01e01', '{slug}-s{s2}e{e2}']
    ];
    var cands = [];
    fmts.forEach(function (f) {
      dirs.forEach(function (d) {
        slugs.forEach(function (sl) {
          cands.push({
            u: location.origin + '/' + d + '/' + f[0].replace('{slug}', sl) + '/',
            t: location.origin + '/' + d + '/' + f[1].replace('{slug}', sl) + '/'
          });
        });
      });
    });
    var i = 0;
    (function next() {
      if (i >= cands.length) { try { TVBridge.probeDone(''); } catch (e) {} return; }
      var c = cands[i++];
      fetch(c.u, { credentials: 'include', redirect: 'follow' }).then(function (r) {
        var same = r.url.replace(/\/+$/, '') === c.u.replace(/\/+$/, '');
        if (!(r.ok && same)) { next(); return; }
        return r.text().then(function (t) {
          if (t.length > 3000 && !/p[aá]gina no encontrada|error 404|not found/i.test(t.slice(0, 6000))) {
            try { TVBridge.probeDone(c.t); } catch (e) {}
          } else next();
        });
      }).catch(function () { next(); });
    })();
    return String(cands.length);
  };

})();
