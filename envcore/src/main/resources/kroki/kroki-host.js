// kroki-host.js - envapp icinde Kroki'ye masaustu dosya erisimi saglar.
// Kroki, Claude masaustu uygulamasinda window.claude.use('desktop') ile fs/shell/permissions arayuzu bekler.
// Bu katman ayni arayuzu Java tarafindaki window.krokiHost kopru nesnesine baglar. Kopru sayfa yuklenince eklenir;
// use('desktop') kopru gelene kadar bekler. Her kopru cagrisi {"ok":true,"value":...} ya da {"ok":false,"error":...} JSON doner.
(function () {
  'use strict';
  var host = function () { return window.krokiHost || null; };
  var waitHost = function (ms) {
    return new Promise(function (resolve) {
      var t0 = Date.now();
      (function poll() {
        if (host()) { resolve(host()); return; }
        if (Date.now() - t0 > ms) { resolve(null); return; }
        setTimeout(poll, 50);
      })();
    });
  };
  var call = function (fn) {
    return new Promise(function (resolve, reject) {
      try {
        var h = host();
        if (!h) { throw new Error('envapp dosya köprüsü hazır değil'); }
        var r = JSON.parse(String(fn(h)));
        if (!r.ok) { var e = new Error(r.error || 'bilinmeyen hata'); if (r.code) { e.code = r.code; } throw e; }
        resolve(r.value);
      } catch (e) { reject(e); }
    });
  };
  var toB64 = function (data) {
    var u8 = data instanceof Uint8Array ? data : new Uint8Array(data);
    var s = '';
    for (var i = 0; i < u8.length; i += 0x8000) { s += String.fromCharCode.apply(null, u8.subarray(i, i + 0x8000)); }
    return btoa(s);
  };
  var fromB64 = function (b64) {
    var bin = atob(b64), u8 = new Uint8Array(bin.length);
    for (var i = 0; i < bin.length; i++) { u8[i] = bin.charCodeAt(i); }
    return u8;
  };
  var fs = {
    mkdir: function (p) { return call(function (h) { return h.mkdir(String(p)); }); },
    exists: function (p) { return call(function (h) { return h.exists(String(p)); }); },
    stat: function (p) { return call(function (h) { return h.stat(String(p)); }); },
    readdir: function (p) { return call(function (h) { return h.readdir(String(p)); }); },
    readFile: function (p, enc) {
      if (enc) { return call(function (h) { return h.readText(String(p)); }); }
      return call(function (h) { return h.readBase64(String(p)); }).then(fromB64);
    },
    writeFile: function (p, data) {
      if (typeof data === 'string') { return call(function (h) { return h.writeText(String(p), data); }); }
      var b64 = toB64(data);
      return call(function (h) { return h.writeBase64(String(p), b64); });
    }
  };
  var granted = function (names) { var m = {}; (names || []).forEach(function (n) { m[n] = 'granted'; }); return Promise.resolve(m); };
  var api = {
    fs: fs,
    permissions: { state: function () { return Promise.resolve('granted'); }, request: granted, manage: function () { return Promise.resolve(); } },
    shell: { showItemInFolder: function (p) { return call(function (h) { return h.showInFolder(String(p)); }); } },
    app: { dock: { setIcon: function () { return Promise.resolve(); } } }
  };
  window.claude = {
    use: function (name) {
      if (name !== 'desktop') { return Promise.resolve(null); }
      return waitHost(8000).then(function (h) { return h ? api : null; });
    }
  };
  // JavaFX WebKit'te DecompressionStream yok; sıkıştırılmış draw.io dosyalarını açmak için Java'ya yaptır.
  if (typeof window.DecompressionStream === 'undefined' && typeof window.TransformStream !== 'undefined') {
    window.DecompressionStream = function (format) {
      var parts = [];
      return new TransformStream({
        transform: function (chunk) { parts.push(chunk instanceof Uint8Array ? chunk : new Uint8Array(chunk)); },
        flush: function (ctrl) {
          var n = 0, o = 0;
          parts.forEach(function (p) { n += p.length; });
          var all = new Uint8Array(n);
          parts.forEach(function (p) { all.set(p, o); o += p.length; });
          var h = host();
          if (!h) { throw new Error('envapp dosya köprüsü hazır değil'); }
          var r = JSON.parse(String(h.inflate(String(format), toB64(all))));
          if (!r.ok) { throw new Error(r.error || 'sıkıştırma açılamadı'); }
          ctrl.enqueue(fromB64(r.value));
        }
      });
    };
  }
  // JavaFX WebKit'te KeyboardEvent.key ve .code boş geliyor, yalnız keyCode dolu. Kroki kısayolları
  // ev.key'e baktığı için boş kaldığında keyCode'dan türetilir (Türkçe harf ve noktalama 'Unidentified' kalır).
  (function () {
    var KE = window.KeyboardEvent && window.KeyboardEvent.prototype;
    if (!KE) { return; }
    var named = { 8: 'Backspace', 9: 'Tab', 13: 'Enter', 16: 'Shift', 17: 'Control', 18: 'Alt', 20: 'CapsLock', 27: 'Escape',
      32: ' ', 33: 'PageUp', 34: 'PageDown', 35: 'End', 36: 'Home', 37: 'ArrowLeft', 38: 'ArrowUp', 39: 'ArrowRight',
      40: 'ArrowDown', 45: 'Insert', 46: 'Delete', 106: '*', 107: '+', 109: '-', 110: '.', 111: '/' };
    var codes = { 8: 'Backspace', 9: 'Tab', 13: 'Enter', 16: 'ShiftLeft', 17: 'ControlLeft', 18: 'AltLeft', 20: 'CapsLock',
      27: 'Escape', 32: 'Space', 33: 'PageUp', 34: 'PageDown', 35: 'End', 36: 'Home', 37: 'ArrowLeft', 38: 'ArrowUp',
      39: 'ArrowRight', 40: 'ArrowDown', 45: 'Insert', 46: 'Delete', 106: 'NumpadMultiply', 107: 'NumpadAdd',
      109: 'NumpadSubtract', 110: 'NumpadDecimal', 111: 'NumpadDivide', 187: 'Equal', 189: 'Minus' };
    var keyOf = function (e) {
      var c = e.keyCode;
      if (e.type === 'keypress' && e.charCode) { return String.fromCharCode(e.charCode); }
      if (c >= 65 && c <= 90) { var ch = String.fromCharCode(c); return e.shiftKey ? ch : ch.toLowerCase(); }
      if (c >= 48 && c <= 57 && !e.shiftKey) { return String(c - 48); }
      if (c >= 96 && c <= 105) { return String(c - 96); }
      if (c >= 112 && c <= 123) { return 'F' + (c - 111); }
      if (c === 187) { return e.shiftKey ? '+' : '='; }
      if (c === 189) { return e.shiftKey ? '_' : '-'; }
      return named[c] || 'Unidentified';
    };
    var codeOf = function (e) {
      var c = e.keyCode;
      if (c >= 65 && c <= 90) { return 'Key' + String.fromCharCode(c); }
      if (c >= 48 && c <= 57) { return 'Digit' + (c - 48); }
      if (c >= 96 && c <= 105) { return 'Numpad' + (c - 96); }
      if (c >= 112 && c <= 123) { return 'F' + (c - 111); }
      return codes[c] || '';
    };
    var patch = function (prop, derive) {
      var d = Object.getOwnPropertyDescriptor(KE, prop);
      if (d && (!d.get || !d.configurable)) { return; }
      var orig = d && d.get;
      Object.defineProperty(KE, prop, {
        configurable: true, enumerable: true,
        get: function () { var v = orig ? orig.call(this) : undefined; return v ? v : derive(this); }
      });
    };
    patch('key', keyOf);
    patch('code', codeOf);
  })();
  window.addEventListener('error', function (ev) {
    var h = host();
    if (h) { try { h.log('JS hata: ' + ev.message + ' @' + ev.lineno + ':' + ev.colno); } catch (e) { } }
  });
})();
