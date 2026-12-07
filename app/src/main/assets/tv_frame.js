/* Agente que corre en TODOS los marcos (incluido el reproductor dentro del iframe):
   - recibe órdenes (pausa, adelantar…) por postMessage
   - recuerda la posición y avisa cuando termina el capítulo
   - pulsa "Omitir anuncio" y oculta capas de publicidad */
(function () {
  'use strict';
  if (window.__tvf) return;
  window.__tvf = 1;

  var subsOn = false;           // los subtítulos siempre arrancan apagados
  var CAP_SEL = '.jw-captions,.jw-text-track-container,.jw-text-track-cue,.vjs-text-track-display,.plyr__captions,' +
    '.plyr__caption,.mejs__captions-layer,.mejs-captions-layer,.shaka-text-container,.fp-subtitle,.clappr-captions';
  function bridge() { try { return window.TVBridge || null; } catch (e) { return null; } }

  var vid = null, lastTick = 0, resumed = false, ended = false, born = Date.now();

  function bestVideo() {
    var vs = document.getElementsByTagName('video'), best = null, ba = -1, i;
    for (i = 0; i < vs.length; i++) {
      var r = vs[i].getBoundingClientRect(), a = r.width * r.height;
      if (a > ba) { ba = a; best = vs[i]; }
    }
    return best;
  }
  function isMain(v) {                       // los anuncios suelen durar menos de 2 minutos
    var d = v.duration;
    return !(isFinite(d) && d > 0 && d < 120);
  }
  function report(force) {
    var v = vid; if (!v) return;
    var now = Date.now();
    if (!force && now - lastTick < 1000) return;
    lastTick = now;
    var d = v.duration, t = v.currentTime || 0, br = bridge();
    if (br && isFinite(d) && d >= 120) { try { br.tick(t, d, !v.paused && !v.ended); } catch (e) {} }
  }
  function forceOff() {
    var br = bridge();
    try { return !!(br && br.forceSubsOff()); } catch (e) { return false; }
  }
  /* Subtítulos: apagados por defecto (solo mientras se reproduce un capítulo); se pueden activar desde el menú */
  function applySubs() {
    if (!subsOn && !forceOff()) return;
    var vs = document.getElementsByTagName('video'), i, k;
    for (i = 0; i < vs.length; i++) {
      var tt = vs[i].textTracks;
      if (!tt) continue;
      var chosen = -1;
      if (subsOn) {                                   // prefiere español / latino
        for (k = 0; k < tt.length; k++) {
          if (tt[k].kind !== 'subtitles' && tt[k].kind !== 'captions') continue;
          var lang = ((tt[k].language || '') + ' ' + (tt[k].label || '')).toLowerCase();
          var es = /(^|\W)(es|spa|esp|lat|span)/.test(lang);
          if (chosen < 0 || es) chosen = k;
          if (es) break;
        }
      }
      for (k = 0; k < tt.length; k++) {
        if (tt[k].kind !== 'subtitles' && tt[k].kind !== 'captions') continue;
        var want = (k === chosen) ? 'showing' : 'disabled';
        if (tt[k].mode !== want) { try { tt[k].mode = want; } catch (e) {} }
      }
    }
    var els = document.querySelectorAll(CAP_SEL);       // capas de subtítulos propias del reproductor
    for (i = 0; i < els.length; i++) {
      var el = els[i];
      try {
        if (!subsOn) {
          if (el.__tvsub === undefined) el.__tvsub = el.style.getPropertyValue('display') || '';
          el.style.setProperty('display', 'none', 'important');
        } else if (el.__tvsub !== undefined) {
          if (el.__tvsub) el.style.setProperty('display', el.__tvsub); else el.style.removeProperty('display');
          delete el.__tvsub;
        }
      } catch (e) {}
    }
  }
  function buffering(v, on) {
    var br = bridge();
    if (!br || !isMain(v)) return;
    try { br.buffering(on); } catch (e) {}
  }
  function tryResume(v) {
    if (resumed) return;
    var d = v.duration;
    if (!isFinite(d) || d < 120) return;
    var br = bridge(); if (!br) return;
    resumed = true;
    var p = 0; try { p = br.position(); } catch (e) {}
    if (p > 15 && p < d - 45) { try { v.currentTime = p; br.resumed(p); } catch (e) {} }
  }
  function clickPlay() {
    var sel = '.vjs-big-play-button,.jw-icon-display,.jw-display-icon-container,.plyr__control--overlaid,' +
      '.play-button,.btn-play,.fp-play,.ytp-large-play-button,[aria-label*="Play" i],[aria-label*="Reproducir" i],button[title*="Play" i]';
    var e = document.querySelector(sel);
    if (e) { try { e.click(); } catch (x) {} }
  }
  function autoplay(v) {
    var br = bridge(), want = false;
    try { want = !!(br && br.autoplay()); } catch (e) {}
    if (!want || v.__tvap) return;
    v.__tvap = 1;
    var tries = 0;
    var iv = setInterval(function () {
      tries++;
      if (!v.paused || tries > 8) { clearInterval(iv); return; }
      try { var pr = v.play(); if (pr && pr.catch) pr.catch(function () { clickPlay(); }); } catch (e) { clickPlay(); }
    }, 900);
  }
  function attach(v) {
    vid = v; resumed = false; ended = false;
    if (v.__tvf) return;
    v.__tvf = 1;
    v.addEventListener('timeupdate', function () { if (v === vid) report(false); });
    v.addEventListener('play', function () { if (v === vid) report(true); });
    v.addEventListener('pause', function () { if (v === vid) report(true); });
    v.addEventListener('seeked', function () { if (v === vid) report(true); });
    try { v.textTracks.addEventListener('addtrack', applySubs); } catch (e) {}
    v.addEventListener('loadedmetadata', applySubs);
    v.addEventListener('waiting', function () { if (v === vid) buffering(v, true); });
    v.addEventListener('stalled', function () { if (v === vid) buffering(v, true); });
    v.addEventListener('playing', function () { if (v === vid) buffering(v, false); });
    v.addEventListener('canplaythrough', function () { if (v === vid) buffering(v, false); });
    v.addEventListener('pause', function () { if (v === vid) buffering(v, false); });
    v.addEventListener('loadedmetadata', function () { if (v === vid) tryResume(v); });
    v.addEventListener('durationchange', function () { if (v === vid) tryResume(v); });
    v.addEventListener('playing', function () { if (v === vid) { ended = false; tryResume(v); } });
    v.addEventListener('ended', function () {
      var br = bridge(), d = v.duration;
      if (v === vid && !ended && br && isFinite(d) && d >= 120) { ended = true; try { br.ended(); } catch (e) {} }
    });
    tryResume(v);
    autoplay(v);
  }

  /* ---- publicidad dentro del reproductor ---- */
  var SKIP = /^(omitir|saltar|skip)( el)?( anuncio| publicidad| ad| ads)?\s*[»›>]*$/i;
  function skipAd() {
    var c = document.querySelectorAll('.videoAdUiSkipButton,.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.jw-skip,' +
      '.vjs-skip-button,[class*="skip-ad"],[class*="skipAd"],[id*="skip-ad"],button,div[role=button]');
    for (var i = 0; i < c.length; i++) {
      var t = (c[i].textContent || '').replace(/\s+/g, ' ').trim();
      if (t && t.length < 30 && SKIP.test(t) && c[i].offsetParent !== null) { try { c[i].click(); } catch (e) {} return; }
    }
  }
  var AD_SEL = 'ins.adsbygoogle,.adsbygoogle,[id^="google_ads"],[id*="div-gpt-ad"],[class~="ad"],[class~="ads"],' +
    '[class~="advert"],[class~="advertisement"],[class~="ad-banner"],[class~="banner-ad"],[id~="ads"],[id^="ad-"],[id^="ads-"],' +
    'iframe[src*="doubleclick"],iframe[src*="googlesyndication"],iframe[src*="adsterra"],iframe[src*="exoclick"],iframe[src*="popads"]';
  function hide(el) {
    try {
      el.style.setProperty('display', 'none', 'important');
      el.style.setProperty('pointer-events', 'none', 'important');
    } catch (e) {}
  }
  function cleanFrame() {
    try {
      var ads = document.querySelectorAll(AD_SEL), i;
      for (i = 0; i < ads.length; i++) {
        var el = ads[i];
        if (!el.__tvh && !el.querySelector('video')) { el.__tvh = 1; hide(el); }
      }
      var as = document.querySelectorAll('a[href]');          // enlace invisible a pantalla completa (abre anuncios)
      for (var j = 0; j < as.length; j++) {
        var a = as[j];
        if (a.__tvh || !a.hostname || a.hostname === location.hostname) continue;
        var cs = getComputedStyle(a);
        if (cs.position !== 'fixed' && cs.position !== 'absolute') continue;
        var b = a.getBoundingClientRect();
        if (b.width >= innerWidth * 0.6 && b.height >= innerHeight * 0.6 && !a.querySelector('video')) { a.__tvh = 1; hide(a); }
      }
    } catch (e) {}
  }

  /* ---- órdenes desde la página principal (se reenvían a los iframes hijos) ---- */
  window.addEventListener('message', function (e) {
    var d = e.data;
    if (!d || d.__tv !== 1) return;
    var fr = document.getElementsByTagName('iframe');
    for (var i = 0; i < fr.length; i++) { try { fr[i].contentWindow.postMessage(d, '*'); } catch (x) {} }
    if (d.cmd === 'subs') { subsOn = !!d.arg; applySubs(); return; }
    var v = vid || bestVideo();
    if (!v || !isMain(v)) return;
    try {
      switch (d.cmd) {
        case 'toggle':
          if (v.paused) { var p = v.play(); if (p && p.catch) p.catch(function () {}); } else v.pause();
          break;
        case 'play': { var p2 = v.play(); if (p2 && p2.catch) p2.catch(function () {}); break; }
        case 'pause': v.pause(); break;
        case 'seek':
          v.currentTime = Math.max(0, Math.min((isFinite(v.duration) ? v.duration : 1e9) - 1, v.currentTime + (d.arg || 0)));
          break;
        case 'vol': v.muted = false; v.volume = Math.max(0, Math.min(1, v.volume + (d.arg || 0))); break;
        case 'speed': v.playbackRate = d.arg || 1; break;
      }
    } catch (x) {}
    if (v === vid) report(true);
  });

  setInterval(function () {
    var v = bestVideo();
    if (v && v !== vid) attach(v);
    skipAd();
    applySubs();
    if (Date.now() - born < 45000) cleanFrame();
  }, 1000);
})();
