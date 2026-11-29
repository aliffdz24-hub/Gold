/* ============================================================
   analyst.js - GoldScalp Pro V42
   طبقة المحلّل الخبير (Expert Review Layer)

   This is the lead analyst's methodology encoded as a local,
   deterministic expert system. It reviews EVERY signal the
   strategy engine produces, as a second, independent opinion,
   before anything reaches Telegram:

     - It can VETO a signal outright (hard rules).
     - It adjusts a confidence score (soft evidence).
     - It writes its reasoning in Arabic, shown in the panel
       and attached to the Telegram message.

   It runs 100% locally inside the browser: no external API,
   no key, no cost, works offline. It is an expert system
   implementing a fixed methodology - it does not "learn"
   and it never guarantees an outcome.
   Exposes: window.AnalystEngine
   ============================================================ */
(function () {
  'use strict';

  var VERSION = '42.0.0';
  var APPROVE_MIN_CONFIDENCE = 60;

  var TREND_FOLLOWING = { SESSION_ORB: true, TREND_PULLBACK: true };
  var REVERSALS = { GOLD_PRIME: true, MEAN_REVERSION: true, ASIAN_SWEEP: true, SMC_SUPPLY_DEMAND: true };

  function clamp(v, a, b) { return Math.max(a, Math.min(b, v)); }
  function isNum(v) { return typeof v === 'number' && isFinite(v); }

  /**
   * signal: a finalized ScalpEngine signal.
   * ctx: {
   *   regime: {type, direction, adx, atrPercentile} | null,
   *   bias15: 'LONG'|'SHORT'|null,
   *   flow: FlowEngine snapshot | null,
   *   atr: number|null
   * }
   * Returns { verdict:'APPROVE'|'VETO', confidence:0-100,
   *           hardVeto: string|null, notes: [string] }
   */
  function review(signal, ctx) {
    ctx = ctx || {};
    var notes = [];
    var confidence = isNum(signal.score) ? signal.score : 50;
    var regime = ctx.regime || null;
    var vp = (signal.meta && signal.meta.volumeProfile) || null;
    var atr = (signal.meta && isNum(signal.meta.atr)) ? signal.meta.atr
      : (regime && isNum(regime.atr) ? regime.atr : null);
    var isLong = signal.direction === 'LONG';

    /* ---------- Hard vetoes ---------- */

    // 1) Dead market: nothing should trade, whatever the engine said.
    if (regime && regime.type === 'dead') {
      return veto(confidence, 'السوق ميت (تقلب شبه معدوم) — لا تداول', notes);
    }

    // 2) Volatile/news tape: only A+ setups may pass.
    if (regime && regime.type === 'volatile' && signal.score < 78) {
      return veto(confidence, 'سوق متطاير (أخبار/طفرة) والإشارة ليست من فئة A+ (أقل من 78)', notes);
    }

    // 3) Trend-following against an established regime trend.
    if (regime && regime.type === 'trend' && regime.direction &&
        TREND_FOLLOWING[signal.strategy] && signal.direction !== regime.direction) {
      return veto(confidence, 'إشارة تتبع اتجاه لكنها عكس اتجاه السوق الحالي (' + regime.direction + ')', notes);
    }

    // 4) Strong recent order flow directly against the trade
    //    (Gold Prime is exempt: its own CVD gate already decided).
    if (signal.strategy !== 'GOLD_PRIME' && ctx.flow &&
        typeof ctx.flow.buyPressureWindow === 'number') {
      var against = isLong ? ctx.flow.sellPressureWindow : ctx.flow.buyPressureWindow;
      if (typeof against === 'number' && against >= 0.68) {
        return veto(confidence, 'تدفق الأوامر الأخير (30 دقيقة) ضد اتجاه الصفقة بقوة ' + Math.round(against * 100) + '%', notes);
      }
    }

    /* ---------- Soft evidence ---------- */

    // Regime fit
    if (regime) {
      if (regime.type === 'trend' && TREND_FOLLOWING[signal.strategy] && signal.direction === regime.direction) {
        confidence += 5; notes.push('الاستراتيجية مناسبة لنظام السوق: ترند ' + (regime.direction === 'LONG' ? 'صاعد' : 'هابط'));
      } else if (regime.type === 'range' && REVERSALS[signal.strategy]) {
        confidence += 5; notes.push('الاستراتيجية مناسبة لنظام السوق: نطاق عرضي والانعكاسات تعمل فيه');
      } else if (regime.type === 'volatile') {
        notes.push('تنبيه: السوق متطاير — حجم الصفقة يجب أن يكون أصغر من المعتاد');
      }
    }

    // 15m bias
    if (ctx.bias15) {
      if (signal.direction === ctx.bias15) {
        confidence += 4; notes.push('متوافقة مع انحياز 15 دقيقة (' + ctx.bias15 + ')');
      } else if (TREND_FOLLOWING[signal.strategy]) {
        confidence -= 8; notes.push('تحذير: عكس انحياز 15 دقيقة');
      } else {
        confidence -= 4; notes.push('انعكاس عكس انحياز 15 دقيقة — يحتاج قوة إضافية لتعويض ذلك');
      }
    }

    // CVD evidence from the signal itself
    if (signal.meta && signal.meta.cvd) {
      if (signal.meta.cvd.divergence) { confidence += 5; notes.push('يوجد تباعد CVD داعم للانعكاس'); }
      if (isNum(signal.meta.cvd.strength) && signal.meta.cvd.strength >= 80) {
        confidence += 4; notes.push('تأكيد تدفق قوي جداً (CVD ' + signal.meta.cvd.strength + ')');
      } else if (isNum(signal.meta.cvd.strength) && signal.meta.cvd.strength < 70) {
        confidence -= 3; notes.push('تأكيد CVD متوسط فقط (' + signal.meta.cvd.strength + ') وليس قوياً');
      }
    }

    // POC magnet risk: a nearby POC between entry and TP1 traps price.
    if (vp && atr) {
      var pocDist = (vp.poc - signal.entry) * (isLong ? 1 : -1); // >0 means POC is ahead of the trade
      var tp1Dist = Math.abs((signal.takeProfit1 || signal.takeProfit) - signal.entry);
      if (pocDist > 0 && pocDist < atr * 0.5 && pocDist < tp1Dist) {
        confidence -= 8; notes.push('تحذير: POC قريب أمام الدخول (' + vp.poc.toFixed(2) + ') قد يجذب السعر ويعطّل الهدف الأول');
      } else if (Math.abs(vp.poc - signal.entry) <= atr * 0.5 && pocDist <= 0) {
        confidence += 3; notes.push('الدخول من عند POC — منطقة قيمة عادلة، انطلاقة نظيفة');
      }
    }

    // Session quality
    if (signal.session === 'asia' || signal.session === 'off-hours') {
      confidence -= 5; notes.push('الجلسة ضعيفة السيولة (' + signal.session + ') — الحذر واجب');
    } else if (signal.session === 'london-ny-overlap') {
      confidence += 4; notes.push('أقوى فترة تداول: تداخل لندن ونيويورك');
    }

    // Structure shift (Gold Prime)
    if (signal.reasons && signal.reasons.indexOf('structure-shift-confirmed') >= 0) {
      confidence += 4; notes.push('كسر هيكل مصغّر مؤكد بعد صيد السيولة');
    }

    confidence = clamp(Math.round(confidence), 0, 100);

    if (confidence < APPROVE_MIN_CONFIDENCE) {
      return veto(confidence, 'ثقة المحلّل بعد المراجعة ' + confidence + ' أقل من الحد ' + APPROVE_MIN_CONFIDENCE, notes);
    }
    if (!notes.length) notes.push('كل الفحوصات الأساسية سليمة');
    return { verdict: 'APPROVE', confidence: confidence, hardVeto: null, notes: notes.slice(0, 4) };
  }

  function veto(confidence, reason, notes) {
    return {
      verdict: 'VETO',
      confidence: clamp(Math.round(confidence), 0, 100),
      hardVeto: reason,
      notes: [reason].concat(notes || []).slice(0, 4)
    };
  }

  window.AnalystEngine = {
    VERSION: VERSION,
    APPROVE_MIN_CONFIDENCE: APPROVE_MIN_CONFIDENCE,
    review: review
  };

  console.log('[GoldScalp Pro V42] analyst.js loaded.');
})();
