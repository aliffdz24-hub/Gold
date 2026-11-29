/* ============================================================
   flow.js - GoldScalp Pro V42
   Order Flow engine: ingests MEXC deals (trades), maintains
   CVD, per-minute delta, aggressive buy/sell volume and a
   rolling CVD series used by scalp.js (Gold Prime CVD gate)
   and by the UI in content.js.
   Exposes: window.FlowEngine
   ============================================================ */
(function () {
  'use strict';

  var MAX_TRADES = 5000;
  var MAX_CVD_POINTS = 240;      // ~4 hours of minutes
  var MAX_DELTA_POINTS = 240;

  var state = {
    trades: [],                  // { t, price, qty, side: 'buy'|'sell' }
    seenTradeKeys: {},
    cvd: 0,
    buyVolume: 0,
    sellVolume: 0,
    lastDelta: 0,
    currentMinute: null,
    currentMinuteDelta: 0,
    currentMinuteBuy: 0,
    currentMinuteSell: 0,
    deltaSeries: [],             // closed-minute deltas, oldest -> newest
    cvdSeries: [],               // { t, cvd } at each closed minute
    sessionStartCvd: 0,
    lastTradeAt: 0
  };

  // V36: MEXC deals carry a unique trade id ("i" in the payload,
  // verified live). Dedupe on that id whenever it exists: the old
  // composite key (time|price|qty|side) collapsed genuinely distinct
  // split fills that share the same millisecond, price, size and
  // side, silently undercounting CVD. Composite key remains only as
  // a fallback for payload shapes without an id.
  function tradeKey(trade) {
    if (trade.id) return 'id:' + trade.id;
    return trade.t + '|' + trade.price + '|' + trade.qty + '|' + trade.side;
  }

  // MEXC deals item shapes seen in the wild:
  //   { p, v, T, t }            T: 1 = taker buy, 2 = taker sell
  //   { price, vol, side, time } / { price, quantity, isBuyerMaker, time }
  function normalizeDeal(d) {
    if (!d || typeof d !== 'object') return null;
    var price = Number(d.p != null ? d.p : (d.price != null ? d.price : d[1]));
    var qty = Number(d.v != null ? d.v : (d.vol != null ? d.vol : (d.quantity != null ? d.quantity : d.amount)));
    var t = Number(d.t != null ? d.t : (d.time != null ? d.time : d.timestamp)) || Date.now();
    if (t < 100000000000) t = t * 1000; // seconds -> ms
    var side = null;
    if (d.T != null) side = Number(d.T) === 1 ? 'buy' : 'sell';
    else if (typeof d.side === 'string') side = d.side.toLowerCase().indexOf('sell') >= 0 ? 'sell' : 'buy';
    else if (typeof d.type === 'string') side = d.type.toLowerCase().indexOf('sell') >= 0 ? 'sell' : 'buy';
    else if (d.isBuyerMaker != null) side = d.isBuyerMaker ? 'sell' : 'buy';
    else if (d.maker != null) side = d.maker ? 'sell' : 'buy';
    if (!isFinite(price) || !isFinite(qty) || price <= 0 || qty <= 0 || !side) return null;
    var id = d.i != null ? String(d.i) : (d.id != null ? String(d.id) : null);
    return { t: t, price: price, qty: qty, side: side, id: id };
  }

  function closeMinuteIfNeeded(tradeTime) {
    var minute = Math.floor(tradeTime / 60000) * 60000;
    if (state.currentMinute === null) {
      state.currentMinute = minute;
      return;
    }
    if (minute > state.currentMinute) {
      state.lastDelta = state.currentMinuteDelta;
      state.deltaSeries.push(state.currentMinuteDelta);
      if (state.deltaSeries.length > MAX_DELTA_POINTS) state.deltaSeries.shift();
      state.cvdSeries.push({ t: state.currentMinute, cvd: state.cvd });
      if (state.cvdSeries.length > MAX_CVD_POINTS) state.cvdSeries.shift();
      state.currentMinute = minute;
      state.currentMinuteDelta = 0;
      state.currentMinuteBuy = 0;
      state.currentMinuteSell = 0;
    }
  }

  function ingestTrade(trade) {
    if (!trade) return false;
    var key = tradeKey(trade);
    if (state.seenTradeKeys[key]) return false;
    state.seenTradeKeys[key] = 1;

    closeMinuteIfNeeded(trade.t);

    var signed = trade.side === 'buy' ? trade.qty : -trade.qty;
    state.cvd += signed;
    state.currentMinuteDelta += signed;
    if (trade.side === 'buy') {
      state.buyVolume += trade.qty;
      state.currentMinuteBuy += trade.qty;
    } else {
      state.sellVolume += trade.qty;
      state.currentMinuteSell += trade.qty;
    }
    state.trades.push(trade);
    if (state.trades.length > MAX_TRADES) {
      var removed = state.trades.splice(0, state.trades.length - MAX_TRADES);
      for (var i = 0; i < removed.length; i++) {
        delete state.seenTradeKeys[tradeKey(removed[i])];
      }
    }
    state.lastTradeAt = trade.t;
    return true;
  }

  function ingestDealsResponse(response) {
    var list = null;
    if (Array.isArray(response)) list = response;
    else if (response && Array.isArray(response.data)) list = response.data;
    else if (response && response.data && Array.isArray(response.data.list)) list = response.data.list;
    if (!list) return 0;
    // MEXC usually returns newest first; ingest oldest -> newest for CVD order.
    var normalized = [];
    for (var i = 0; i < list.length; i++) {
      var tr = normalizeDeal(list[i]);
      if (tr) normalized.push(tr);
    }
    normalized.sort(function (a, b) { return a.t - b.t; });
    var added = 0;
    for (var j = 0; j < normalized.length; j++) if (ingestTrade(normalized[j])) added++;
    return added;
  }

  // Delta of the still-forming minute counts too (live read for the UI).
  function getLiveDeltaSeries() {
    var out = state.deltaSeries.slice();
    out.push(state.currentMinuteDelta);
    return out;
  }

  function getLiveCVDSeries() {
    var out = state.cvdSeries.slice();
    out.push({ t: state.currentMinute || Date.now(), cvd: state.cvd });
    return out;
  }

  var PRESSURE_WINDOW_MS = 30 * 60000;
  function windowVolumes() {
    var cutoff = Date.now() - PRESSURE_WINDOW_MS;
    var buy = 0, sell = 0;
    for (var i = state.trades.length - 1; i >= 0; i--) {
      var tr = state.trades[i];
      if (tr.t < cutoff) break;
      if (tr.side === 'buy') buy += tr.qty; else sell += tr.qty;
    }
    return { buy: buy, sell: sell };
  }

  function getSnapshot() {
    var total = state.buyVolume + state.sellVolume;
    var win = windowVolumes();
    var winTotal = win.buy + win.sell;
    return {
      cvd: state.cvd,
      cvdSeries: getLiveCVDSeries(),
      deltaSeries: getLiveDeltaSeries(),
      lastDelta: state.currentMinuteDelta !== 0 ? state.currentMinuteDelta : state.lastDelta,
      closedLastDelta: state.lastDelta,
      buyVolume: state.buyVolume,
      sellVolume: state.sellVolume,
      buyPressure: total > 0 ? state.buyVolume / total : null,
      sellPressure: total > 0 ? state.sellVolume / total : null,
      buyVolumeWindow: win.buy,
      sellVolumeWindow: win.sell,
      buyPressureWindow: winTotal > 0 ? win.buy / winTotal : null,
      sellPressureWindow: winTotal > 0 ? win.sell / winTotal : null,
      currentMinuteBuy: state.currentMinuteBuy,
      currentMinuteSell: state.currentMinuteSell,
      tradeCount: state.trades.length,
      lastTradeAt: state.lastTradeAt
    };
  }

  function resetSession() {
    state.cvd = 0;
    state.buyVolume = 0;
    state.sellVolume = 0;
    state.sessionStartCvd = 0;
    state.deltaSeries = [];
    state.cvdSeries = [];
    state.currentMinuteDelta = 0;
    state.currentMinuteBuy = 0;
    state.currentMinuteSell = 0;
  }

  window.FlowEngine = {
    VERSION: '42.0.0',
    ingestDealsResponse: ingestDealsResponse,
    ingestTrade: ingestTrade,
    normalizeDeal: normalizeDeal,
    getSnapshot: getSnapshot,
    getCVD: function () { return state.cvd; },
    getCVDSeries: getLiveCVDSeries,
    getDeltaSeries: getLiveDeltaSeries,
    getDelta: function () { return state.currentMinuteDelta !== 0 ? state.currentMinuteDelta : state.lastDelta; },
    getBuyVolume: function () { return state.buyVolume; },
    getSellVolume: function () { return state.sellVolume; },
    resetSession: resetSession
  };

  console.log('[GoldScalp Pro V42] flow.js loaded.');
})();
