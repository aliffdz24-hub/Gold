/* ============================================================
   telegram.js - GoldScalp Pro V42
   Formats signals and sends them through background.js.
   Enforces the entry TTL at send time: an expired signal is
   NEVER sent. Deduplicates by signal id + fingerprint.
   Exposes: window.TelegramEngine
   ============================================================ */
(function () {
  'use strict';

  var sentIds = {};
  var sentFingerprints = {};

  function esc(text) {
    return String(text == null ? '' : text)
      .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
  }
  function fmt(v) {
    return typeof v === 'number' && isFinite(v) ? (Math.round(v * 100) / 100).toFixed(2) : String(v);
  }
  function fingerprint(signal) {
    return signal.strategy + '|' + signal.direction + '|' + Math.round(signal.entry * 2) / 2;
  }

  function formatSignal(signal) {
    var arrow = signal.direction === 'LONG' ? '🟢 LONG / BUY' : '🔴 SHORT / SELL';
    var lines = [];
    lines.push('⚡ <b>GOLD SCALP — ' + esc(signal.strategy.replace(/_/g, ' ')) + '</b>');
    lines.push(arrow + '  <b>' + esc(signal.symbol || 'XAU_USDT') + '</b> (MEXC Futures)');
    lines.push('━━━━━━━━━━━━━━━');
    lines.push('🎯 Entry: <b>' + fmt(signal.entry) + '</b>');
    lines.push('🛑 Stop Loss: <b>' + fmt(signal.stopLoss) + '</b>');
    if (signal.takeProfit1) lines.push('✅ TP1: <b>' + fmt(signal.takeProfit1) + '</b>' + (signal.tp1Source ? ' (' + esc(signal.tp1Source) + ')' : ''));
    lines.push('🏆 TP2: <b>' + fmt(signal.takeProfit) + '</b>  (R:R 1:' + esc(signal.riskReward) + ')');
    lines.push('📊 Score: <b>' + esc(signal.score) + '/100</b> · Session: ' + esc(signal.session || 'n/a'));
    if (signal.meta && signal.meta.cvd) {
      lines.push('🌊 CVD strength: ' + esc(signal.meta.cvd.strength) + (signal.meta.cvd.divergence ? ' · CVD divergence ✓' : ''));
    }
    if (signal.reasons && signal.reasons.length) {
      lines.push('🧠 ' + esc(signal.reasons.slice(0, 5).join(' · ')));
    }
    if (signal.analyst) {
      lines.push('🧠 رأي المحلّل: ثقة ' + esc(signal.analyst.confidence) + '%');
      (signal.analyst.notes || []).slice(0, 3).forEach(function (n) { lines.push('• ' + esc(n)); });
    }
    var secondsLeft = Math.max(0, Math.round((signal.expiresAt - Date.now()) / 1000));
    lines.push('⏳ Entry valid for: <b>' + secondsLeft + 's</b>');
    lines.push('⚠️ Signal only — not financial advice. Manage your risk.');
    return lines.join('\n');
  }

  function formatWatchlistReject(item) {
    return '👀 <b>Gold Prime setup rejected</b>\n' +
      (item.direction === 'LONG' ? '🟢' : '🔴') + ' ' + esc(item.direction) + ' @ ' + fmt(item.price) +
      '\nReason: ' + esc(item.reason) + ' · CVD strength: ' + esc(item.strength);
  }

  function send(text, fingerprintValue) {
    return new Promise(function (resolve) {
      try {
        chrome.runtime.sendMessage({ type: 'SEND_TELEGRAM', text: text, fingerprint: fingerprintValue || null }, function (res) {
          if (chrome.runtime.lastError) { resolve({ ok: false, error: chrome.runtime.lastError.message }); return; }
          resolve(res || { ok: false, error: 'NO_RESPONSE' });
        });
      } catch (e) {
        resolve({ ok: false, error: e && e.message ? e.message : 'SEND_FAILED' });
      }
    });
  }

  /**
   * Sends a signal if: telegram is enabled in settings, the
   * signal has not expired (TTL), and it was not sent before.
   */
  function sendSignal(signal, settings) {
    if (!settings || !settings.telegramEnabled) return Promise.resolve({ ok: false, skipped: true, error: 'TELEGRAM_DISABLED' });
    if (Date.now() > signal.expiresAt) {
      console.warn('[GoldScalp Pro V42] Signal expired before send, dropped:', signal.id);
      return Promise.resolve({ ok: false, skipped: true, error: 'SIGNAL_EXPIRED' });
    }
    var fp = fingerprint(signal);
    if (sentIds[signal.id] || sentFingerprints[fp]) {
      return Promise.resolve({ ok: false, skipped: true, error: 'DUPLICATE' });
    }
    sentIds[signal.id] = Date.now();
    sentFingerprints[fp] = Date.now();
    // The fingerprint travels with the message: background.js keeps a
    // GLOBAL claim registry, so the same signal arriving from another
    // tab (or another page instance) is dropped there too (V38).
    return send(formatSignal(signal), fp).then(function (res) {
      if (!res.ok) { delete sentFingerprints[fp]; }
      return res;
    });
  }

  function prune() {
    var cutoff = Date.now() - 3600000;
    Object.keys(sentIds).forEach(function (k) { if (sentIds[k] < cutoff) delete sentIds[k]; });
    Object.keys(sentFingerprints).forEach(function (k) { if (sentFingerprints[k] < cutoff) delete sentFingerprints[k]; });
  }

  window.TelegramEngine = {
    VERSION: '42.0.0',
    formatSignal: formatSignal,
    formatWatchlistReject: formatWatchlistReject,
    sendSignal: sendSignal,
    sendRaw: send,
    prune: prune
  };

  console.log('[GoldScalp Pro V42] telegram.js loaded.');
})();
