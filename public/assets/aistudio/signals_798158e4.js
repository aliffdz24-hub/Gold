/* ============================================================
   signals.js - GoldScalp Pro V42
   Signal pipeline: ScalpEngine -> rate limits -> history ->
   TelegramEngine + UI callbacks.
   Guards: hourly cap, global cooldown, expiry, duplicate
   fingerprints across strategies for the same direction.
   Exposes: window.SignalManager
   ============================================================ */
(function () {
  'use strict';

  var HISTORY_MAX = 100;
  var GLOBAL_COOLDOWN_MS = 45000;

  var state = {
    history: [],          // newest first
    lastVeto: null,       // { signal, review, at } - most recent analyst veto
    sentTimestamps: [],   // for the hourly cap
    lastAnySignalAt: 0,
    listeners: [],
    settings: null
  };

  function setSettings(settings) { state.settings = settings; }
  function getSettings() { return state.settings; }

  function onSignal(fn) {
    if (typeof fn === 'function') state.listeners.push(fn);
  }
  function emit(signal, delivery) {
    for (var i = 0; i < state.listeners.length; i++) {
      try { state.listeners[i](signal, delivery); } catch (e) { console.warn('[SignalManager] listener error', e); }
    }
    try {
      window.dispatchEvent(new CustomEvent('goldscalp:signal', { detail: { signal: signal, delivery: delivery } }));
    } catch (e) {}
  }

  // A signal must be complete and well-typed before it can enter
  // history or reach Telegram. Malformed objects are dropped here.
  function isValidSignal(s) {
    return !!s &&
      typeof s.id === 'string' && s.id.length > 0 &&
      typeof s.strategy === 'string' && s.strategy.length > 0 &&
      (s.direction === 'LONG' || s.direction === 'SHORT') &&
      typeof s.entry === 'number' && isFinite(s.entry) && s.entry > 0 &&
      typeof s.stopLoss === 'number' && isFinite(s.stopLoss) && s.stopLoss > 0 &&
      typeof s.takeProfit === 'number' && isFinite(s.takeProfit) && s.takeProfit > 0 &&
      typeof s.expiresAt === 'number' && isFinite(s.expiresAt);
  }

  function withinHourlyCap(settings) {
    var cap = settings && typeof settings.maxSignalsPerHour === 'number' ? settings.maxSignalsPerHour : 6;
    var hourAgo = Date.now() - 3600000;
    state.sentTimestamps = state.sentTimestamps.filter(function (t) { return t > hourAgo; });
    return state.sentTimestamps.length < cap;
  }

  /**
   * Accepts raw signals from ScalpEngine.scan(), applies the
   * pipeline guards, forwards survivors to Telegram + UI.
   * Returns the accepted signals.
   */
  function processSignals(rawSignals, settings) {
    if (settings) setSettings(settings);
    var activeSettings = state.settings || {};
    var accepted = [];
    if (!Array.isArray(rawSignals) || !rawSignals.length) return accepted;

    for (var i = 0; i < rawSignals.length; i++) {
      var signal = rawSignals[i];
      if (!isValidSignal(signal)) continue;
      if (Date.now() > signal.expiresAt) continue;
      if (typeof signal.score === 'number' && typeof activeSettings.minScore === 'number' && signal.score < activeSettings.minScore) continue;
      // V36: the global cooldown is GLOBAL - it also applies across
      // separate scan batches. The old "&& accepted.length > 0"
      // condition limited it to signals inside a single batch, so a
      // second signal 10 seconds later sailed straight through.
      if (Date.now() - state.lastAnySignalAt < GLOBAL_COOLDOWN_MS) continue;
      if (!withinHourlyCap(activeSettings)) {
        console.warn('[SignalManager] Hourly cap reached, dropping', signal.strategy);
        continue;
      }
      // Cross-strategy duplicate: same direction + near-identical entry in history (10 min)
      var duplicate = state.history.some(function (h) {
        return h.direction === signal.direction &&
          Math.abs(h.entry - signal.entry) < 0.6 &&
          Date.now() - h.createdAt < 600000;
      });
      if (duplicate) continue;

      // V35: expert analyst review - an independent second opinion
      // with veto power - before the signal counts anywhere.
      if (window.AnalystEngine) {
        var review = null;
        try {
          review = window.AnalystEngine.review(signal, {
            regime: window.ScalpEngine && window.ScalpEngine.getRegime ? window.ScalpEngine.getRegime() : null,
            bias15: window.ScalpEngine && window.ScalpEngine.getBias15 ? window.ScalpEngine.getBias15() : null,
            flow: window.FlowEngine && window.FlowEngine.getSnapshot ? window.FlowEngine.getSnapshot() : null
          });
        } catch (e) { console.warn('[SignalManager] Analyst review failed', e); }
        if (review) {
          signal.analyst = review;
          if (review.verdict === 'VETO') {
            state.lastVeto = { signal: signal, review: review, at: Date.now() };
            console.warn('[SignalManager] Analyst VETO:', signal.strategy, signal.direction, '-', review.hardVeto);
            emit(signal, { ok: false, vetoed: true, error: 'ANALYST_VETO' });
            continue;
          }
        }
      }

      state.lastAnySignalAt = Date.now();
      state.sentTimestamps.push(Date.now());
      state.history.unshift(signal);
      if (state.history.length > HISTORY_MAX) state.history.length = HISTORY_MAX;
      accepted.push(signal);

      (function (sig) {
        if (window.TelegramEngine) {
          window.TelegramEngine.sendSignal(sig, activeSettings).then(function (delivery) {
            emit(sig, delivery);
          });
        } else {
          emit(sig, { ok: false, error: 'NO_TELEGRAM_ENGINE' });
        }
      })(signal);
    }
    if (window.TelegramEngine && window.TelegramEngine.prune) window.TelegramEngine.prune();
    return accepted;
  }

  function getHistory() { return state.history.slice(); }
  function getLastVeto() { return state.lastVeto; }
  function clearHistory() { state.history = []; }

  window.SignalManager = {
    VERSION: '42.0.0',
    processSignals: processSignals,
    onSignal: onSignal,
    setSettings: setSettings,
    getSettings: getSettings,
    getHistory: getHistory,
    getLastVeto: getLastVeto,
    clearHistory: clearHistory
  };

  console.log('[GoldScalp Pro V42] signals.js loaded.');
})();
