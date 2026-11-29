/* ============================================================
   scalp.js - GoldScalp Pro V42.0.0
   Strategy engine for XAU_USDT (MEXC Futures).

   Strategies:
     1) GOLD_PRIME      Liquidity sweep + RSI divergence +
                        EMA200 (5m) trend filter + CVD gate.
     2) SESSION_ORB     London (08:00-08:15 London) and
                        New York (09:30-09:45 NY) opening-range
                        breakout, first break only.
     3) TREND_PULLBACK  5m trend + pullback to EMA21/VWAP on 1m
                        + RSI reset + bullish/bearish trigger.
     4) MEAN_REVERSION  RSI extreme AT a Volume Profile edge
                        (VAL/VAH) + reversal candle. Never blind.

   Risk: ATR-based SL, smart TP from Volume Profile with the
   configured R:R as the cap/floor, score >= minScore,
   entry TTL and per-strategy cooldown enforced downstream
   by signals.js (and re-checked here).
   Exposes: window.ScalpEngine
   ============================================================ */
(function () {
  'use strict';

  var VERSION = '42.0.0';
  var A = window.AnalysisEngine;

  var CONFIG = {
    symbol: 'XAU_USDT',
    ttlMs: 150000,
    minScore: 65,
    riskReward: 2,
    cooldownMs: 180000,
    rsiPeriod: 14,
    atrPeriod: 14,
    emaTrendPeriod: 200,
    cvdRequired: true,
    cvdMinStrength: 60,
    cvdHardRejectStrength: 40,
    sweepLookback: 20,
    vpLookbackCandles: 240,
    sessionPenaltyAsia: -18,
    sessionPenaltyOffHours: -10,
    sessionBonusLondon: 8,
    sessionBonusNewYork: 10,
    sessionBonusOverlap: 14,
    enabledStrategies: { goldPrime: true, sessionORB: true, trendPullback: true, meanReversion: true, asianSweep: true, smc: true }
  };

  var state = {
    lastSignalAt: {},
    orb: {
      london: { dateKey: null, high: null, low: null, ready: false, broken: false },
      newyork: { dateKey: null, high: null, low: null, ready: false, broken: false }
    },
    watchlist: [],
    lastRegime: null,
    lastBias15: null
  };

  function clamp(v, a, b) { return Math.max(a, Math.min(b, v)); }
  function isNum(v) { return typeof v === 'number' && isFinite(v); }
  function rp(v) { return isNum(v) ? Math.round(v * 100) / 100 : v; }
  function uid() { return 'sig_' + Date.now().toString(36) + '_' + Math.random().toString(36).slice(2, 8); }
  function log() { var a = ['[Scalp V' + VERSION + ']']; for (var i = 0; i < arguments.length; i++) a.push(arguments[i]); console.log.apply(console, a); }

  function setSettings(settings) {
    if (!settings) return;
    if (typeof settings.minScore === 'number') CONFIG.minScore = settings.minScore;
    if (typeof settings.ttlSeconds === 'number') CONFIG.ttlMs = settings.ttlSeconds * 1000;
    if (typeof settings.riskReward === 'number') CONFIG.riskReward = settings.riskReward;
    if (settings.symbol) CONFIG.symbol = settings.symbol;
    if (settings.strategies) CONFIG.enabledStrategies = Object.assign({}, CONFIG.enabledStrategies, settings.strategies);
  }

  /* ---------------- Time / Sessions ---------------- */
  var _fmtCache = {};
  function zonedParts(date, tz) {
    try {
      // V36: cache the formatter per timezone - constructing one per
      // candle (600+ per scan) is needlessly slow on mobile browsers.
      var fmt = _fmtCache[tz];
      if (!fmt) {
        fmt = new Intl.DateTimeFormat('en-US', { timeZone: tz, hour12: false, year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' });
        _fmtCache[tz] = fmt;
      }
      var parts = fmt.formatToParts(date), map = {};
      for (var i = 0; i < parts.length; i++) map[parts[i].type] = parts[i].value;
      return { dateKey: map.year + '-' + map.month + '-' + map.day, minutes: (parseInt(map.hour, 10) % 24) * 60 + parseInt(map.minute, 10) };
    } catch (e) {
      return { dateKey: date.toISOString().slice(0, 10), minutes: date.getUTCHours() * 60 + date.getUTCMinutes() };
    }
  }
  function getSessionInfo(ts) {
    var d = new Date(ts || Date.now());
    var london = zonedParts(d, 'Europe/London');
    var ny = zonedParts(d, 'America/New_York');
    var isLondon = london.minutes >= 480 && london.minutes < 1020;
    var isNY = ny.minutes >= 570 && ny.minutes < 960;
    var name = 'off-hours', adj = CONFIG.sessionPenaltyOffHours;
    if (isLondon && isNY) { name = 'london-ny-overlap'; adj = CONFIG.sessionBonusOverlap; }
    else if (isNY) { name = 'new-york'; adj = CONFIG.sessionBonusNewYork; }
    else if (isLondon) { name = 'london'; adj = CONFIG.sessionBonusLondon; }
    else if (ny.minutes >= 1140 || ny.minutes < 180) { name = 'asia'; adj = CONFIG.sessionPenaltyAsia; }
    return { name: name, adjustment: adj, isLondon: isLondon, isNY: isNY, london: london, ny: ny };
  }

  /* ---------------- CVD gate (from flow.js) ---------------- */
  function getFlow() {
    try { if (window.FlowEngine && window.FlowEngine.getSnapshot) return window.FlowEngine.getSnapshot(); } catch (e) {}
    return null;
  }
  function checkCVD(direction, candles1m) {
    var flow = getFlow();
    if (!flow || !flow.cvdSeries || flow.cvdSeries.length < 2) {
      return { confirmed: false, strength: 0, hardReject: true, reason: 'FLOW_DATA_MISSING', slope: null, deltaSum: null, divergence: false };
    }
    // V40: stale flow is no flow. The snapshot stamps lastTradeAt
    // with the newest deal's exchange time; if the deals feed dies
    // (network/MEXC), CVD would otherwise keep "confirming" new
    // trades on minutes-old data indefinitely.
    if (flow.lastTradeAt && Date.now() - flow.lastTradeAt > 180000) {
      return { confirmed: false, strength: 0, hardReject: true, reason: 'FLOW_STALE', slope: null, deltaSum: null, divergence: false };
    }
    var series = flow.cvdSeries;
    var n = Math.min(3, series.length - 1);
    var slope = series[series.length - 1].cvd - series[series.length - 1 - n].cvd;
    var deltas = flow.deltaSeries || [];
    var deltaSum = 0, counted = 0;
    for (var i = deltas.length - 1; i >= 0 && counted < 3; i--, counted++) deltaSum += Number(deltas[i]) || 0;
    if (!counted) deltaSum = flow.lastDelta || 0;
    var isLong = direction === 'LONG';
    var slopeOk = isLong ? slope > 0 : slope < 0;
    var deltaOk = isLong ? deltaSum > 0 : deltaSum < 0;
    // V35: pressure is read from the rolling 30-minute window, not the
    // cumulative since-page-load totals (which go stale and barely move).
    var pressure = null;
    if (typeof flow.buyPressureWindow === 'number' || typeof flow.sellPressureWindow === 'number') {
      pressure = isLong ? flow.buyPressureWindow : flow.sellPressureWindow;
    } else {
      pressure = isLong ? flow.buyPressure : flow.sellPressure;
    }
    var pressureOk = typeof pressure === 'number' && pressure >= 0.55;

    // CVD divergence over the last 20 minutes
    var divergence = false;
    if (candles1m.length >= 10 && series.length >= 10) {
      var pSlice = candles1m.slice(-20), cSlice = series.slice(-20);
      var half = Math.floor(Math.min(pSlice.length, cSlice.length) / 2);
      if (half >= 3) {
        var p1 = pSlice.slice(0, half), p2 = pSlice.slice(half);
        var c1 = cSlice.slice(0, half), c2 = cSlice.slice(half);
        function ext(list, key, mode) {
          var v = mode === 'min' ? Infinity : -Infinity;
          for (var j = 0; j < list.length; j++) { var x = key ? list[j][key] : (mode === 'min' ? list[j].l : list[j].h); v = mode === 'min' ? Math.min(v, x) : Math.max(v, x); }
          return v;
        }
        if (isLong) divergence = ext(p2, null, 'min') < ext(p1, null, 'min') && ext(c2, 'cvd', 'min') > ext(c1, 'cvd', 'min');
        else divergence = ext(p2, null, 'max') > ext(p1, null, 'max') && ext(c2, 'cvd', 'max') < ext(c1, 'cvd', 'max');
      }
    }

    var strength = 0;
    if (slopeOk) strength += 35;
    if (deltaOk) strength += 30;
    if (pressureOk) strength += 20;
    if (typeof pressure === 'number' && pressure >= 0.65) strength += 5;
    if (divergence) strength += 15;
    strength = clamp(strength, 0, 100);
    return {
      confirmed: !!(slopeOk && deltaOk && strength >= CONFIG.cvdMinStrength),
      strength: strength,
      hardReject: strength < CONFIG.cvdHardRejectStrength,
      reason: slopeOk && deltaOk ? (strength >= CONFIG.cvdMinStrength ? 'CVD_CONFIRMED' : 'CVD_TOO_WEAK') : (!slopeOk ? 'CVD_SLOPE_AGAINST' : 'CVD_DELTA_AGAINST'),
      slope: slope, deltaSum: deltaSum, pressure: pressure, divergence: divergence,
      cvdValue: flow.cvd
    };
  }

  /* ---------------- Helpers ---------------- */
  function highest(candles, from, to) { var m = -Infinity; for (var i = Math.max(0, from); i <= to && i < candles.length; i++) m = Math.max(m, candles[i].h); return m === -Infinity ? null : m; }
  function lowest(candles, from, to) { var m = Infinity; for (var i = Math.max(0, from); i <= to && i < candles.length; i++) m = Math.min(m, candles[i].l); return m === Infinity ? null : m; }

  function detectSweep(candles, atr) {
    var n = candles.length;
    if (n < CONFIG.sweepLookback + 2 || !atr) return { type: null };
    var last = candles[n - 1];
    var prevHigh = highest(candles, n - 2 - CONFIG.sweepLookback, n - 2);
    var prevLow = lowest(candles, n - 2 - CONFIG.sweepLookback, n - 2);
    var minWick = atr * 0.25, range = Math.max(last.h - last.l, 0.0001);
    if (prevHigh != null && last.h > prevHigh + minWick && last.c < prevHigh) {
      return { type: 'SHORT', level: prevHigh, wickRatio: (last.h - Math.max(last.o, last.c)) / range };
    }
    if (prevLow != null && last.l < prevLow - minWick && last.c > prevLow) {
      return { type: 'LONG', level: prevLow, wickRatio: (Math.min(last.o, last.c) - last.l) / range };
    }
    return { type: null };
  }

  function detectRSIDivergence(candles, rsi) {
    var swings = A.swingPoints(candles, 3);
    var out = { bullish: false, bearish: false, detail: 'none' };
    var lows = swings.lows.filter(function (s) { return rsi[s.index] != null; });
    var highs = swings.highs.filter(function (s) { return rsi[s.index] != null; });
    var lastIdx = candles.length - 1;
    if (lows.length >= 2) {
      var a = lows[lows.length - 2], b = lows[lows.length - 1];
      if (b.price < a.price && rsi[b.index] > rsi[a.index] && lastIdx - b.index <= 5) { out.bullish = true; out.detail = 'bullish-regular'; }
    }
    if (highs.length >= 2) {
      var c = highs[highs.length - 2], d = highs[highs.length - 1];
      if (d.price > c.price && rsi[d.index] < rsi[c.index] && lastIdx - d.index <= 5) { out.bearish = true; out.detail = 'bearish-regular'; }
    }
    return out;
  }

  function getVolumeProfile(candles1m) {
    if (!A || !A.volumeProfile) return null;
    return A.volumeProfile(candles1m.slice(-CONFIG.vpLookbackCandles), 40, 0.70);
  }

  /* Smart targets: TP1 = first VP level inside 1R..2R (else 1.5R),
     TP2 = configured R:R, extended to the next VP level up to 2.5R. */
  function smartTargets(direction, entry, sl, vp) {
    var risk = Math.abs(entry - sl);
    if (!isNum(risk) || risk <= 0) return null;
    var sign = direction === 'LONG' ? 1 : -1;
    var tp2Distance = risk * CONFIG.riskReward;
    var levels = [];
    if (vp) {
      levels = [vp.poc, vp.vah, vp.val].concat(vp.hvn || []);
    }
    var inDirection = levels.filter(function (lv) {
      var d = (lv - entry) * sign;
      return d >= risk * 0.9 && d <= risk * 2.5;
    }).sort(function (a, b) { return Math.abs(a - entry) - Math.abs(b - entry); });

    var tp1, tp1Source;
    if (inDirection.length) { tp1 = inDirection[0]; tp1Source = 'volume-profile'; }
    else { tp1 = entry + sign * risk * 1.5; tp1Source = 'fixed-1.5R'; }

    var tp2 = entry + sign * tp2Distance;
    var beyond = inDirection.filter(function (lv) { return Math.abs(lv - entry) >= tp2Distance * 0.95; });
    if (beyond.length) tp2 = beyond[0];
    if ((tp2 - entry) * sign <= (tp1 - entry) * sign) tp2 = entry + sign * risk * CONFIG.riskReward;
    // V36 invariant: TP2 must sit clearly beyond TP1 in the trade
    // direction - at least 0.25R of separation, else it is pushed to
    // TP1 + 0.5R. The old reset above could leave TP2 behind TP1
    // (TP1 from a VP level at 2.4R, TP2 reset to the plain 2R), and
    // even a microscopic pre-rounding gap collapses to TP2 == TP1
    // once prices are rounded to cents.
    var tp1Dist = Math.abs(tp1 - entry);
    if ((tp2 - entry) * sign <= tp1Dist + risk * 0.25) tp2 = entry + sign * (tp1Dist + risk * 0.5);
    return { tp1: rp(tp1), tp2: rp(tp2), tp1Source: tp1Source, risk: rp(risk) };
  }

  function finalize(strategy, direction, entry, sl, session, scoreCtx, meta) {
    // V38 NOISE FLOOR: a stop closer than max($1.50, 0.75 x ATR) sits
    // INSIDE the market's ordinary one-candle noise (the MEXC gold
    // spread alone runs ~$0.3-0.5). Such a signal is stopped out in
    // seconds no matter how good the setup looks - proven live on
    // 2026-11-19: a Trend Pullback SHORT with a $0.96 stop against
    // ATR $1.29 was hit by the very next 1m candle. When the
    // structure offers no invalidation beyond the noise, the correct
    // trade is NO trade: reject here, centrally, for all strategies.
    var atrRef = meta && isNum(meta.atr) ? meta.atr : null;
    var riskNow = Math.abs(entry - sl);
    var minRisk = Math.max(1.50, atrRef ? atrRef * 0.75 : 0);
    if (!(riskNow >= minRisk)) {
      log('Rejected: stop inside noise', strategy, direction, 'risk=' + rp(riskNow), '< minRisk=' + rp(minRisk), 'atr=' + (atrRef != null ? rp(atrRef) : 'n/a'));
      return null;
    }
    var targets = smartTargets(direction, entry, sl, meta && meta.volumeProfile);
    if (!targets) return null;
    var scored = window.ScoreEngine
      ? window.ScoreEngine.evaluate(Object.assign({}, scoreCtx, { minScore: CONFIG.minScore }))
      : { score: scoreCtx.baseScore || 50, passed: (scoreCtx.baseScore || 50) >= CONFIG.minScore, reasons: scoreCtx.reasons || [] };
    if (!scored.passed) { log('Rejected by score', strategy, direction, scored.score, '<', CONFIG.minScore); return null; }
    var key = strategy + '_' + direction;
    if (Date.now() - (state.lastSignalAt[key] || 0) < CONFIG.cooldownMs) { log('Rejected by cooldown', strategy, direction); return null; }
    state.lastSignalAt[key] = Date.now();
    var ts = Date.now();
    var signal = {
      id: uid(), symbol: CONFIG.symbol, strategy: strategy, direction: direction,
      side: direction === 'LONG' ? 'BUY' : 'SELL',
      entry: rp(entry), stopLoss: rp(sl),
      takeProfit1: targets.tp1, takeProfit: targets.tp2, takeProfit2: targets.tp2,
      tp1Source: targets.tp1Source,
      risk: targets.risk, riskReward: CONFIG.riskReward,
      score: scored.score, scoreComponents: scored.components || {},
      reasons: scored.reasons || scoreCtx.reasons || [],
      session: session.name, ttlMs: CONFIG.ttlMs, ttlSeconds: CONFIG.ttlMs / 1000,
      createdAt: ts, expiresAt: ts + CONFIG.ttlMs, version: VERSION,
      meta: meta || {}
    };
    log('SIGNAL', strategy, direction, 'entry=' + signal.entry, 'SL=' + signal.stopLoss, 'TP1=' + signal.takeProfit1, 'TP2=' + signal.takeProfit, 'score=' + signal.score);
    return signal;
  }

  function volatilityOk(atr, price) {
    if (!atr || !price) return false;
    var ratio = atr / price;
    return ratio >= 0.00015 && ratio <= 0.004; // avoid dead tape and news spikes
  }

  /* ---------------- 1) GOLD PRIME ---------------- */
  function evaluateGoldPrime(c1, c5, session, vp) {
    if (c1.length < 60 || c5.length < 60) return null;
    var closes1 = c1.map(function (x) { return x.c; });
    var closes5 = c5.map(function (x) { return x.c; });
    var rsi = A.rsiSeries(closes1, CONFIG.rsiPeriod);
    var atr = A.atrLast(c1, CONFIG.atrPeriod);
    var ema200Real = A.emaLast(closes5, CONFIG.emaTrendPeriod);
    var ema200 = ema200Real || A.emaLast(closes5, 50);
    var emaLabel = ema200Real != null ? 'ema200-5m' : 'ema50-5m-fallback';
    var last = c1[c1.length - 1];
    if (!atr || ema200 == null) return null;

    var sweep = detectSweep(c1, atr);
    if (!sweep.type) return null;
    var direction = sweep.type;
    var div = detectRSIDivergence(c1, rsi);
    if (direction === 'LONG' ? !div.bullish : !div.bearish) return null;
    var trendOk = direction === 'LONG' ? last.c > ema200 : last.c < ema200;
    if (!trendOk) return null;

    var cvd = checkCVD(direction, c1);
    if (CONFIG.cvdRequired && !cvd.confirmed) {
      state.watchlist.push({ at: Date.now(), strategy: 'GOLD_PRIME', direction: direction, price: last.c, reason: cvd.reason, strength: cvd.strength });
      if (state.watchlist.length > 50) state.watchlist.shift();
      log('Gold Prime rejected by CVD gate:', direction, cvd.reason, 'strength=' + cvd.strength);
      return null;
    }
    // V34: micro structure shift confirmation (close through the last
    // opposing swing) upgrades conviction but is not a hard requirement.
    var structureShift = false;
    try {
      var recentSwings = A.swingPoints(c1.slice(-32), 2);
      if (direction === 'LONG' && recentSwings.highs.length) {
        structureShift = last.c > recentSwings.highs[recentSwings.highs.length - 1].price;
      } else if (direction === 'SHORT' && recentSwings.lows.length) {
        structureShift = last.c < recentSwings.lows[recentSwings.lows.length - 1].price;
      }
    } catch (e) { structureShift = false; }
    var sl = direction === 'LONG' ? last.l - atr * 0.15 : last.h + atr * 0.15;
    var vpConfluence = false;
    if (vp) {
      var nearLevel = Math.min(Math.abs(last.c - vp.val), Math.abs(last.c - vp.vah), Math.abs(last.c - vp.poc));
      vpConfluence = nearLevel <= atr * 1.2;
    }
    return finalize('GOLD_PRIME', direction, last.c, sl, session, {
      baseScore: 58, strategy: 'GOLD_PRIME', direction: direction,
      trendAligned: true, flowStrength: cvd.strength,
      momentum: structureShift ? 86 : 74, sessionAdjustment: session.adjustment,
      volatilityOk: volatilityOk(atr, last.c), vpConfluence: vpConfluence,
      riskQuality: 75,
      reasons: ['liquidity-sweep@' + rp(sweep.level), 'rsi-divergence:' + div.detail, emaLabel + '-trend-ok', 'cvd:' + cvd.reason + ' strength=' + cvd.strength].concat(structureShift ? ['structure-shift-confirmed'] : [])
    }, {
      sweptLevel: rp(sweep.level), wickRatio: Number(sweep.wickRatio.toFixed(3)),
      rsi: rsi[rsi.length - 1] != null ? Number(rsi[rsi.length - 1].toFixed(1)) : null,
      ema200_5m: rp(ema200), atr: rp(atr), volumeProfile: vp,
      cvd: { strength: cvd.strength, slope: cvd.slope, deltaSum: cvd.deltaSum, divergence: cvd.divergence, value: cvd.cvdValue }
    });
  }

  /* ---------------- 2) SESSION ORB ---------------- */
  function updateORB(which, candles, zoned, startMin, endMin) {
    var orb = state.orb[which];
    if (orb.dateKey !== zoned.dateKey) state.orb[which] = orb = { dateKey: zoned.dateKey, high: null, low: null, ready: false, broken: false };
    for (var i = 0; i < candles.length; i++) {
      var c = candles[i]; if (!c.t) continue;
      var p = zonedParts(new Date(c.t), which === 'london' ? 'Europe/London' : 'America/New_York');
      if (p.dateKey === zoned.dateKey && p.minutes >= startMin && p.minutes < endMin) {
        orb.high = orb.high == null ? c.h : Math.max(orb.high, c.h);
        orb.low = orb.low == null ? c.l : Math.min(orb.low, c.l);
      }
    }
    if (zoned.minutes >= endMin && orb.high != null && orb.low != null) orb.ready = true;
    return orb;
  }
  function evaluateSessionORB(c1, session, vp) {
    if (c1.length < 40) return null;
    var atr = A.atrLast(c1, CONFIG.atrPeriod);
    if (!atr) return null;
    var ranges = [
      { which: 'newyork', label: 'NY_ORB', zoned: session.ny, start: 570, end: 585 },
      { which: 'london', label: 'LONDON_ORB', zoned: session.london, start: 480, end: 495 }
    ];
    var last = c1[c1.length - 1], prev = c1[c1.length - 2];
    for (var r = 0; r < ranges.length; r++) {
      var cfg = ranges[r];
      var orb = updateORB(cfg.which, c1, cfg.zoned, cfg.start, cfg.end);
      if (!orb.ready || orb.broken) continue;
      var range = orb.high - orb.low;
      if (range < atr * 0.35 || range > atr * 2.2) continue;
      var direction = null, sl = null;
      // V38: the breakout close must CLEAR the range edge by
      // >= 0.15 x ATR - a close poking 0.01 past the line is noise
      // straddling it, not a breakout.
      if (prev.c <= orb.high && last.c > orb.high && last.c - orb.high >= atr * 0.15) { direction = 'LONG'; sl = orb.low; }
      else if (prev.c >= orb.low && last.c < orb.low && orb.low - last.c >= atr * 0.15) { direction = 'SHORT'; sl = orb.high; }
      if (!direction) continue;
      if (Math.abs(last.c - sl) > atr * 1.2) sl = direction === 'LONG' ? orb.high - range * 0.25 : orb.low + range * 0.25;
      orb.broken = true;
      var cvd = checkCVD(direction, c1);
      var signal = finalize('SESSION_ORB', direction, last.c, sl, session, {
        baseScore: 60, strategy: 'SESSION_ORB', direction: direction,
        trendAligned: null, flowStrength: cvd.confirmed ? cvd.strength : null,
        momentum: 62, sessionAdjustment: session.adjustment,
        volatilityOk: volatilityOk(atr, last.c), vpConfluence: false, riskQuality: 70,
        reasons: [cfg.label + '-breakout', 'range=' + rp(range), cvd.confirmed ? 'cvd-confirmed' : 'cvd-not-required']
      }, { orb: cfg.label, orbHigh: rp(orb.high), orbLow: rp(orb.low), atr: rp(atr), volumeProfile: vp });
      if (signal) return signal;
    }
    return null;
  }

  /* V38: structural stop for pullbacks = the extreme of the whole
     pullback leg (last 6 candles), not just the trigger candle. The
     trigger candle alone often sits inside the pullback's range, so
     the old stop was placed mid-structure - inside the noise. */
  function pullbackExtreme(c1, direction) {
    var idx = c1.length - 1;
    var ext = direction === 'LONG' ? c1[idx].l : c1[idx].h;
    for (var i = Math.max(0, idx - 5); i <= idx; i++) {
      if (direction === 'LONG' ? (c1[i].l < ext) : (c1[i].h > ext)) ext = direction === 'LONG' ? c1[i].l : c1[i].h;
    }
    return ext;
  }

  /* ---------------- 3) TREND PULLBACK ---------------- */
  function evaluateTrendPullback(c1, c5, session, vp) {
    if (c1.length < 60 || c5.length < 55) return null;
    var closes1 = c1.map(function (x) { return x.c; });
    var closes5 = c5.map(function (x) { return x.c; });
    var atr = A.atrLast(c1, CONFIG.atrPeriod);
    var ema200_5 = A.emaLast(closes5, CONFIG.emaTrendPeriod) || A.emaLast(closes5, 50);
    var ema50_5 = A.emaLast(closes5, 50);
    // Guard: if EMA200 fell back to EMA50 the two are identical and the
    // trend condition below could never be true (dead strategy, V33-V34 bug).
    // With native Min5 history (300 bars) the real EMA200 exists.
    if (ema50_5 != null && ema200_5 != null && ema50_5 === ema200_5) return null;
    var ema21 = A.emaSeries(closes1, 21);
    var vwap = A.vwapSeries(c1);
    var rsi = A.rsiSeries(closes1, CONFIG.rsiPeriod);
    var idx = c1.length - 1, last = c1[idx], prev = c1[idx - 1];
    if (!atr || ema200_5 == null || ema50_5 == null || ema21[idx] == null || vwap[idx] == null || rsi[idx] == null) return null;

    var trend = null;
    if (last.c > ema200_5 && ema50_5 > ema200_5) trend = 'LONG';
    else if (last.c < ema200_5 && ema50_5 < ema200_5) trend = 'SHORT';
    if (!trend) return null;

    // Pullback: within the last 3 candles price touched EMA21 or VWAP zone.
    var touched = false;
    for (var i = idx - 2; i <= idx; i++) {
      if (i < 0) continue;
      var zone = Math.max(ema21[i] || 0, vwap[i] || 0), zoneLow = Math.min(ema21[i] || Infinity, vwap[i] || Infinity);
      if (trend === 'LONG' && c1[i].l <= zone + atr * 0.10 && c1[i].l >= zoneLow - atr * 0.60) touched = true;
      if (trend === 'SHORT' && c1[i].h >= zoneLow - atr * 0.10 && c1[i].h <= zone + atr * 0.60) touched = true;
    }
    if (!touched) return null;

    var rsiRecentMin = Math.min(rsi[idx], rsi[idx - 1] || 100, rsi[idx - 2] || 100);
    var rsiRecentMax = Math.max(rsi[idx], rsi[idx - 1] || 0, rsi[idx - 2] || 0);
    // V38: a drift is not a trigger. The confirmation candle needs a
    // real body (>= 0.2 x ATR) - live case 2026-11-19: an 18-cent
    // shuffle (body 0.18 vs ATR 1.29) "triggered" a pullback that
    // was in fact still rising, and stopped out on the next candle.
    if (Math.abs(last.c - last.o) < atr * 0.20) return null;
    var direction = null, sl = null;
    if (trend === 'LONG' && rsiRecentMin >= 38 && rsiRecentMin <= 56 && rsi[idx] >= (rsi[idx - 1] || 0) && last.c > prev.c && last.c > last.o) {
      direction = 'LONG';
      sl = pullbackExtreme(c1, 'LONG') - atr * 0.15;
    } else if (trend === 'SHORT' && rsiRecentMax <= 62 && rsiRecentMax >= 44 && rsi[idx] <= (rsi[idx - 1] || 100) && last.c < prev.c && last.c < last.o) {
      direction = 'SHORT';
      sl = pullbackExtreme(c1, 'SHORT') + atr * 0.15;
    }
    if (!direction) return null;
    var cvd = checkCVD(direction, c1);
    return finalize('TREND_PULLBACK', direction, last.c, sl, session, {
      baseScore: 57, strategy: 'TREND_PULLBACK', direction: direction,
      trendAligned: true, flowStrength: cvd.confirmed ? cvd.strength : null,
      momentum: 65, sessionAdjustment: session.adjustment,
      volatilityOk: volatilityOk(atr, last.c), vpConfluence: false, riskQuality: 72,
      reasons: ['trend-5m-' + trend.toLowerCase(), 'pullback-ema21-vwap', 'rsi-reset=' + rsi[idx].toFixed(1), cvd.confirmed ? 'cvd-confirmed' : 'cvd-neutral']
    }, { ema21: rp(ema21[idx]), vwap: rp(vwap[idx]), ema200_5m: rp(ema200_5), rsi: Number(rsi[idx].toFixed(1)), atr: rp(atr), volumeProfile: vp });
  }

  /* ---------------- 4) MEAN REVERSION (VP-filtered) ----------------
     rsiExtreme: 30 in a range regime. In a trend regime the strategy
     fades the trend, so V37 demands a capitulation-grade extreme
     (26/74) - see the scan() gate note. */
  function evaluateMeanReversion(c1, session, vp, rsiExtreme) {
    if (c1.length < 40 || !vp) return null;
    var extreme = typeof rsiExtreme === 'number' ? rsiExtreme : 30;
    var closes = c1.map(function (x) { return x.c; });
    var rsi = A.rsiSeries(closes, CONFIG.rsiPeriod);
    var atr = A.atrLast(c1, CONFIG.atrPeriod);
    var idx = c1.length - 1, last = c1[idx], prev = c1[idx - 1];
    var rsiNow = rsi[idx], rsiPrev = rsi[idx - 1];
    if (rsiNow == null || rsiPrev == null || !atr) return null;
    var direction = null, sl = null, reasons = [];
    var atVAL = Math.abs(last.l - vp.val) <= atr * 0.6 || last.l <= vp.val + atr * 0.2;
    var atVAH = Math.abs(last.h - vp.vah) <= atr * 0.6 || last.h >= vp.vah - atr * 0.2;
    if (rsiPrev < extreme && rsiNow >= rsiPrev && last.c > prev.c && last.c > last.o && atVAL) {
      direction = 'LONG'; sl = last.l - atr * 0.20;
      reasons = ['rsi-oversold@VAL', 'rsi=' + rsiNow.toFixed(1), 'extreme<' + extreme, 'val=' + rp(vp.val)];
    } else if (rsiPrev > 100 - extreme && rsiNow <= rsiPrev && last.c < prev.c && last.c < last.o && atVAH) {
      direction = 'SHORT'; sl = last.h + atr * 0.20;
      reasons = ['rsi-overbought@VAH', 'rsi=' + rsiNow.toFixed(1), 'extreme>' + (100 - extreme), 'vah=' + rp(vp.vah)];
    }
    if (!direction) return null;
    return finalize('MEAN_REVERSION', direction, last.c, sl, session, {
      baseScore: 56, strategy: 'MEAN_REVERSION', direction: direction,
      trendAligned: null, flowStrength: null, momentum: 72,
      sessionAdjustment: session.adjustment, volatilityOk: volatilityOk(atr, last.c),
      vpConfluence: true, riskQuality: 68, reasons: reasons
    }, { rsi: Number(rsiNow.toFixed(1)), atr: rp(atr), volumeProfile: vp });
  }


  /* ---------------- 5) ASIAN SWEEP (V34) ----------------
     Classic gold pattern: the overnight (Asia) range is raided
     during the London / New York killzone, then price reverses.
     Range = 00:00-05:00 New York time of the current NY day.
     Entry needs: sweep of the range edge + reversal candle +
     CVD support (strength >= 50 or a CVD divergence). */
  function evaluateAsianSweep(c1, session, vp) {
    if (session.ny.minutes < 300 || session.ny.minutes > 960) return null;
    if (c1.length < 120) return null;
    var atr = A.atrLast(c1, CONFIG.atrPeriod);
    if (!atr) return null;
    // V36: the overnight range is only trustworthy when the candle
    // history actually reaches back to 00:00 New York. 600 x 1m bars
    // cover just 10 hours, so from ~10:00 NY onward the old code
    // silently built the "range" from a truncated slice (wrong
    // levels, false sweeps) and later lost it entirely. Now: use the
    // 1m series only when it covers >= 95% of the 00:00-05:00 window
    // starting near 00:00; otherwise fall back to the stored 15m
    // series (120 bars = 30h of history); if neither source covers
    // the full window, stand aside instead of inventing levels.
    function collectRange(candles) {
      var rHi = null, rLo = null, rCount = 0, rEarliest = null;
      for (var i = 0; i < candles.length; i++) {
        var c = candles[i];
        if (!c.t) continue;
        var pz = zonedParts(new Date(c.t), 'America/New_York');
        if (pz.dateKey === session.ny.dateKey && pz.minutes < 300) {
          rHi = rHi == null ? c.h : Math.max(rHi, c.h);
          rLo = rLo == null ? c.l : Math.min(rLo, c.l);
          if (rEarliest === null || pz.minutes < rEarliest) rEarliest = pz.minutes;
          rCount++;
        }
      }
      return { hi: rHi, lo: rLo, count: rCount, earliest: rEarliest };
    }
    var range = null, rangeSource = null;
    var range1m = collectRange(c1);
    if (range1m.count >= 285 && range1m.earliest !== null && range1m.earliest <= 10) {
      range = range1m; rangeSource = '1m';
    } else {
      var c15 = [];
      try { c15 = A.getCandles('15m') || []; } catch (e) { c15 = []; }
      var range15 = collectRange(c15);
      if (range15.count >= 18 && range15.earliest !== null && range15.earliest <= 15) {
        range = range15; rangeSource = '15m';
      }
    }
    if (!range || range.hi == null || range.lo == null) {
      log('Asian Sweep: overnight range history incomplete, standing aside');
      return null;
    }
    var hi = range.hi, lo = range.lo;
    var last = c1[c1.length - 1];
    var direction = null, sl = null;
    if (last.h > hi + atr * 0.15 && last.c < hi && last.c < last.o) {
      direction = 'SHORT'; sl = last.h + atr * 0.15;
    } else if (last.l < lo - atr * 0.15 && last.c > lo && last.c > last.o) {
      direction = 'LONG'; sl = last.l - atr * 0.15;
    }
    if (!direction) return null;
    var cvd = checkCVD(direction, c1);
    if (!cvd.confirmed && cvd.strength < 50 && !cvd.divergence) {
      log('Asian Sweep rejected: no CVD support', direction, cvd.reason, cvd.strength);
      return null;
    }
    var vpNear = false;
    if (vp) vpNear = Math.min(Math.abs(last.c - vp.poc), Math.abs(last.c - vp.vah), Math.abs(last.c - vp.val)) <= atr * 1.2;
    return finalize('ASIAN_SWEEP', direction, last.c, sl, session, {
      baseScore: 60, strategy: 'ASIAN_SWEEP', direction: direction,
      trendAligned: null, flowStrength: cvd.strength,
      momentum: cvd.divergence ? 82 : 70, sessionAdjustment: session.adjustment,
      volatilityOk: volatilityOk(atr, last.c), vpConfluence: vpNear, riskQuality: 72,
      reasons: ['asian-range-sweep', 'range=' + rp(lo) + '-' + rp(hi), 'killzone-active', 'cvd:' + cvd.reason + ' strength=' + cvd.strength].concat(cvd.divergence ? ['cvd-divergence'] : [])
    }, { asianHigh: rp(hi), asianLow: rp(lo), rangeSource: rangeSource, atr: rp(atr), volumeProfile: vp, cvd: { strength: cvd.strength, slope: cvd.slope, deltaSum: cvd.deltaSum, divergence: cvd.divergence, value: cvd.cvdValue } });
  }

  /* ---------------- 6) SMC SUPPLY & DEMAND (V37) ----------------
     Smart Money Concepts, encoded deterministically:
       - A zone is born at the origin of an impulsive 5m leg
         (>= 1.6 x ATR5 within <= 8 candles) that CLOSES through the
         last opposing swing = Break of Structure (BOS).
       - Demand zone  = [low, body-top] of the last bearish 5m
         candle before a bullish impulse. Supply zone = mirror.
       - The zone dies if a later 5m candle CLOSES through its far
         edge (fully mitigated / invalidated).
       - Entry (1m): first fresh tap of the zone + confirmation
         (bullish/bearish engulfing of the previous candle, or a
         rejection wick >= 35% that closes back out of the zone)
         + CVD support (confirmed, strength >= 50, or divergence).
       - Bonus conviction when the impulse was preceded within
         3 candles by a sweep of a prior swing (liquidity grab).
       - SL beyond the far edge of the zone; zones wider than
         2.2 x ATR(5m) are ignored, and setups whose risk exceeds
         4.5 x ATR(1m) are skipped (structure too wide to scalp). */
  function findSmcZone(c5, atr5, kind) {
    var n = c5.length;
    var swings = A.swingPoints(c5, 2);
    var isDemand = kind === 'demand';
    var opposing = isDemand ? swings.highs : swings.lows;   // structure that must break
    for (var end = n - 1; end >= Math.max(12, n - 140); end--) {
      for (var start = end - 2; start >= end - 8 && start >= 2; start--) {
        var legMove = isDemand ? (c5[end].c - c5[start].l) : (c5[start].h - c5[end].c);
        if (legMove < atr5 * 1.6) continue;
        // BOS: the leg's close must clear the last opposing swing before the leg.
        var bosLevel = null;
        for (var s = opposing.length - 1; s >= 0; s--) {
          if (opposing[s].index < start) { bosLevel = opposing[s].price; break; }
        }
        if (bosLevel == null) continue;
        if (isDemand ? (c5[end].c <= bosLevel) : (c5[end].c >= bosLevel)) continue;
        // Leg dominance: at least 60% of leg candles in the impulse direction.
        var bulls = 0, bears = 0;
        for (var k = start; k <= end; k++) { if (c5[k].c >= c5[k].o) bulls++; else bears++; }
        if (isDemand ? (bulls < (end - start + 1) * 0.6) : (bears < (end - start + 1) * 0.6)) continue;
        // Origin: last opposing candle at or just before the leg start.
        var origin = -1;
        for (var o = start; o >= Math.max(0, start - 3); o--) {
          if (isDemand ? (c5[o].c < c5[o].o) : (c5[o].c > c5[o].o)) { origin = o; break; }
        }
        if (origin < 0) continue;
        var oc = c5[origin];
        var zoneTop = isDemand ? Math.max(oc.o, oc.c) : oc.h;
        var zoneBottom = isDemand ? oc.l : Math.min(oc.o, oc.c);
        if (!(zoneTop > zoneBottom)) continue;
        if (zoneTop - zoneBottom > atr5 * 2.2) continue;   // zone too wide to be a quality base
        // Invalidation: any later 5m close through the far edge kills the zone.
        var dead = false;
        for (var m = end + 1; m < n; m++) {
          if (isDemand ? (c5[m].c < zoneBottom) : (c5[m].c > zoneTop)) { dead = true; break; }
        }
        if (dead) continue;
        // Liquidity grab: a sweep of a prior swing within 3 candles before the leg.
        var grab = false;
        var ownSwings = isDemand ? swings.lows : swings.highs;
        for (var g = 0; g < ownSwings.length; g++) {
          var gs = ownSwings[g];
          if (gs.index >= start - 3 && gs.index < start) {
            for (var q = Math.max(0, start - 3); q < start; q++) {
              if (isDemand ? (c5[q].l < gs.price && c5[q].c > gs.price) : (c5[q].h > gs.price && c5[q].c < gs.price)) grab = true;
            }
          }
        }
        return {
          kind: kind, top: zoneTop, bottom: zoneBottom,
          originIndex: origin, impulseEnd: end, impulseAtr: legMove / atr5,
          bosLevel: bosLevel, liquidityGrab: grab
        };
      }
    }
    return null;
  }

  function evaluateSmcSupplyDemand(c1, c5, session, vp) {
    if (c1.length < 60 || c5.length < 60) return null;
    var atr1 = A.atrLast(c1, CONFIG.atrPeriod);
    var atr5 = A.atrLast(c5, CONFIG.atrPeriod);
    if (!atr1 || !atr5) return null;
    var idx = c1.length - 1, last = c1[idx], prev = c1[idx - 1];
    var range = Math.max(last.h - last.l, 0.0001);

    var attempts = [
      { zone: findSmcZone(c5, atr5, 'demand'), direction: 'LONG' },
      { zone: findSmcZone(c5, atr5, 'supply'), direction: 'SHORT' }
    ];
    for (var a = 0; a < attempts.length; a++) {
      var zone = attempts[a].zone, direction = attempts[a].direction;
      if (!zone) continue;
      var isLong = direction === 'LONG';
      // Fresh arrival: the previous candle was still outside the zone.
      var prevOutside = isLong ? (prev.l > zone.top) : (prev.h < zone.bottom);
      if (!prevOutside) continue;
      // The tap: last candle reaches into the zone but does not blow through it.
      var tapped = isLong
        ? (last.l <= zone.top + atr1 * 0.10 && last.l >= zone.bottom - atr1 * 0.35)
        : (last.h >= zone.bottom - atr1 * 0.10 && last.h <= zone.top + atr1 * 0.35);
      if (!tapped) continue;
      // Confirmation: engulfing, or a rejection wick that closes back out.
      var engulfing = isLong
        ? (last.c > last.o && last.c >= prev.h && prev.c < prev.o)
        : (last.c < last.o && last.c <= prev.l && prev.c > prev.o);
      var wickRatio = isLong ? (Math.min(last.o, last.c) - last.l) / range : (last.h - Math.max(last.o, last.c)) / range;
      var closedOut = isLong ? (last.c >= zone.top - atr1 * 0.10) : (last.c <= zone.bottom + atr1 * 0.10);
      var rejection = wickRatio >= 0.35 && closedOut;
      if (!engulfing && !rejection) continue;
      // CVD support (soft gate, same standard as Asian Sweep).
      var cvd = checkCVD(direction, c1);
      if (!cvd.confirmed && cvd.strength < 50 && !cvd.divergence) {
        log('SMC rejected: no CVD support', direction, cvd.reason, cvd.strength);
        continue;
      }
      var sl = isLong ? zone.bottom - atr1 * 0.15 : zone.top + atr1 * 0.15;
      var risk = Math.abs(last.c - sl);
      if (risk > atr1 * 4.5) { log('SMC rejected: risk too wide for a scalp, risk=' + rp(risk)); continue; }
      var vpNear = false;
      if (vp) vpNear = Math.min(Math.abs(last.c - vp.poc), Math.abs(last.c - vp.vah), Math.abs(last.c - vp.val)) <= atr1 * 0.8;
      var riskQuality = risk <= atr1 * 2.0 ? 85 : (risk <= atr1 * 3.2 ? 72 : 60);
      var biasAligned = state.lastBias15 ? (direction === state.lastBias15) : null;
      return finalize('SMC_SUPPLY_DEMAND', direction, last.c, sl, session, {
        baseScore: 60, strategy: 'SMC_SUPPLY_DEMAND', direction: direction,
        trendAligned: biasAligned, flowStrength: cvd.strength,
        momentum: (engulfing ? 82 : 74) + (zone.liquidityGrab ? 6 : 0) + (cvd.divergence ? 4 : 0),
        sessionAdjustment: session.adjustment,
        volatilityOk: volatilityOk(atr1, last.c), vpConfluence: vpNear, riskQuality: riskQuality,
        reasons: ['smc-' + zone.kind + '-zone@' + rp(zone.bottom) + '-' + rp(zone.top),
          'bos-impulse=' + zone.impulseAtr.toFixed(1) + 'xATR5',
          engulfing ? 'engulfing-confirmation' : 'wick-rejection=' + wickRatio.toFixed(2),
          'cvd:' + cvd.reason + ' strength=' + cvd.strength]
          .concat(zone.liquidityGrab ? ['liquidity-grab-origin'] : [])
      }, {
        zoneTop: rp(zone.top), zoneBottom: rp(zone.bottom), bosLevel: rp(zone.bosLevel),
        impulseAtr: Number(zone.impulseAtr.toFixed(2)), liquidityGrab: zone.liquidityGrab,
        atr: rp(atr1), volumeProfile: vp,
        cvd: { strength: cvd.strength, slope: cvd.slope, deltaSum: cvd.deltaSum, divergence: cvd.divergence, value: cvd.cvdValue }
      });
    }
    return null;
  }

  /* 15-minute directional bias: last 15m close vs its EMA20. */
  function getBias15(c1) {
    try {
      var c15 = A.getCandles('15m');
      if (!c15 || c15.length < 30) c15 = A.resample(c1, 15);
      if (!c15 || c15.length < 30) return null;
      var closes = c15.map(function (x) { return x.c; });
      var ema = A.emaLast(closes, 50) || A.emaLast(closes, 20);
      if (ema == null) return null;
      return closes[closes.length - 1] > ema ? 'LONG' : 'SHORT';
    } catch (e) { return null; }
  }

  /* ---------------- Scan ---------------- */
  function scan(input) {
    input = input || {};
    var c1 = (input.candles1m && input.candles1m.length) ? input.candles1m : A.getCandles('1m');
    var c5 = (input.candles5m && input.candles5m.length) ? input.candles5m : A.getCandles('5m');
    // V39: never trust the arrays blindly - drop malformed entries
    // before any .t/.h/.l access below (a single null element used
    // to crash the whole scan at the forming-candle trim).
    if (Array.isArray(c1)) c1 = c1.filter(function (x) { return x && isFinite(x.t) && isFinite(x.o) && isFinite(x.h) && isFinite(x.l) && isFinite(x.c); });
    if (Array.isArray(c5)) c5 = c5.filter(function (x) { return x && isFinite(x.t) && isFinite(x.o) && isFinite(x.h) && isFinite(x.l) && isFinite(x.c); });
    // V36 defensive trim: never evaluate a still-forming 1m candle.
    // MEXC returns the in-progress candle as the last element and its
    // values mutate tick by tick (verified live: volume and close of
    // the last candle changed between two fetches seconds apart,
    // closed candles were identical). Triggers must read CLOSED
    // candles only. content.js already trims; this guards any caller.
    if (c1 && c1.length && c1[c1.length - 1].t + 60000 > Date.now()) c1 = c1.slice(0, -1);
    if (!c1 || c1.length < 60) return [];
    if (input.settings) setSettings(input.settings);
    var session = getSessionInfo(Date.now());
    var vp = getVolumeProfile(c1);
    var regime = (A && A.marketRegime) ? A.marketRegime(c1) : { type: 'unknown', direction: null };
    var bias15 = getBias15(c1);
    state.lastRegime = regime;
    state.lastBias15 = bias15;

    // V34 regime gate: dead tape = no trades at all.
    if (regime.type === 'dead') {
      log('Regime=DEAD (ATR percentile ' + regime.atrPercentile + '): standing aside, no signals.');
      return [];
    }
    // Volatile tape: only A+ setups survive (threshold raised temporarily).
    var originalMinScore = CONFIG.minScore;
    if (regime.type === 'volatile') CONFIG.minScore = originalMinScore + 8;

    var en = CONFIG.enabledStrategies, out = [], s;
    try {
      if (en.goldPrime) { s = evaluateGoldPrime(c1, c5, session, vp); if (s) out.push(s); }
      if (en.sessionORB) { s = evaluateSessionORB(c1, session, vp); if (s) out.push(s); }
      // Trend-following only when a trend actually exists.
      if (en.trendPullback && regime.type === 'trend') { s = evaluateTrendPullback(c1, c5, session, vp); if (s) out.push(s); }
      // Mean reversion: V37 widened from range-only. On 1m data the
      // old gate was nearly self-contradictory - a decline persistent
      // enough to push RSI under 30 almost always lifts ADX over 25,
      // so "range regime AND RSI < 30" could practically never occur
      // together and the strategy was dead on paper. It now also runs
      // inside a trend, but only at capitulation-grade extremes
      // (RSI < 26 / > 74) at the VP edge, with its tight SL.
      if (en.meanReversion && (regime.type === 'range' || regime.type === 'trend' || regime.type === 'unknown')) {
        s = evaluateMeanReversion(c1, session, vp, regime.type === 'trend' ? 26 : 30);
        if (s) out.push(s);
      }
      if (en.asianSweep !== false && regime.type !== 'volatile') { s = evaluateAsianSweep(c1, session, vp); if (s) out.push(s); }
      // SMC zones are structural: they apply in ranges and in trends
      // alike (a demand tap inside an uptrend is the classic entry),
      // but not in volatile tape (zones get run over on news).
      if (en.smc !== false && regime.type !== 'volatile') { s = evaluateSmcSupplyDemand(c1, c5, session, vp); if (s) out.push(s); }
    } finally {
      CONFIG.minScore = originalMinScore;
    }

    // 15m bias filter for trend-following strategies only.
    // Reversal strategies (Gold Prime / Mean Reversion / Asian Sweep)
    // trade against the bias by design and are exempt.
    if (bias15) {
      out = out.filter(function (sig) {
        var trendFollowing = sig.strategy === 'TREND_PULLBACK' || sig.strategy === 'SESSION_ORB';
        if (trendFollowing && sig.direction !== bias15) {
          log('Filtered by 15m bias (' + bias15 + '):', sig.strategy, sig.direction);
          return false;
        }
        sig.meta = sig.meta || {};
        sig.meta.bias15 = bias15;
        sig.meta.regime = regime.type;
        return true;
      });
    }
    return out;
  }

  window.ScalpEngine = {
    VERSION: VERSION, CONFIG: CONFIG,
    scan: scan, setSettings: setSettings,
    checkCVDConfirmation: checkCVD,
    getSessionInfo: getSessionInfo,
    getVolumeProfile: getVolumeProfile,
    getWatchlist: function () { return state.watchlist.slice(); },
    getRegime: function () { return state.lastRegime; },
    getBias15: function () { return state.lastBias15; },
    evaluateAsianSweep: evaluateAsianSweep,
    evaluateSmcSupplyDemand: evaluateSmcSupplyDemand,
    getORBState: function () { return JSON.parse(JSON.stringify(state.orb)); },
    resetCooldowns: function () { state.lastSignalAt = {}; }
  };

  console.log('[GoldScalp Pro V42] scalp.js loaded.');
})();
