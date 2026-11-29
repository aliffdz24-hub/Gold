/* ============================================================
   score.js - GoldScalp Pro V42
   Single source of truth for signal quality.
   scalp.js proposes a base score + context; ScoreEngine
   re-weighs the context into transparent components and
   returns the final score. signals.js rejects < minScore
   (default 65, configurable in the popup).
   Exposes: window.ScoreEngine
   ============================================================ */
(function () {
  'use strict';

  var DEFAULT_MIN_SCORE = 65;

  function clamp(v, min, max) { return Math.max(min, Math.min(max, v)); }

  /**
   * context = {
   *   baseScore, strategy, direction, reasons: [],
   *   trendAligned: bool,        // with EMA200 / session trend
   *   flowStrength: 0-100|null,  // CVD confirmation strength
   *   momentum: 0-100|null,      // RSI / divergence quality
   *   sessionAdjustment: number, // e.g. +14 overlap, -18 asia
   *   volatilityOk: bool,        // ATR in a tradable band
   *   vpConfluence: bool,        // entry/TP aligned with VP levels
   *   riskQuality: 0-100|null    // SL distance vs ATR sanity
   * }
   */
  function evaluate(context) {
    context = context || {};
    var components = {};
    var reasons = (context.reasons || []).slice();

    // Start from the strategy's own base conviction, capped so that
    // context must do real work to reach the pass line.
    var score = typeof context.baseScore === 'number' ? context.baseScore : 50;
    components.base = score;

    if (context.trendAligned === true) { components.trend = 8; score += 8; reasons.push('trend-aligned'); }
    else if (context.trendAligned === false) { components.trend = -12; score -= 12; reasons.push('trend-against'); }

    if (typeof context.flowStrength === 'number') {
      var flowPts = Math.round((clamp(context.flowStrength, 0, 100) - 50) / 5); // -10 .. +10
      components.flow = flowPts;
      score += flowPts;
      reasons.push('flow-strength=' + context.flowStrength);
    }

    if (typeof context.momentum === 'number') {
      var momPts = Math.round((clamp(context.momentum, 0, 100) - 50) / 6); // -8 .. +8
      components.momentum = momPts;
      score += momPts;
    }

    if (typeof context.sessionAdjustment === 'number') {
      components.session = context.sessionAdjustment;
      score += context.sessionAdjustment;
    }

    if (context.volatilityOk === true) { components.volatility = 4; score += 4; }
    else if (context.volatilityOk === false) { components.volatility = -8; score -= 8; reasons.push('volatility-out-of-band'); }

    if (context.vpConfluence === true) { components.volumeProfile = 6; score += 6; reasons.push('vp-confluence'); }

    if (typeof context.riskQuality === 'number') {
      var riskPts = Math.round((clamp(context.riskQuality, 0, 100) - 50) / 8); // -6 .. +6
      components.risk = riskPts;
      score += riskPts;
    }

    score = clamp(Math.round(score), 0, 100);
    var minScore = typeof context.minScore === 'number' ? context.minScore : DEFAULT_MIN_SCORE;
    return {
      score: score,
      passed: score >= minScore,
      minScore: minScore,
      components: components,
      reasons: reasons
    };
  }

  window.ScoreEngine = {
    VERSION: '42.0.0',
    DEFAULT_MIN_SCORE: DEFAULT_MIN_SCORE,
    evaluate: evaluate
  };

  console.log('[GoldScalp Pro V42] score.js loaded.');
})();
