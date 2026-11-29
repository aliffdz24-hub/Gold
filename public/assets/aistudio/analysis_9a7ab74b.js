/* ============================================================
   analysis.js - GoldScalp Pro V42
   Market analysis engine:
     - Normalizes MEXC contract kline responses into candles
     - Indicators: EMA, RSI, ATR, VWAP
     - Volume Profile: POC / VAH / VAL / HVN / LVN (session)
     - Market structure: swing highs/lows
   Exposes: window.AnalysisEngine
   Candle shape: { t, o, h, l, c, v }  (t = ms epoch, v = volume)
   ============================================================ */
(function () {
  'use strict';

  function isNum(v) { return typeof v === 'number' && isFinite(v); }

  /* MEXC contract kline response:
     { success:true, data:{ time:[], open:[], high:[], low:[], close:[], vol:[] } }
     Also tolerates array-of-objects and array-of-arrays shapes. */
  function normalizeKlinesResponse(response) {
    var candles = [];
    if (!response) return candles;
    var data = response.data != null ? response.data : response;

    if (data && Array.isArray(data.time) && Array.isArray(data.open)) {
      var n = data.time.length;
      for (var i = 0; i < n; i++) {
        var t = Number(data.time[i]);
        if (t < 100000000000) t = t * 1000;
        candles.push({
          t: t,
          o: Number(data.open[i]),
          h: Number(data.high[i]),
          l: Number(data.low[i]),
          c: Number(data.close[i]),
          v: Number((data.vol && data.vol[i]) || (data.volume && data.volume[i]) || 0)
        });
      }
    } else if (Array.isArray(data)) {
      for (var j = 0; j < data.length; j++) {
        var k = data[j];
        if (Array.isArray(k)) {
          var tt = Number(k[0]);
          if (tt < 100000000000) tt = tt * 1000;
          candles.push({ t: tt, o: Number(k[1]), o2: undefined, h: Number(k[2]), l: Number(k[3]), c: Number(k[4]), v: Number(k[5] || 0) });
        } else if (k && typeof k === 'object') {
          var tk = Number(k.t || k.time || k.timestamp || 0);
          if (tk < 100000000000 && tk > 0) tk = tk * 1000;
          candles.push({
            t: tk,
            o: Number(k.o != null ? k.o : k.open),
            h: Number(k.h != null ? k.h : k.high),
            l: Number(k.l != null ? k.l : k.low),
            c: Number(k.c != null ? k.c : k.close),
            v: Number(k.v != null ? k.v : (k.volume || k.vol || 0))
          });
        }
      }
    }
    candles = candles.filter(function (c) {
      return isNum(c.o) && isNum(c.h) && isNum(c.l) && isNum(c.c) && c.t > 0;
    });
    candles.sort(function (a, b) { return a.t - b.t; });
    // De-duplicate by timestamp (keep last)
    var dedup = [];
    for (var m = 0; m < candles.length; m++) {
      if (dedup.length && dedup[dedup.length - 1].t === candles[m].t) dedup[dedup.length - 1] = candles[m];
      else dedup.push(candles[m]);
    }
    return dedup;
  }

  function resample(candles, minutes) {
    var bucketMs = minutes * 60000;
    var out = [];
    var current = null;
    for (var i = 0; i < candles.length; i++) {
      var c = candles[i];
      var bucket = Math.floor(c.t / bucketMs) * bucketMs;
      if (!current || current.t !== bucket) {
        current = { t: bucket, o: c.o, h: c.h, l: c.l, c: c.c, v: c.v };
        out.push(current);
      } else {
        current.h = Math.max(current.h, c.h);
        current.l = Math.min(current.l, c.l);
        current.c = c.c;
        current.v += c.v;
      }
    }
    return out;
  }

  function emaSeries(values, period) {
    var out = new Array(values.length).fill(null);
    if (values.length < period) return out;
    var k = 2 / (period + 1);
    var sum = 0, i;
    for (i = 0; i < period; i++) sum += values[i];
    var prev = sum / period;
    out[period - 1] = prev;
    for (i = period; i < values.length; i++) { prev = values[i] * k + prev * (1 - k); out[i] = prev; }
    return out;
  }
  function emaLast(values, period) {
    var s = emaSeries(values, period);
    for (var i = s.length - 1; i >= 0; i--) if (s[i] != null) return s[i];
    return null;
  }

  function rsiSeries(closes, period) {
    period = period || 14;
    var out = new Array(closes.length).fill(null);
    if (closes.length <= period) return out;
    var gains = 0, losses = 0, i, diff;
    for (i = 1; i <= period; i++) {
      diff = closes[i] - closes[i - 1];
      if (diff >= 0) gains += diff; else losses -= diff;
    }
    var avgGain = gains / period, avgLoss = losses / period;
    out[period] = avgLoss === 0 ? 100 : 100 - (100 / (1 + avgGain / avgLoss));
    for (i = period + 1; i < closes.length; i++) {
      diff = closes[i] - closes[i - 1];
      avgGain = (avgGain * (period - 1) + (diff > 0 ? diff : 0)) / period;
      avgLoss = (avgLoss * (period - 1) + (diff < 0 ? -diff : 0)) / period;
      out[i] = avgLoss === 0 ? 100 : 100 - (100 / (1 + avgGain / avgLoss));
    }
    return out;
  }

  function atrSeries(candles, period) {
    period = period || 14;
    var out = new Array(candles.length).fill(null);
    if (candles.length <= period) return out;
    var trs = [0], i;
    for (i = 1; i < candles.length; i++) {
      var c = candles[i], p = candles[i - 1];
      trs.push(Math.max(c.h - c.l, Math.abs(c.h - p.c), Math.abs(c.l - p.c)));
    }
    var sum = 0;
    for (var j = 1; j <= period; j++) sum += trs[j];
    var prev = sum / period;
    out[period] = prev;
    for (var m = period + 1; m < candles.length; m++) { prev = (prev * (period - 1) + trs[m]) / period; out[m] = prev; }
    return out;
  }
  function atrLast(candles, period) {
    var s = atrSeries(candles, period);
    for (var i = s.length - 1; i >= 0; i--) if (s[i] != null) return s[i];
    return candles.length ? candles[candles.length - 1].h - candles[candles.length - 1].l : null;
  }

  // Session VWAP (resets at 00:00 UTC day boundary of the provided series' last day)
  function vwapSeries(candles) {
    var out = new Array(candles.length).fill(null);
    var cumPV = 0, cumV = 0, currentDay = null;
    for (var i = 0; i < candles.length; i++) {
      var c = candles[i];
      var day = Math.floor(c.t / 86400000);
      if (day !== currentDay) { currentDay = day; cumPV = 0; cumV = 0; }
      var typical = (c.h + c.l + c.c) / 3;
      var vol = c.v > 0 ? c.v : 1;
      cumPV += typical * vol;
      cumV += vol;
      out[i] = cumV > 0 ? cumPV / cumV : null;
    }
    return out;
  }

  /* -------- Volume Profile --------
     Builds a price-bucketed profile over the given candles.
     Returns POC, VAH, VAL (70% value area), plus HVN/LVN lists. */
  function volumeProfile(candles, rows, valueAreaPct) {
    rows = rows || 40;
    valueAreaPct = valueAreaPct || 0.70;
    if (!candles || candles.length < 10) return null;
    var min = Infinity, max = -Infinity, i, c;
    for (i = 0; i < candles.length; i++) { c = candles[i]; if (c.l < min) min = c.l; if (c.h > max) max = c.h; }
    if (!isFinite(min) || !isFinite(max) || max <= min) return null;
    var step = (max - min) / rows;
    var buckets = new Array(rows).fill(0);
    var total = 0;
    for (i = 0; i < candles.length; i++) {
      c = candles[i];
      var typical = (c.h + c.l + c.c) / 3;
      var idx = Math.floor((typical - min) / step);
      if (idx < 0) idx = 0;
      if (idx >= rows) idx = rows - 1;
      // Spread the candle volume across the buckets its range touches.
      var from = Math.max(0, Math.floor((c.l - min) / step));
      var to = Math.min(rows - 1, Math.floor((c.h - min) / step));
      var span = Math.max(1, to - from + 1);
      var per = (c.v > 0 ? c.v : 1) / span;
      for (var b = from; b <= to; b++) buckets[b] += per;
      total += (c.v > 0 ? c.v : 1);
      void idx;
    }
    var pocIdx = 0;
    for (i = 1; i < rows; i++) if (buckets[i] > buckets[pocIdx]) pocIdx = i;
    var target = total * valueAreaPct;
    var acc = buckets[pocIdx];
    var lo = pocIdx, hi = pocIdx;
    while (acc < target && (lo > 0 || hi < rows - 1)) {
      var nextLo = lo > 0 ? buckets[lo - 1] : -1;
      var nextHi = hi < rows - 1 ? buckets[hi + 1] : -1;
      if (nextHi >= nextLo) { hi++; acc += Math.max(0, nextHi); }
      else { lo--; acc += Math.max(0, nextLo); }
    }
    function bucketPrice(idx) { return min + (idx + 0.5) * step; }
    var avgBucket = total / rows;
    var hvn = [], lvn = [];
    for (i = 0; i < rows; i++) {
      if (buckets[i] >= avgBucket * 1.5) hvn.push(bucketPrice(i));
      if (buckets[i] <= avgBucket * 0.4 && buckets[i] > 0) lvn.push(bucketPrice(i));
    }
    return {
      poc: bucketPrice(pocIdx),
      vah: min + (hi + 1) * step,
      val: min + lo * step,
      min: min, max: max, step: step,
      totalVolume: total,
      hvn: hvn, lvn: lvn,
      candleCount: candles.length
    };
  }

  function swingPoints(candles, pivot) {
    pivot = pivot || 3;
    var highs = [], lows = [];
    for (var i = pivot; i < candles.length - pivot; i++) {
      var isHigh = true, isLow = true;
      for (var j = 1; j <= pivot; j++) {
        if (candles[i].h < candles[i - j].h || candles[i].h < candles[i + j].h) isHigh = false;
        if (candles[i].l > candles[i - j].l || candles[i].l > candles[i + j].l) isLow = false;
      }
      if (isHigh) highs.push({ index: i, t: candles[i].t, price: candles[i].h });
      if (isLow) lows.push({ index: i, t: candles[i].t, price: candles[i].l });
    }
    return { highs: highs, lows: lows };
  }


  /* -------- ADX (Wilder) -------- */
  function adxSeries(candles, period) {
    period = period || 14;
    var n = candles.length;
    var out = new Array(n).fill(null);
    if (n <= period * 2) return out;
    var tr = [0], plusDM = [0], minusDM = [0];
    for (var i = 1; i < n; i++) {
      var c = candles[i], prev = candles[i - 1];
      tr.push(Math.max(c.h - c.l, Math.abs(c.h - prev.c), Math.abs(c.l - prev.c)));
      var up = c.h - prev.h, down = prev.l - c.l;
      plusDM.push(up > down && up > 0 ? up : 0);
      minusDM.push(down > up && down > 0 ? down : 0);
    }
    function wilderSmooth(arr) {
      var res = new Array(n).fill(null);
      var sum = 0;
      for (var i = 1; i <= period; i++) sum += arr[i];
      res[period] = sum;
      for (var j = period + 1; j < n; j++) res[j] = res[j - 1] - res[j - 1] / period + arr[j];
      return res;
    }
    var sTR = wilderSmooth(tr), sPlus = wilderSmooth(plusDM), sMinus = wilderSmooth(minusDM);
    var dx = new Array(n).fill(null);
    for (var k = period; k < n; k++) {
      if (!sTR[k]) continue;
      var pDI = 100 * sPlus[k] / sTR[k];
      var mDI = 100 * sMinus[k] / sTR[k];
      var denom = pDI + mDI;
      dx[k] = denom > 0 ? 100 * Math.abs(pDI - mDI) / denom : 0;
    }
    var firstIdx = -1, acc = 0, cnt = 0;
    for (var m2 = period; m2 < n; m2++) {
      if (dx[m2] == null) continue;
      acc += dx[m2]; cnt++;
      if (cnt === period) { firstIdx = m2; out[m2] = acc / period; break; }
    }
    if (firstIdx < 0) return out;
    for (var q = firstIdx + 1; q < n; q++) {
      if (dx[q] == null) { out[q] = out[q - 1]; continue; }
      out[q] = (out[q - 1] * (period - 1) + dx[q]) / period;
    }
    return out;
  }
  function adxLast(candles, period) {
    var s = adxSeries(candles, period);
    for (var i = s.length - 1; i >= 0; i--) if (s[i] != null) return s[i];
    return null;
  }

  /* Percentile of the current ATR inside its own recent distribution (0-100) */
  function atrPercentile(candles, period, lookback) {
    period = period || 14;
    lookback = lookback || 120;
    var series = atrSeries(candles, period).filter(function (v) { return v != null; });
    if (series.length < 30) return null;
    var windowVals = series.slice(-lookback);
    var current = windowVals[windowVals.length - 1];
    var below = 0, equal = 0;
    for (var i = 0; i < windowVals.length; i++) {
      if (windowVals[i] < current) below++;
      else if (windowVals[i] === current) equal++;
    }
    // Mid-rank percentile: a perfectly steady ATR reads ~50 (neutral),
    // not 0, so steady-but-tradable volatility is never misread as "dead".
    return Math.round(((below + equal / 2) / windowVals.length) * 100);
  }

  /* -------- Market Regime (V34, V37 anchored) --------
     Classifies the tape so scalp.js can enable only the
     strategies that fit the current conditions:
       volatile : ATR percentile >= 90 AND an absolute ATR/price
                  spike (or an extreme absolute spike alone)
       dead     : ATR percentile <= 8 AND an absolutely tiny
                  ATR/price (or a comatose ATR/price alone)
       trend    : ADX >= 25 with a clear EMA200 direction
       range    : everything else (ADX < 25) */
  function marketRegime(candles) {
    candles = sanitizeCandles(candles);
    if (!candles || candles.length < 60) return { type: 'unknown', direction: null, adx: null, atrPercentile: null, atr: null };
    var closes = candles.map(function (c) { return c.c; });
    var atr = atrLast(candles, 14);
    var pct = atrPercentile(candles, 14, 120);
    var adx = adxLast(candles, 14);
    var ema200 = emaLast(closes, 200) || emaLast(closes, 50);
    var last = candles[candles.length - 1].c;
    var direction = ema200 != null ? (last > ema200 ? 'LONG' : 'SHORT') : null;
    // V37: the percentile ALONE mislabels ordinary tape. It is a rank
    // inside its own 2h window, so a perfectly normal ATR (e.g. 1.9,
    // ADX 33) can sit at percentile 3 after a wild two hours and the
    // market was declared "dead" (all strategies blocked); likewise a
    // normal ATR of 1.8 at percentile 97 in a calm window was declared
    // "volatile" (trend strategies blocked, thresholds raised). Both
    // extremes are now anchored to the absolute ATR/price band too:
    //   dead     : pct <= 8 AND atr/price < 0.0003  (or atr/price < 0.00012 at any pct)
    //   volatile : pct >= 90 AND atr/price > 0.0009 (or atr/price > 0.0016 at any pct)
    // On $4,000 gold those bands are roughly: dead < $1.2/min,
    // spike > $3.6/min, extreme spike > $6.4/min, comatose < $0.5/min.
    var ratio = (atr != null && last) ? atr / last : null;
    var type;
    if (ratio != null && ratio < 0.00012) type = 'dead';
    else if (ratio != null && ratio > 0.0016) type = 'volatile';
    else if (pct != null && pct <= 8 && ratio != null && ratio < 0.0003) type = 'dead';
    else if (pct != null && pct >= 90 && ratio != null && ratio > 0.0009) type = 'volatile';
    else if (adx != null && adx >= 25 && direction) type = 'trend';
    else type = 'range';
    return {
      type: type, direction: direction,
      adx: adx != null ? Math.round(adx * 10) / 10 : null,
      atrPercentile: pct, atr: atr,
      atrRatio: ratio,
      ema200: ema200
    };
  }

  /* Candle store used by content.js.
     V35: native MEXC candles per timeframe are stored when the
     caller provides them (Min1/Min5/Min15 fetched separately).
     Resampling 300x1m was NOT enough for a real EMA200 on 5m
     (only 60 bars) - that silently degraded trend filters.
     Resample remains only as a fallback. */
  var store = { candles1m: [], candles5m: [], candles15m: [] };
  /* V39: boundary sanitation. One malformed element (null, NaN
     fields) in a candle array used to crash resample() on its .t
     access and kill the whole poll cycle. The store now only ever
     holds candles with finite t/o/h/l/c. */
  function validCandle(c) {
    return !!c && typeof c === 'object' &&
      isFinite(c.t) && isFinite(c.o) && isFinite(c.h) && isFinite(c.l) && isFinite(c.c);
  }
  function sanitizeCandles(arr) {
    if (!Array.isArray(arr)) return [];
    return arr.filter(validCandle);
  }

  function setCandles(candles1m, candles5mNative, candles15mNative) {
    store.candles1m = sanitizeCandles(candles1m);
    var native5 = sanitizeCandles(candles5mNative);
    var native15 = sanitizeCandles(candles15mNative);
    store.candles5m = native5.length >= 50 ? native5 : resample(store.candles1m, 5);
    store.candles15m = native15.length >= 30 ? native15 : resample(store.candles1m, 15);
    return store;
  }
  function getCandles(tf) {
    if (tf === '5m') return store.candles5m;
    if (tf === '15m') return store.candles15m;
    return store.candles1m;
  }

  window.AnalysisEngine = {
    VERSION: '42.0.0',
    normalizeKlinesResponse: normalizeKlinesResponse,
    resample: resample,
    emaSeries: emaSeries,
    emaLast: emaLast,
    rsiSeries: rsiSeries,
    atrSeries: atrSeries,
    atrLast: atrLast,
    vwapSeries: vwapSeries,
    volumeProfile: volumeProfile,
    swingPoints: swingPoints,
    adxSeries: adxSeries,
    adxLast: adxLast,
    atrPercentile: atrPercentile,
    marketRegime: marketRegime,
    setCandles: setCandles,
    getCandles: getCandles
  };

  console.log('[GoldScalp Pro V42] analysis.js loaded.');
})();
