/* ============================================================
   background.js - GoldScalp Pro V42 (Service Worker, MV3)
   Jobs:
     1) Network proxy: fetch MEXC Futures public REST (klines,
        deals) on behalf of content scripts (avoids CORS).
     2) Telegram relay: sendMessage via the user's own bot.
   No data leaves the browser except to mexc.com + telegram.org.
   ============================================================ */
'use strict';

var MEXC_CONTRACT_BASE = 'https://contract.mexc.com/api/v1/contract';
var FETCH_TIMEOUT_MS = 12000;

var DEFAULT_SETTINGS = {
  enabled: true,
  symbol: 'XAU_USDT',
  telegramEnabled: false,
  telegramBotToken: '',
  telegramChatId: '',
  minScore: 65,
  ttlSeconds: 150,
  riskReward: 2,
  maxSignalsPerHour: 6,
  strategies: { goldPrime: true, sessionORB: true, trendPullback: true, meanReversion: true, asianSweep: true, smc: true },
  soundEnabled: true
};

function fetchWithTimeout(url, options) {
  var controller = new AbortController();
  var timer = setTimeout(function () { controller.abort(); }, FETCH_TIMEOUT_MS);
  var opts = options || {};
  opts.signal = controller.signal;
  return fetch(url, opts).then(function (res) {
    clearTimeout(timer);
    return res;
  }).catch(function (err) {
    clearTimeout(timer);
    throw err;
  });
}

function fetchJSON(url) {
  return fetchWithTimeout(url, { method: 'GET', headers: { 'Accept': 'application/json' } })
    .then(function (res) {
      if (!res.ok) throw new Error('HTTP ' + res.status + ' from MEXC');
      return res.json();
    });
}

/* MEXC contract kline API returns parallel arrays:
   { success, data: { time:[], open:[], close:[], high:[], low:[], vol:[], amount:[] } } */
function fetchKlines(symbol, interval, limit) {
  var url = MEXC_CONTRACT_BASE + '/kline/' + encodeURIComponent(symbol) +
    '?interval=' + encodeURIComponent(interval) + '&limit=' + encodeURIComponent(String(limit || 300));
  return fetchJSON(url);
}

/* Recent deals (trades) for CVD / order flow.
   Each deal: { p: price, v: volume, T: side (1=buy taker / 2=sell taker on MEXC), t: ts ms } */
function fetchDeals(symbol, limit) {
  var url = MEXC_CONTRACT_BASE + '/deals/' + encodeURIComponent(symbol) +
    '?limit=' + encodeURIComponent(String(limit || 100));
  return fetchJSON(url);
}

function fetchTicker(symbol) {
  var url = MEXC_CONTRACT_BASE + '/ticker/' + encodeURIComponent(symbol);
  return fetchJSON(url);
}

function telegramApi(token, method) {
  return fetchWithTimeout('https://api.telegram.org/bot' + token + '/' + method, {
    method: 'GET', headers: { 'Accept': 'application/json' }
  }).then(function (res) { return res.json(); });
}

function extractChatFromUpdates(updates) {
  if (!Array.isArray(updates)) return null;
  var sorted = updates.slice().sort(function (a, b) { return (b.update_id || 0) - (a.update_id || 0); });
  for (var i = 0; i < sorted.length; i++) {
    var u = sorted[i] || {};
    var candidates = [u.message, u.edited_message, u.channel_post, u.edited_channel_post,
      u.my_chat_member, u.chat_member, u.callback_query && u.callback_query.message];
    for (var j = 0; j < candidates.length; j++) {
      var c = candidates[j];
      if (c && c.chat && c.chat.id != null) return c.chat;
    }
  }
  return null;
}

/**
 * Automatic Chat ID sync: with only the bot token, read the bot's
 * recent updates and take the chat the user last wrote from.
 * The found chat ID is persisted into settings immediately.
 */
function autoSyncTelegram(explicitToken) {
  return getSettings().then(function (settings) {
    var token = (explicitToken || settings.telegramBotToken || '').trim();
    if (!token) return { ok: false, error: 'NO_TOKEN' };
    return Promise.all([
      telegramApi(token, 'getMe').catch(function () { return null; }),
      telegramApi(token, 'getUpdates')
    ]).then(function (results) {
      var me = results[0], updatesRes = results[1];
      if (!updatesRes || updatesRes.ok !== true) {
        return { ok: false, error: 'INVALID_TOKEN', detail: updatesRes && updatesRes.description ? updatesRes.description : null };
      }
      var chat = extractChatFromUpdates(updatesRes.result);
      if (!chat) return { ok: false, error: 'NO_CHAT_FOUND' };
      settings.telegramBotToken = token;
      settings.telegramChatId = String(chat.id);
      return new Promise(function (resolve) {
        chrome.storage.local.set({ goldScalpSettings: settings }, function () {
          resolve({
            ok: true,
            chatId: String(chat.id),
            chatType: chat.type || 'unknown',
            chatTitle: chat.title || chat.username || chat.first_name || '',
            botUsername: me && me.result ? (me.result.username || '') : '',
            settings: settings
          });
        });
      });
    }).catch(function (err) {
      return { ok: false, error: err && err.message ? err.message : 'SYNC_FAILED' };
    });
  });
}

/* V41: settings are sanitized on every read. A corrupted or
   mistyped stored value (e.g. strategies saved as a string, which
   Object.assign spreads into character keys, or minScore as text)
   used to flow straight into the engine; now every field is
   type-checked against its default. */
function sanitizeSettings(saved) {
  var s = (saved && typeof saved === 'object') ? saved : {};
  var out = Object.assign({}, DEFAULT_SETTINGS, s);
  out.enabled = typeof s.enabled === 'boolean' ? s.enabled : DEFAULT_SETTINGS.enabled;
  out.symbol = (typeof s.symbol === 'string' && s.symbol) ? s.symbol : DEFAULT_SETTINGS.symbol;
  out.telegramEnabled = typeof s.telegramEnabled === 'boolean' ? s.telegramEnabled : DEFAULT_SETTINGS.telegramEnabled;
  out.telegramBotToken = typeof s.telegramBotToken === 'string' ? s.telegramBotToken : '';
  out.telegramChatId = (typeof s.telegramChatId === 'string' || typeof s.telegramChatId === 'number') ? String(s.telegramChatId) : '';
  out.minScore = (typeof s.minScore === 'number' && isFinite(s.minScore)) ? Math.max(0, Math.min(100, s.minScore)) : DEFAULT_SETTINGS.minScore;
  out.ttlSeconds = (typeof s.ttlSeconds === 'number' && isFinite(s.ttlSeconds) && s.ttlSeconds > 0) ? s.ttlSeconds : DEFAULT_SETTINGS.ttlSeconds;
  out.riskReward = (typeof s.riskReward === 'number' && isFinite(s.riskReward) && s.riskReward > 0) ? s.riskReward : DEFAULT_SETTINGS.riskReward;
  out.maxSignalsPerHour = (typeof s.maxSignalsPerHour === 'number' && isFinite(s.maxSignalsPerHour) && s.maxSignalsPerHour > 0) ? Math.floor(s.maxSignalsPerHour) : DEFAULT_SETTINGS.maxSignalsPerHour;
  out.soundEnabled = typeof s.soundEnabled === 'boolean' ? s.soundEnabled : DEFAULT_SETTINGS.soundEnabled;
  var stratIn = (s.strategies && typeof s.strategies === 'object') ? s.strategies : {};
  out.strategies = {};
  Object.keys(DEFAULT_SETTINGS.strategies).forEach(function (k) {
    out.strategies[k] = typeof stratIn[k] === 'boolean' ? stratIn[k] : DEFAULT_SETTINGS.strategies[k];
  });
  return out;
}

function getSettings() {
  return new Promise(function (resolve) {
    chrome.storage.local.get(['goldScalpSettings'], function (items) {
      resolve(sanitizeSettings(items && items.goldScalpSettings));
    });
  });
}

function sendTelegram(text) {
  return getSettings().then(function (settings) {
    if (!settings.telegramBotToken || !settings.telegramChatId) {
      return { ok: false, error: 'TELEGRAM_NOT_CONFIGURED' };
    }
    var url = 'https://api.telegram.org/bot' + settings.telegramBotToken + '/sendMessage';
    return fetchWithTimeout(url, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        chat_id: settings.telegramChatId,
        text: text,
        parse_mode: 'HTML',
        disable_web_page_preview: true
      })
    }).then(function (res) {
      return res.json().catch(function () { return null; }).then(function (body) {
        if (res.ok && body && body.ok) return { ok: true };
        return { ok: false, error: (body && body.description) || ('HTTP ' + res.status) };
      });
    }).catch(function (err) {
      return { ok: false, error: err && err.message ? err.message : 'NETWORK_ERROR' };
    });
  });
}

/* ---- V38: Telegram send-claim registry (anti-duplicate) ----
   In-memory map hydrated from storage at worker start, written
   through on every claim, so a service-worker restart does not
   reopen the 10-minute duplicate window. */
var telegramClaims = {};
/* V40: hydration is a promise the send path WAITS for. MV3 workers
   restart constantly; in V38/V39 a SEND_TELEGRAM arriving in the
   first milliseconds (before the storage read landed) saw an empty
   map and re-sent a signal another tab had already claimed. */
var claimsReady = new Promise(function (resolve) {
  try {
    chrome.storage.local.get(['goldScalpTelegramClaims'], function (res) {
      if (res && res.goldScalpTelegramClaims) telegramClaims = res.goldScalpTelegramClaims;
      resolve();
    });
  } catch (e) { resolve(); }
});
function persistTelegramClaims() {
  try { chrome.storage.local.set({ goldScalpTelegramClaims: telegramClaims }); } catch (e) {}
}
function claimTelegramSend(fp) {
  var now = Date.now();
  Object.keys(telegramClaims).forEach(function (k) { if (now - telegramClaims[k] > 600000) delete telegramClaims[k]; });
  if (telegramClaims[fp] && now - telegramClaims[fp] < 600000) return false;
  telegramClaims[fp] = now;
  persistTelegramClaims();
  return true;
}
function releaseTelegramSend(fp) {
  if (telegramClaims[fp]) { delete telegramClaims[fp]; persistTelegramClaims(); }
}

chrome.runtime.onMessage.addListener(function (message, sender, sendResponse) {
  if (!message || !message.type) return false;

  if (message.type === 'GET_SETTINGS') {
    getSettings().then(function (s) { sendResponse({ ok: true, settings: s }); });
    return true;
  }

  if (message.type === 'SAVE_SETTINGS') {
    chrome.storage.local.set({ goldScalpSettings: message.settings }, function () {
      sendResponse({ ok: !chrome.runtime.lastError, error: chrome.runtime.lastError ? chrome.runtime.lastError.message : null });
    });
    return true;
  }

  if (message.type === 'FETCH_KLINES') {
    fetchKlines(message.symbol || 'XAU_USDT', message.interval || 'Min1', message.limit || 300)
      .then(function (data) { sendResponse({ ok: true, data: data }); })
      .catch(function (err) { sendResponse({ ok: false, error: err && err.message ? err.message : 'FETCH_FAILED' }); });
    return true;
  }

  if (message.type === 'FETCH_DEALS') {
    fetchDeals(message.symbol || 'XAU_USDT', message.limit || 100)
      .then(function (data) { sendResponse({ ok: true, data: data }); })
      .catch(function (err) { sendResponse({ ok: false, error: err && err.message ? err.message : 'FETCH_FAILED' }); });
    return true;
  }

  if (message.type === 'FETCH_TICKER') {
    fetchTicker(message.symbol || 'XAU_USDT')
      .then(function (data) { sendResponse({ ok: true, data: data }); })
      .catch(function (err) { sendResponse({ ok: false, error: err && err.message ? err.message : 'FETCH_FAILED' }); });
    return true;
  }

  if (message.type === 'SEND_TELEGRAM') {
    if (typeof message.text !== 'string' || !message.text) {
      sendResponse({ ok: false, error: 'EMPTY_MESSAGE' });
      return false;
    }
    // V38: global duplicate guard. Every tab runs its own content
    // script with its own in-page dedupe, so the same signal could be
    // sent once per tab. The claim registry lives HERE (one service
    // worker for all tabs): the first sender claims the fingerprint,
    // everyone else is skipped.
    var fp = (typeof message.fingerprint === 'string' && message.fingerprint) ? message.fingerprint : null;
    claimsReady.then(function () {
      if (fp && !claimTelegramSend(fp)) {
        sendResponse({ ok: true, skipped: true, error: 'DUPLICATE_GLOBAL' });
        return;
      }
      sendTelegram(message.text).then(function (result) {
        if (fp && !result.ok) releaseTelegramSend(fp);   // a failed send may be retried
        sendResponse(result);
      });
    });
    return true;
  }

  if (message.type === 'AUTO_SYNC_TELEGRAM') {
    autoSyncTelegram(message.token).then(function (result) { sendResponse(result); });
    return true;
  }

  if (message.type === 'TEST_TELEGRAM') {
    sendTelegram('✅ <b>GoldScalp Pro V42</b> connected.\nTelegram alerts are working.').then(function (result) { sendResponse(result); });
    return true;
  }

  return false;
});

chrome.runtime.onInstalled.addListener(function (details) {
  getSettings().then(function (settings) {
    chrome.storage.local.set({ goldScalpSettings: settings });
  });
  console.log('[GoldScalp Pro V42] Installed:', details.reason);
});

console.log('[GoldScalp Pro V42] Background service worker ready.');
