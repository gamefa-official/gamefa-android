/*
 * The Persian dub from the TV's own speakers, where the TV has no Gamefa app that speaks itself: Samsung, LG and VIDAA TVs show
 * the phone's page (/tv), and the page does it (F323, support #1879 #2128: "the other app's dub came from my Samsung TV").
 * The same questions the Android TV app asks (its TvVoice.kt): /tv/voice waits for the next voice, /tv/voice/ahead brings the
 * likely next ones before their turn.
 *
 * Through the browser's own mixer (Web Audio), never an <audio> element: those TVs play an element with the one player that is
 * showing the HDMI input, and the game's picture would go (it did on some Android TVs, 1.0.19). Nothing is opened before the phone
 * says that its player chose the TV's speakers (tv.json's `voice`), and nothing asked for before this TV has shown that it can play
 * a voice: the phone speaks itself while no TV asks. Plain ES5: LG's webOS 3 has Chromium 38.
 */
(function () {
  "use strict";
  var ua = navigator.userAgent || "";
  // (Android TV's app gives its page a VITTV object and speaks itself; the phone's own viewer and a computer never ask)
  if (window.VITTV || /android/i.test(ua) || !/tizen|web0s|webos|netcast|vidaa|hisense/i.test(ua)) return;
  // (the page for LG's own browser has its own voices)
  try { if (window.parent !== window && window.parent.gfLg) return; } catch (e) {}
  var AC = window.AudioContext || window.webkitAudioContext;
  if (!AC) return;

  var key = (location.search.match(/[?&]t=([^&]*)/) || [])[1] || "";
  var run = Math.random().toString(36).slice(2, 12);
  var KEEP = 16;                 // (as many as the phone counts: tv_voice.rs KEEP_AHEAD)
  var ctx = null, wanted = false, can = false, why = "not wanted";
  var last = 0, lastAt = 0;      // the last voice's number (the phone's numbers only grow), and when it came
  var kept = {}, names = [];     // voices here before their turn
  var queue = [], now = null, cameAt = 0, played = 0;

  // ---- can this TV do it? (a tenth of a second of AAC, as the voices are; decoded, never played)
  var TINY = "AAAAHGZ0eXBNNEEgAAACAE00QSBpc29taXNvMgAAAwttb292AAAAbG12aGQAAAAAAAAAAAAAAAAAAAPoAAAAeAABAAABAAAAAAAAAAAAAAAAAQAAAAAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAACAAACNXRyYWsAAABcdGtoZAAAAAMAAAAAAAAAAAAAAAEAAAAAAAAAeAAAAAAAAAAAAAAAAQEAAAAAAQAAAAAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAAAAACRlZHRzAAAAHGVsc3QAAAAAAAAAAQAAAHgAAAQAAAEAAAAAAa1tZGlhAAAAIG1kaGQAAAAAAAAAAAAAAAAAAF3AAAAPQFXEAAAAAAAtaGRscgAAAAAAAAAAc291bgAAAAAAAAAAAAAAAFNvdW5kSGFuZGxlcgAAAAFYbWluZgAAABBzbWhkAAAAAAAAAAAAAAAkZGluZgAAABxkcmVmAAAAAAAAAAEAAAAMdXJsIAAAAAEAAAEcc3RibAAAAGpzdHNkAAAAAAAAAAEAAABabXA0YQAAAAAAAAABAAAAAAAAAAAAAQAQAAAAAF3AAAAAAAA2ZXNkcwAAAAADgICAJQABAASAgIAXQBUAAAAAAH/yAAB/8gWAgIAFEwhW5QAGgICAAQIAAAAgc3R0cwAAAAAAAAACAAAAAwAABAAAAAABAAADQAAAABxzdHNjAAAAAAAAAAEAAAABAAAABAAAAAEAAAAkc3RzegAAAAAAAAAAAAAABAAAAMcAAADHAAAAtAAAAFgAAAAUc3RjbwAAAAAAAAABAAADNwAAABpzZ3BkAQAAAHJvbGwAAAACAAAAAf//AAAAHHNiZ3AAAAAAcm9sbAAAAAEAAAAEAAAAAQAAAGJ1ZHRhAAAAWm1ldGEAAAAAAAAAIWhkbHIAAAAAAAAAAG1kaXJhcHBsAAAAAAAAAAAAAAAALWlsc3QAAAAlqXRvbwAAAB1kYXRhAAAAAQAAAABMYXZmNjAuMTYuMTAwAAAACGZyZWUAAAKibWRhdN4CAExhdmM2MC4zMS4xMDIAAnSpWqqETSEHRPw5rNzxnHx1F7mqiZEknKHXJNQEyXsri3jbmmnqZnqnYtNr+jnJXPMf/z/t8jd1ovmePbbjvVfSuU71x3bspyrG4qsz2NxVhsTVU1VNVSlVGx0a2UqlKpSqUqlKpSqUmlKpSaUmiSiSiSiSiSiSiSiSiSgSiSiSiSiQiSiSiSiSiSiSiSiSiSiSiSiSiSiSooooooooooooooooooooooooooooooooooooouABKJraCnOyyXtkuxVlPX/1/9vjrV3py3d/2//s/+fxxxetXd6/+n/9n/z+OtavWpd/+P/7P/t7dau9Xd6DX5VLmOBISEnAmZR76QavTTyDEojKKicUTiicUfKcD6Uc3MB9Pp8pwPpR8tkIA3azfL5HAGvXu+XNzEABu53aGHkZl0OefABKBoWUczKPkKPkyj5fICij5fICij5fIDXR8tk4AooN/P3bxsnHf7faC2wds/CbZBgYGBgYGBgYGBgYGBgZEbBiSKhwASSbtsl2Kslh1kfX/9n/2+uNXetXc/6f/3P/b444u+Lucf9v/7n/n7ccXetXLCl5Wvpxh4cwjMMTKOL1Hyeo+TKPkwUD5fJgoHy+TAY3y+TEgxh8vlFMifz8+oA54sCBcdOn90afTmEZhiYaJhonjfJ4fLWi/nq1zP5/z16z+f85yD+fo885h6MHPxozWP5+7TqiUmrU60JOE9GuOt/J/J/LWfy+B/L+R/L+XwH8uga+E5hwASCbtsvycD4Pn/4f88JIALOLO6TRtjsvawYxE5X8v3kTT8/3ge/8APD8APD8AA8PwPD8AA8PrOv5Af/rP/1gH/6z/9Z/+sA//Wf/rP/1gB/+s//Wf9Z0zg==";
  function bytes(s) {
    var t = atob(s), b = new Uint8Array(t.length);
    for (var i = 0; i < t.length; i++) b[i] = t.charCodeAt(i);
    return b.buffer;
  }
  function decode(buf, done) {
    var over = false;
    function end(a) { if (!over) { over = true; done(a); } }
    try {
      var p = ctx.decodeAudioData(buf, function (a) { end(a); }, function () { end(null); });
      if (p && p["catch"]) p["catch"](function () { end(null); });
    } catch (e) { end(null); }
    setTimeout(function () { end(null); }, 4000);
  }
  function wake() { try { var p = ctx.resume && ctx.resume(); if (p && p["catch"]) p["catch"](function () {}); } catch (e) {} }
  function open() {
    try { ctx = new AC(); } catch (e) { why = "no context"; return; }
    decode(bytes(TINY), function (a) {
      if (!a || !a.duration) { why = "no AAC"; return; }
      decoded = true;
      why = "asleep";
      clock();
      ask();
      ahead();
    });
  }
  // (a context that waits for a key press, or whose clock stands still, would swallow the voices)
  var decoded = false, t0 = -1;
  function clock() {
    if (!wanted) { can = false; t0 = -1; return setTimeout(clock, 1000); }
    if (ctx.state && ctx.state !== "running") wake();
    var t = ctx.currentTime;
    can = decoded && (!ctx.state || ctx.state === "running") && t0 >= 0 && t > t0;
    why = can ? "" : "asleep";
    t0 = t;
    setTimeout(clock, can ? 2000 : 700);
  }
  function may() { return wanted && can && !document.hidden && !document.webkitHidden; }

  // ---- the phone
  function get(url, done) {
    var x = new XMLHttpRequest(), over = false;
    function end(s) { if (!over) { over = true; done(s, s === 200 ? x.response : null, x); } }
    try {
      x.open("GET", url + "&r=" + run + "&t=" + key, true);
      x.responseType = "arraybuffer";
      x.timeout = 9000;
      x.onload = function () { end(x.status); };
      x.onerror = x.ontimeout = x.onabort = function () { end(0); };
      x.send();
    } catch (e) { end(0); }
  }
  function pause(s) { return s === 200 || s === 204 ? 0 : s === 404 ? 60000 : 3000; }
  function head(x, n) { try { return x.getResponseHeader(n) || ""; } catch (e) { return ""; } }
  function ask() {
    if (!may()) return setTimeout(ask, 1000);
    // (another phone, or the same with its clock set back, counts from lower)
    if (Date.now() - lastAt > 30000) last = 0;
    get("/tv/voice?n=" + last, function (s, b, x) {
      if (s === 200) {
        var n = Number(head(x, "X-Voice")) || 0;
        if (n > last) {
          last = n;
          lastAt = Date.now();
          got(n, b, head(x, "X-Name"), Number(head(x, "X-Speed")) || 1);
        }
      }
      setTimeout(ask, pause(s));
    });
  }
  function got(n, b, name, speed) {
    var v = { at: Date.now(), speed: speed, pcm: null, rate: 0, ready: false };
    queue.push(v);
    function fill(a) {
      if (a) { v.pcm = a.pcm; v.rate = a.rate; }
      v.ready = true;
      say();
    }
    if (b && b.byteLength) return sound(b, fill);
    if (kept[name]) return fill(kept[name]);
    // (the phone thought it was here, and it is not)
    get("/tv/voice/ahead?of=" + n, function (s, c) { if (c && c.byteLength) sound(c, fill); else fill(null); });
  }
  function ahead() {
    if (!may()) return setTimeout(ahead, 1000);
    get("/tv/voice/ahead?a=1", function (s, b, x) {
      var name = s === 200 ? head(x, "X-Name") : "";
      if (name && b && b.byteLength) sound(b, function (a) {
        if (!a) return;
        if (!kept[name]) names.push(name);
        kept[name] = a;
        while (names.length > KEEP) delete kept[names.shift()];
      });
      setTimeout(ahead, pause(s));
    });
  }
  /** the sound as one channel of numbers */
  function sound(b, done) {
    decode(b, function (a) {
      if (!a || !a.length) return done(null);
      var d = a.getChannelData(0), m = new Float32Array(d.length);
      m.set(d);
      done({ pcm: m, rate: a.sampleRate });
    });
  }

  // ---- saying it
  /** faster without a higher voice: pieces of 30 ms laid over each other where they fit best */
  function faster(d, rate, speed) {
    if (speed < 1.02 && speed > 0.98) return d;
    var W = Math.round(rate * 0.030), O = Math.round(rate * 0.010), S = Math.round(rate * 0.006), H = W - O, step = Math.max(1, Math.round(rate / 12000));
    var out = new Float32Array(Math.ceil(d.length / speed) + 2 * W), to = 0, from = 0, i;
    if (d.length < 3 * W) return d;
    for (i = 0; i < W; i++) out[i] = d[i];
    to = H;
    for (var k = 1; ; k++) {
      from = Math.round(k * H * speed);
      if (from + W + S >= d.length) break;
      var best = 0, most = -Infinity;
      for (var s = -Math.min(S, from); s <= S; s += step) {
        var c = 0, e = 1e-6;
        for (i = 0; i < O; i += step) { var x = d[from + s + i]; c += x * out[to + i]; e += x * x; }
        c = c / Math.sqrt(e);
        if (c > most) { most = c; best = s; }
      }
      var f = from + best;
      for (i = 0; i < O; i++) { var g = i / O; out[to + i] = out[to + i] * (1 - g) + d[f + i] * g; }
      for (i = O; i < W; i++) out[to + i] = d[f + i];
      to += H;
    }
    // (the rest of the last words, as they are)
    for (i = from; i < d.length && to < out.length; i++, to++) {
      var r = i - from;
      out[to] = r < O ? out[to] * (1 - r / O) + d[i] * (r / O) : d[i];
    }
    return out.subarray(0, to);
  }
  function quiet() {
    var s = now;
    now = null;
    if (s) try { s.node.onended = null; clearTimeout(s.timer); s.node.stop ? s.node.stop(0) : s.node.noteOff(0); } catch (e) {}
  }
  /**
   * The phone keeps the order and the pace. A voice begins here a little later, so the last words of the one before may be left:
   * they are said first; one that came long before the other could have ended means that the phone has stopped that one
   * (TvVoice.kt: cut).
   */
  function say() {
    while (queue.length && queue[0].ready && !queue[0].pcm) queue.shift();
    if (!queue.length || !queue[0].ready) return;
    if (now && queue[0].at - cameAt < now.ms - 1500) quiet();
    while (queue.length > 4) queue.shift();
    if (now) return;
    var v = queue.shift(), d = faster(v.pcm, v.rate, Math.max(0.5, Math.min(2, v.speed)));
    try {
      var b = ctx.createBuffer(1, d.length, v.rate), node = ctx.createBufferSource();
      b.getChannelData(0).set(d);
      node.buffer = b;
      node.connect(ctx.destination);
      var me = { node: node, ms: 1000 * d.length / v.rate, timer: 0 };
      var end = function () { if (now === me) { clearTimeout(me.timer); now = null; say(); } };
      node.onended = end;
      // (an engine that never says it ended)
      me.timer = setTimeout(end, me.ms + 400);
      now = me;
      cameAt = v.at;
      node.start ? node.start(0) : node.noteOn(0);
      played++;
    } catch (e) { now = null; why = "play"; }
  }

  /** the phone's player wants the dub from here (tv.html, with each state) */
  function want(on) {
    if (on === wanted) return;
    wanted = on;
    if (on) { if (!ctx) open(); return; }
    why = "not wanted";
    queue = [];
    quiet();
    try { var p = ctx && ctx.suspend && ctx.suspend(); if (p && p["catch"]) p["catch"](function () {}); } catch (e) {}
  }

  window.gfVoice = { want: want, state: function () { return { can: can, why: why, played: played, last: last, kept: names.length, now: now ? Math.round(now.ms) : 0, saying: !!now, rate: ctx ? ctx.sampleRate : 0 }; }, faster: faster };
})();
