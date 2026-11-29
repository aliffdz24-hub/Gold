/* ============================================================
   content.js - GoldScalp Pro V42
   UI (Shadow DOM) + engine loop:
     - Polls MEXC klines/deals through background.js
     - Feeds AnalysisEngine + FlowEngine
     - Runs ScalpEngine on every new closed 1m candle
     - Routes signals via SignalManager -> Telegram + panel
   The panel never blocks the MEXC page and never trades.
   ============================================================ */
(function () {
  'use strict';

  if (window.__GOLDSCALP_V42_LOADED__) return;
  window.__GOLDSCALP_V42_LOADED__ = true;

  /* V38 cross-version guard: if an OLDER GoldScalp version is still
     installed, its content script injects its own panel + engine into
     this same page and BOTH engines send the same signal to Telegram
     (the duplicate-messages bug). Detect a foreign versioned host,
     stand this engine down, and tell the user exactly what to remove.
     From V38 on, the host id is shared ('goldscalp-pro-host') and the
     shared flag below stops any second instance on the page. */
  if (window.__GOLDSCALP_PRO_LOADED__) return;
  var foreignHost = document.querySelector ? document.querySelector('[id^="goldscalp-pro-v"]') : null;
  if (foreignHost) {
    try {
      var warn = document.createElement('div');
      warn.textContent = '⚠ GoldScalp Pro: نسخة قديمة ما زالت مثبتة وتعمل في هذه الصفحة — احذفها من صفحة الإضافات (chrome://extensions) حتى لا تتكرر الإشارات، ثم حدّث الصفحة. (اضغط للإخفاء)';
      warn.style.cssText = 'position:fixed;top:10px;right:10px;z-index:2147483647;max-width:330px;background:#7a1f1f;color:#fff;font:13px/1.5 sans-serif;padding:10px 12px;border-radius:10px;box-shadow:0 6px 24px rgba(0,0,0,.45);cursor:pointer;direction:rtl';
      warn.addEventListener('click', function () { warn.remove(); });
      (document.body || document.documentElement).appendChild(warn);
    } catch (e) {}
    console.warn('[GoldScalp Pro V42] Older GoldScalp version detected on this page - standing down to prevent duplicate signals.');
    return;
  }
  window.__GOLDSCALP_PRO_LOADED__ = '42.0.0';

  var POLL_MS = 10000;
  var DEFAULT_SETTINGS = {
    enabled: true, symbol: 'XAU_USDT',
    telegramEnabled: false, telegramBotToken: '', telegramChatId: '',
    minScore: 65, ttlSeconds: 150, riskReward: 2, maxSignalsPerHour: 6,
    strategies: { goldPrime: true, sessionORB: true, trendPullback: true, meanReversion: true, asianSweep: true, smc: true },
    soundEnabled: true
  };

  var runtime = {
    settings: Object.assign({}, DEFAULT_SETTINGS),
    paused: false,
    collapsed: false,
    lastCandleTime: 0,
    lastPrice: null,
    lastError: null,
    contextDead: false,
    lastPollAt: 0,
    activeSignal: null,
    pollTimer: null,
    tickTimer: null
  };

  /* ---------------- Messaging helpers ---------------- */
  function sendToBackground(message) {
    return new Promise(function (resolve) {
      try {
        chrome.runtime.sendMessage(message, function (res) {
          if (chrome.runtime.lastError) { resolve({ ok: false, error: chrome.runtime.lastError.message }); return; }
          resolve(res || { ok: false, error: 'NO_RESPONSE' });
        });
      } catch (e) {
        resolve({ ok: false, error: e && e.message ? e.message : 'MESSAGE_FAILED' });
      }
    });
  }

  function loadSettings() {
    return sendToBackground({ type: 'GET_SETTINGS' }).then(function (res) {
      if (res && res.ok && res.settings) {
        runtime.settings = Object.assign({}, DEFAULT_SETTINGS, res.settings);
        runtime.settings.strategies = Object.assign({}, DEFAULT_SETTINGS.strategies, res.settings.strategies || {});
      }
      applySettingsToEngines();
      if (typeof fillTelegramForm === 'function') fillTelegramForm();
      return runtime.settings;
    });
  }
  function applySettingsToEngines() {
    if (window.ScalpEngine && window.ScalpEngine.setSettings) window.ScalpEngine.setSettings(runtime.settings);
    if (window.SignalManager && window.SignalManager.setSettings) window.SignalManager.setSettings(runtime.settings);
  }

  /* ---------------- UI (Shadow DOM) ---------------- */
  var host = document.createElement('div');
  host.id = 'goldscalp-pro-host';
  host.style.cssText = 'position:fixed;top:84px;right:14px;z-index:2147483647;';
  var shadow = host.attachShadow({ mode: 'open' });

  var style = document.createElement('style');
  style.textContent = [
    '*{box-sizing:border-box;font-family:"Segoe UI",Arial,sans-serif}',
    '.panel{width:min(320px,94vw);background:#0d1117;color:#e6edf3;border:1px solid #b8860b;border-radius:12px;box-shadow:0 10px 34px rgba(0,0,0,.55);overflow:hidden;font-size:12px}',
    '.head{display:flex;align-items:center;gap:8px;padding:9px 11px;background:linear-gradient(135deg,#1c2128,#12161c);cursor:move;border-bottom:1px solid #30363d}',
    '.logo{width:26px;height:26px;border-radius:7px;background:linear-gradient(135deg,#f5c542,#b8860b);color:#1a1405;font-weight:800;display:flex;align-items:center;justify-content:center;font-size:12px}',
    '.title{font-weight:700;font-size:13px}.title span{color:#f5c542}',
    '.sub{color:#8b949e;font-size:10px}',
    '.dot{width:9px;height:9px;border-radius:50%;background:#8b949e;margin-left:auto}',
    '.dot.live{background:#3fb950;box-shadow:0 0 7px #3fb950}.dot.err{background:#f85149}.dot.paused{background:#d29922}',
    'button{background:#21262d;color:#e6edf3;border:1px solid #30363d;border-radius:6px;padding:4px 8px;cursor:pointer;font-size:11px}',
    'button:hover{border-color:#f5c542}',
    '.body{padding:10px 11px;max-height:80vh;overflow-y:auto}',
    'input[type="text"],input[type="password"]{width:100%;padding:7px 8px;margin:3px 0;border-radius:6px;border:1px solid #30363d;background:#0a0e13;color:#e6edf3;font-size:12px}',
    'details summary{cursor:pointer;color:#f5c542;font-size:11px;text-transform:uppercase;letter-spacing:.05em}',
    '.priceRow{display:flex;align-items:baseline;gap:8px}',
    '.price{font-size:23px;font-weight:800;color:#f5c542}',
    '.sess{color:#8b949e;font-size:11px;margin-left:auto;text-align:right}',
    '.grid{display:grid;grid-template-columns:1fr 1fr 1fr;gap:6px;margin:9px 0}',
    '.cell{background:#161b22;border:1px solid #21262d;border-radius:8px;padding:6px 7px}',
    '.cell b{display:block;font-size:12px;margin-top:2px}',
    '.cell span{color:#8b949e;font-size:10px;text-transform:uppercase;letter-spacing:.04em}',
    '.secTitle{color:#f5c542;font-size:10px;text-transform:uppercase;letter-spacing:.07em;margin:10px 0 5px}',
    '.bar{height:9px;background:#3a1113;border-radius:5px;overflow:hidden;display:flex}',
    '.barBuy{background:#238636;height:100%}',
    '.barLabels{display:flex;justify-content:space-between;color:#8b949e;font-size:10px;margin-top:3px}',
    'canvas{width:100%;height:44px;background:#0a0e13;border:1px solid #21262d;border-radius:8px}',
    '.vp{display:grid;grid-template-columns:1fr 1fr 1fr;gap:6px}',
    '.signal{border-radius:9px;padding:8px 9px;margin-top:8px;border:1px solid #30363d;background:#161b22}',
    '.signal.long{border-color:#238636}.signal.short{border-color:#da3633}',
    '.signal h4{margin:0 0 4px;font-size:12px}',
    '.signal .row{display:flex;justify-content:space-between;color:#c9d1d9;margin:2px 0}',
    '.ttlBar{height:5px;background:#21262d;border-radius:3px;overflow:hidden;margin-top:6px}',
    '.ttlFill{height:100%;background:#f5c542}',
    '.hist{max-height:118px;overflow:auto}',
    '.histItem{display:flex;justify-content:space-between;padding:5px 2px;border-bottom:1px dashed #21262d;color:#c9d1d9}',
    '.controls{display:flex;gap:6px;margin-top:10px}',
    '.err{color:#f85149;font-size:11px;margin-top:6px;word-break:break-word}',
    '.muted{color:#8b949e}'
  ].join('');

  var panel = document.createElement('div');
  panel.className = 'panel';
  panel.innerHTML =
    '<div class="head" id="dragHandle">' +
      '<div class="logo">Au</div>' +
      '<div><div class="title">GoldScalp Pro <span>V42</span></div><div class="sub">XAU_USDT · MEXC Futures</div></div>' +
      '<div class="dot" id="statusDot" title="status"></div>' +
      '<button id="collapseBtn" type="button">–</button>' +
    '</div>' +
    '<div class="body" id="panelBody">' +
      '<div class="priceRow"><div class="price" id="price">—</div><div class="sess" id="sessionInfo">session: —</div></div>' +
      '<div class="grid">' +
        '<div class="cell"><span>RSI 1m</span><b id="rsiVal">—</b></div>' +
        '<div class="cell"><span>ATR 1m</span><b id="atrVal">—</b></div>' +
        '<div class="cell"><span>EMA200 5m</span><b id="emaVal">—</b></div>' +
      '</div>' +
      '<div class="grid">' +
        '<div class="cell"><span>Regime</span><b id="regimeVal">—</b></div>' +
        '<div class="cell"><span>Bias 15m</span><b id="biasVal">—</b></div>' +
        '<div class="cell"><span>ADX · ATR%</span><b id="adxVal">—</b></div>' +
      '</div>' +
      '<div class="secTitle">Order Flow</div>' +
      '<div class="grid" style="grid-template-columns:1fr 1fr;margin:0 0 6px">' +
        '<div class="cell"><span>CVD</span><b id="cvdVal">—</b></div>' +
        '<div class="cell"><span>Delta (live min)</span><b id="deltaVal">—</b></div>' +
      '</div>' +
      '<div class="bar"><div class="barBuy" id="buyBar" style="width:50%"></div></div>' +
      '<div class="barLabels"><span id="buyPct">Buy —</span><span id="sellPct">Sell —</span></div>' +
      '<canvas id="cvdChart" width="296" height="44"></canvas>' +
      '<div class="secTitle">Volume Profile (session)</div>' +
      '<div class="vp">' +
        '<div class="cell"><span>VAH</span><b id="vahVal">—</b></div>' +
        '<div class="cell"><span>POC</span><b id="pocVal">—</b></div>' +
        '<div class="cell"><span>VAL</span><b id="valVal">—</b></div>' +
      '</div>' +
      '<div id="activeSignal"></div>' +
      '<div id="analystNote"></div>' +
      '<div class="secTitle">Recent signals</div>' +
      '<div class="hist" id="history"><div class="muted">No signals yet. Engine is watching…</div></div>' +
      '<details id="tgSettings"><summary>⚙ Telegram settings</summary>' +
        '<input id="tgToken" type="password" placeholder="Bot token — from @BotFather" autocomplete="off">' +
        '<input id="tgChat" type="text" placeholder="Chat ID — e.g. 123456789 or -100..." autocomplete="off">' +
        '<label style="display:flex;align-items:center;gap:6px;margin:5px 0;color:#c9d1d9"><input id="tgEnable" type="checkbox"> Send signals to Telegram</label>' +
        '<div class="controls" style="margin-top:4px"><button id="tgSaveBtn" type="button">💾 Save Telegram settings</button><button id="tgSyncBtn" type="button">🔄 Sync Chat ID automatically</button><span id="tgSaveStatus" class="muted"></span></div>' +
        '<div class="muted" style="margin-top:4px">Saved locally in your browser. Works on mobile (Kiwi) without opening the popup.</div>' +
      '</details>' +
      '<div class="controls">' +
        '<button id="pauseBtn" type="button">⏸ Pause</button>' +
        '<button id="testBtn" type="button">✈ Test Telegram</button>' +
        '<button id="scanBtn" type="button">↻ Scan now</button>' +
      '</div>' +
      '<div class="err" id="errorBox"></div>' +
      '<div class="muted" style="margin-top:7px">Analysis only — no auto-trading. Keep this tab open.</div>' +
    '</div>';

  shadow.appendChild(style);
  shadow.appendChild(panel);
  (document.body || document.documentElement).appendChild(host);

  function $(id) { return shadow.getElementById(id); }
  function fmt(v, d) {
    return typeof v === 'number' && isFinite(v) ? v.toFixed(typeof d === 'number' ? d : 2) : '—';
  }
  function fmtVol(v) {
    if (typeof v !== 'number' || !isFinite(v)) return '—';
    var sign = v < 0 ? '-' : '';
    var a = Math.abs(v);
    return sign + (a >= 1000 ? (a / 1000).toFixed(1) + 'k' : a.toFixed(0));
  }

  /* Dragging - V37: Pointer Events, so the panel can be dragged by
     TOUCH on Android (Kiwi). The old mouse-only handlers left the
     panel stuck wherever it opened on a phone. touch-action:none
     stops the page from scrolling while the header is dragged. */
  (function makeDraggable() {
    var handle = $('dragHandle');
    handle.style.touchAction = 'none';
    var dragging = false, startX = 0, startY = 0, startRight = 14, startTop = 84;
    handle.addEventListener('pointerdown', function (e) {
      if (e.target && e.target.tagName === 'BUTTON') return;
      dragging = true;
      startX = e.clientX; startY = e.clientY;
      var rect = host.getBoundingClientRect();
      startRight = window.innerWidth - rect.right;
      startTop = rect.top;
      try { handle.setPointerCapture(e.pointerId); } catch (err) {}
      e.preventDefault();
    });
    handle.addEventListener('pointermove', function (e) {
      if (!dragging) return;
      var nr = clamp(startRight - (e.clientX - startX), 0, window.innerWidth - 340);
      var nt = clamp(startTop + (e.clientY - startY), 0, window.innerHeight - 60);
      host.style.right = nr + 'px';
      host.style.top = nt + 'px';
    });
    function endDrag() { dragging = false; }
    handle.addEventListener('pointerup', endDrag);
    handle.addEventListener('pointercancel', endDrag);
    function clamp(v, a, b) { return Math.max(a, Math.min(b, v)); }
  })();

  $('collapseBtn').addEventListener('click', function () {
    runtime.collapsed = !runtime.collapsed;
    $('panelBody').style.display = runtime.collapsed ? 'none' : 'block';
    $('collapseBtn').textContent = runtime.collapsed ? '+' : '–';
  });
  $('pauseBtn').addEventListener('click', function () {
    runtime.paused = !runtime.paused;
    $('pauseBtn').textContent = runtime.paused ? '▶ Resume' : '⏸ Pause';
    renderStatus();
  });
  $('testBtn').addEventListener('click', function () {
    sendToBackground({ type: 'TEST_TELEGRAM' }).then(function (res) {
      showError(res && res.ok ? '' : 'Telegram test failed: ' + ((res && res.error) || 'unknown') + ' — open ⚙ Telegram settings below in this panel, paste token + chat ID, Save, then test again.');
    });
  });
  $('scanBtn').addEventListener('click', function () { poll(true); });

  function fillTelegramForm() {
    var t = $('tgToken'), c = $('tgChat'), e = $('tgEnable');
    if (!t || !c || !e) return;
    t.value = runtime.settings.telegramBotToken || '';
    c.value = runtime.settings.telegramChatId || '';
    e.checked = !!runtime.settings.telegramEnabled;
  }
  function doAutoSync() {
    var token = $('tgToken').value.trim();
    if (!token) { $('tgSaveStatus').textContent = 'Paste the bot token first'; return; }
    $('tgSaveStatus').textContent = 'Syncing Chat ID…';
    // Save the token first so the background can use it from storage too.
    var merged = Object.assign({}, runtime.settings, {
      telegramBotToken: token,
      telegramChatId: $('tgChat').value.trim(),
      telegramEnabled: $('tgEnable').checked
    });
    sendToBackground({ type: 'SAVE_SETTINGS', settings: merged }).then(function () {
      return sendToBackground({ type: 'AUTO_SYNC_TELEGRAM', token: token });
    }).then(function (res) {
      if (res && res.ok) {
        if (res.settings) { runtime.settings = res.settings; applySettingsToEngines(); }
        $('tgChat').value = res.chatId;
        runtime.settings.telegramChatId = res.chatId;
        $('tgSaveStatus').textContent = 'Synced ✓ ' + (res.chatTitle ? '(' + res.chatTitle + ') ' : '') + 'Chat ID: ' + res.chatId + (res.botUsername ? ' · Bot: @' + res.botUsername : '');
        showError('');
      } else if (res && res.error === 'NO_CHAT_FOUND') {
        $('tgSaveStatus').textContent = 'No chat found yet: open Telegram, send any message to your bot, then sync again.';
      } else if (res && res.error === 'INVALID_TOKEN') {
        $('tgSaveStatus').textContent = 'Bot token is invalid — check it and try again.';
      } else {
        $('tgSaveStatus').textContent = 'Sync failed: ' + ((res && res.error) || 'unknown');
      }
    });
  }
  $('tgSyncBtn').addEventListener('click', doAutoSync);
  $('tgSaveBtn').addEventListener('click', function () {
    var merged = Object.assign({}, runtime.settings, {
      telegramBotToken: $('tgToken').value.trim(),
      telegramChatId: $('tgChat').value.trim(),
      telegramEnabled: $('tgEnable').checked
    });
    $('tgSaveStatus').textContent = 'Saving…';
    sendToBackground({ type: 'SAVE_SETTINGS', settings: merged }).then(function (res) {
      if (res && res.ok) {
        runtime.settings = merged;
        applySettingsToEngines();
        $('tgSaveStatus').textContent = 'Saved ✓ Now press Test Telegram';
        showError('');
        if (!$('tgChat').value.trim() && $('tgToken').value.trim()) doAutoSync();
      } else {
        $('tgSaveStatus').textContent = 'Save failed';
      }
    });
  });

  function showError(text) {
    runtime.lastError = text || null;
    $('errorBox').textContent = text || '';
    renderStatus();
  }
  function renderStatus() {
    var dot = $('statusDot');
    dot.className = 'dot ' + (runtime.paused ? 'paused' : (runtime.lastError ? 'err' : (runtime.lastPrice ? 'live' : '')));
  }

  function beep() {
    if (!runtime.settings.soundEnabled) return;
    try {
      var Ctx = window.AudioContext || window.webkitAudioContext;
      if (!Ctx) return;
      var ctx = new Ctx();
      var osc = ctx.createOscillator(), gain = ctx.createGain();
      osc.frequency.value = 880; gain.gain.value = 0.06;
      osc.connect(gain); gain.connect(ctx.destination);
      osc.start();
      gain.gain.exponentialRampToValueAtTime(0.0001, ctx.currentTime + 0.45);
      osc.stop(ctx.currentTime + 0.5);
    } catch (e) {}
  }

  /* ---------------- Rendering ---------------- */
  function drawCVD(series) {
    var canvas = $('cvdChart');
    if (!canvas || !canvas.getContext || !series || series.length < 2) return;
    var ctx = canvas.getContext('2d');
    var W = canvas.width, H = canvas.height;
    ctx.clearRect(0, 0, W, H);
    var min = Infinity, max = -Infinity, i;
    for (i = 0; i < series.length; i++) { min = Math.min(min, series[i].cvd); max = Math.max(max, series[i].cvd); }
    if (max - min < 0.0001) { max += 0.5; min -= 0.5; }
    // Zero line
    var zeroY = H - ((0 - min) / (max - min)) * H;
    ctx.strokeStyle = '#30363d'; ctx.beginPath(); ctx.moveTo(0, zeroY); ctx.lineTo(W, zeroY); ctx.stroke();
    ctx.strokeStyle = series[series.length - 1].cvd >= series[0].cvd ? '#3fb950' : '#f85149';
    ctx.lineWidth = 1.6; ctx.beginPath();
    for (i = 0; i < series.length; i++) {
      var x = (i / (series.length - 1)) * (W - 4) + 2;
      var y = H - ((series[i].cvd - min) / (max - min)) * (H - 6) - 3;
      if (i === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
    }
    ctx.stroke();
  }

  function renderMarket(candles1m) {
    var A = window.AnalysisEngine;
    var last = candles1m[candles1m.length - 1];
    runtime.lastPrice = last.c;
    $('price').textContent = fmt(last.c);
    var closes = candles1m.map(function (c) { return c.c; });
    var rsi = A.rsiSeries(closes, 14);
    $('rsiVal').textContent = fmt(rsi[rsi.length - 1], 1);
    $('atrVal').textContent = fmt(A.atrLast(candles1m, 14));
    var candles5m = A.getCandles('5m');
    var closes5 = candles5m.map(function (c) { return c.c; });
    $('emaVal').textContent = fmt(A.emaLast(closes5, 200) || A.emaLast(closes5, 50));
    var session = window.ScalpEngine ? window.ScalpEngine.getSessionInfo(Date.now()) : null;
    $('sessionInfo').innerHTML = 'session: ' + (session ? session.name : '—') + '<br>score adj: ' + (session ? (session.adjustment >= 0 ? '+' : '') + session.adjustment : '—');
    if (window.AnalysisEngine && window.AnalysisEngine.marketRegime) {
      var regime = window.AnalysisEngine.marketRegime(candles1m);
      $('regimeVal').textContent = regime.type + (regime.direction ? ' · ' + regime.direction : '');
      $('regimeVal').style.color = regime.type === 'trend' ? '#3fb950' : (regime.type === 'range' ? '#d29922' : '#f85149');
      $('adxVal').textContent = (regime.adx != null ? regime.adx : '—') + ' · ' + (regime.atrPercentile != null ? regime.atrPercentile : '—');
    }
    var bias15 = window.ScalpEngine && window.ScalpEngine.getBias15 ? window.ScalpEngine.getBias15() : null;
    if (bias15) { $('biasVal').textContent = bias15; $('biasVal').style.color = bias15 === 'LONG' ? '#3fb950' : '#f85149'; }
    var vp = window.ScalpEngine ? window.ScalpEngine.getVolumeProfile(candles1m) : null;
    if (vp) {
      $('vahVal').textContent = fmt(vp.vah);
      $('pocVal').textContent = fmt(vp.poc);
      $('valVal').textContent = fmt(vp.val);
    }
    renderStatus();
  }

  function renderFlow() {
    if (!window.FlowEngine) return;
    var snap = window.FlowEngine.getSnapshot();
    $('cvdVal').textContent = fmtVol(snap.cvd);
    $('cvdVal').style.color = snap.cvd >= 0 ? '#3fb950' : '#f85149';
    $('deltaVal').textContent = fmtVol(snap.lastDelta);
    $('deltaVal').style.color = snap.lastDelta >= 0 ? '#3fb950' : '#f85149';
    // V36: the bar now shows the rolling 30-minute window pressure -
    // the same figure the CVD gate and the analyst actually use.
    // The old code showed the cumulative since-page-load split,
    // which barely moves and contradicts the engine's decisions.
    var pressure = typeof snap.buyPressureWindow === 'number' ? snap.buyPressureWindow : snap.buyPressure;
    if (typeof pressure === 'number') {
      var buyPct = Math.round(pressure * 100);
      $('buyBar').style.width = buyPct + '%';
      $('buyPct').textContent = 'Buy (30m) ' + buyPct + '%';
      $('sellPct').textContent = 'Sell (30m) ' + (100 - buyPct) + '%';
    }
    drawCVD(snap.cvdSeries.slice(-90));
  }

  function renderActiveSignal() {
    var box = $('activeSignal');
    var s = runtime.activeSignal;
    if (!s) { box.innerHTML = ''; return; }
    var leftMs = s.expiresAt - Date.now();
    if (leftMs <= 0) { runtime.activeSignal = null; box.innerHTML = ''; return; }
    var pct = Math.max(0, Math.min(100, (leftMs / s.ttlMs) * 100));
    box.innerHTML =
      '<div class="signal ' + (s.direction === 'LONG' ? 'long' : 'short') + '">' +
        '<h4>' + (s.direction === 'LONG' ? '🟢 LONG' : '🔴 SHORT') + ' · ' + s.strategy.replace(/_/g, ' ') + ' · Score ' + s.score + '</h4>' +
        '<div class="row"><span>Entry</span><b>' + fmt(s.entry) + '</b></div>' +
        '<div class="row"><span>Stop Loss</span><b>' + fmt(s.stopLoss) + '</b></div>' +
        (s.takeProfit1 ? '<div class="row"><span>TP1</span><b>' + fmt(s.takeProfit1) + '</b></div>' : '') +
        '<div class="row"><span>TP2</span><b>' + fmt(s.takeProfit) + '</b></div>' +
        (s.analyst ? '<div class="row"><span>🧠 Analyst confidence</span><b>' + s.analyst.confidence + '%</b></div>' +
        (s.analyst.notes && s.analyst.notes[0] ? '<div class="muted" style="margin-top:3px">' + s.analyst.notes[0] + '</div>' : '') : '') +
        '<div class="row"><span>Expires in</span><b>' + Math.ceil(leftMs / 1000) + 's</b></div>' +
        '<div class="ttlBar"><div class="ttlFill" style="width:' + pct + '%"></div></div>' +
      '</div>';
  }

  function renderHistory() {
    if (!window.SignalManager) return;
    var history = window.SignalManager.getHistory().slice(0, 6);
    if (!history.length) return;
    $('history').innerHTML = history.map(function (s) {
      var time = new Date(s.createdAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
      return '<div class="histItem"><span>' + (s.direction === 'LONG' ? '🟢' : '🔴') + ' ' + s.strategy.replace(/_/g, ' ') + '</span><span>' + fmt(s.entry) + ' · ' + s.score + ' · ' + time + '</span></div>';
    }).join('');
  }

  function renderAnalystVeto() {
    var box = $('analystNote');
    if (!box || !window.SignalManager || !window.SignalManager.getLastVeto) return;
    var v = window.SignalManager.getLastVeto();
    if (!v || Date.now() - v.at > 180000) { box.innerHTML = ''; return; }
    box.innerHTML =
      '<div class="signal" style="border-color:#d29922">' +
        '<h4>🧠 المحلّل أوقف إشارة ' + v.signal.strategy.replace(/_/g, ' ') + ' ' + v.signal.direction + '</h4>' +
        '<div class="muted">' + (v.review.hardVeto || '') + '</div>' +
      '</div>';
  }

  if (window.SignalManager) {
    window.SignalManager.onSignal(function (signal, delivery) {
      if (delivery && delivery.vetoed) { renderAnalystVeto(); renderHistory(); return; }
      runtime.activeSignal = signal;
      beep();
      renderActiveSignal();
      renderHistory();
      if (delivery && !delivery.ok && !delivery.skipped) showError('Telegram send failed: ' + (delivery.error || 'unknown'));
    });
  }

  /* ---------------- Engine loop ---------------- */
  /* V42: when the extension is updated/reloaded while this tab
     stays open, Chrome orphans this content script ("Extension
     context invalidated") and every message fails forever. Detect
     it once, stop polling, and tell the user plainly to reload
     the tab instead of spinning on a cryptic English error. */
  function noteContextError(text) {
    if (!text || !/context invalidated/i.test(text)) return false;
    if (!runtime.contextDead) {
      runtime.contextDead = true;
      if (runtime.pollTimer) clearInterval(runtime.pollTimer);
      showError('⚠️ تم تحديث إضافة GoldScalp أو إعادة تحميلها، فانقطع اتصال هذه اللوحة. حدّث صفحة MEXC (أعد تحميل التبويب) لتشغيل الإصدار الجديد.');
    }
    return true;
  }

  function poll(forceScan) {
    if (runtime.contextDead) return Promise.resolve();
    if (runtime.paused || !runtime.settings.enabled) return Promise.resolve();
    // V40: never overlap polls. The interval is 10s but a slow fetch
    // may take up to the 12s timeout (mobile data), so without this
    // guard two polls ran concurrently and the staler one could
    // overwrite fresher state when it resolved last.
    if (runtime.pollInFlight) return Promise.resolve();
    runtime.pollInFlight = true;
    runtime.lastPollAt = Date.now();
    var symbol = runtime.settings.symbol || 'XAU_USDT';
    return Promise.all([
      sendToBackground({ type: 'FETCH_KLINES', symbol: symbol, interval: 'Min1', limit: 600 }),
      sendToBackground({ type: 'FETCH_KLINES', symbol: symbol, interval: 'Min5', limit: 300 }),
      sendToBackground({ type: 'FETCH_KLINES', symbol: symbol, interval: 'Min15', limit: 120 }),
      sendToBackground({ type: 'FETCH_DEALS', symbol: symbol, limit: 100 })
    ]).then(function (results) {
      var kRes = results[0], k5Res = results[1], k15Res = results[2], dRes = results[3];
      if (!kRes || !kRes.ok) {
        if (kRes && noteContextError(kRes.error)) return;
        showError('MEXC data error: ' + ((kRes && kRes.error) || 'no response') + '. The engine will retry automatically.');
        return;
      }
      var candles = window.AnalysisEngine.normalizeKlinesResponse(kRes.data);
      if (candles.length < 60) {
        showError('Not enough candle data yet (' + candles.length + '/60 minimum). Waiting for MEXC…');
        return;
      }
      showError('');
      var candles5 = (k5Res && k5Res.ok) ? window.AnalysisEngine.normalizeKlinesResponse(k5Res.data) : null;
      var candles15 = (k15Res && k15Res.ok) ? window.AnalysisEngine.normalizeKlinesResponse(k15Res.data) : null;
      window.AnalysisEngine.setCandles(candles, candles5, candles15);
      if (dRes && dRes.ok && window.FlowEngine) window.FlowEngine.ingestDealsResponse(dRes.data);

      renderMarket(candles);
      renderFlow();

      var lastClosedTime = candles.length >= 2 ? candles[candles.length - 2].t : 0;
      var isNewCandle = lastClosedTime !== runtime.lastCandleTime;
      if (isNewCandle) runtime.lastCandleTime = lastClosedTime;
      if ((isNewCandle || forceScan) && window.ScalpEngine && window.SignalManager) {
        // V36: scan ONLY closed candles. The last element of the MEXC
        // response is the still-forming candle (verified live: its
        // close/volume mutate between fetches); V35 fed it straight
        // into the strategy triggers, so sweeps, ORB breaks and
        // reversal candles were judged on a few seconds of data.
        // The panel display above keeps the live candle for price.
        var closedCandles = candles.slice(0, -1);
        var signals = window.ScalpEngine.scan({ candles1m: closedCandles, candles5m: window.AnalysisEngine.getCandles('5m'), settings: runtime.settings });
        if (signals && signals.length) window.SignalManager.processSignals(signals, runtime.settings);
      }
    }).catch(function (err) {
      if (noteContextError(err && err.message)) return;
      showError('Polling error: ' + (err && err.message ? err.message : 'unknown'));
    }).then(function () {
      runtime.pollInFlight = false;
    });
  }

  chrome.runtime.onMessage.addListener(function (message) {
    if (message && message.type === 'SETTINGS_UPDATED' && message.settings) {
      runtime.settings = Object.assign({}, DEFAULT_SETTINGS, message.settings);
      applySettingsToEngines();
      poll(false);
    }
  });

  loadSettings().then(function () {
    poll(false);
    runtime.pollTimer = setInterval(function () { poll(false); }, POLL_MS);
    runtime.tickTimer = setInterval(function () { renderActiveSignal(); renderAnalystVeto(); }, 1000);
    console.log('[GoldScalp Pro V42] Engine running on', runtime.settings.symbol);
  });

  console.log('[GoldScalp Pro V42] content.js loaded.');
})();
