/* popup.js - GoldScalp Pro V42 settings UI */
'use strict';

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

function $(id) { return document.getElementById(id); }

function collectSettings() {
  return {
    enabled: $('enabled').checked,
    symbol: $('symbol').value.trim() || 'XAU_USDT',
    telegramEnabled: $('telegramEnabled').checked,
    telegramBotToken: $('telegramBotToken').value.trim(),
    telegramChatId: $('telegramChatId').value.trim(),
    minScore: parseInt($('minScore').value, 10) || 65,
    ttlSeconds: parseInt($('ttlSeconds').value, 10) || 150,
    riskReward: parseFloat($('riskReward').value) || 2,
    maxSignalsPerHour: parseInt($('maxSignalsPerHour').value, 10) || 6,
    strategies: {
      goldPrime: $('stGoldPrime').checked,
      sessionORB: $('stSessionORB').checked,
      trendPullback: $('stTrendPullback').checked,
      meanReversion: $('stMeanReversion').checked,
      asianSweep: $('stAsianSweep').checked,
      smc: $('stSMC').checked
    },
    soundEnabled: $('soundEnabled').checked
  };
}

function applySettings(s) {
  $('enabled').checked = !!s.enabled;
  $('symbol').value = s.symbol || 'XAU_USDT';
  $('telegramEnabled').checked = !!s.telegramEnabled;
  $('telegramBotToken').value = s.telegramBotToken || '';
  $('telegramChatId').value = s.telegramChatId || '';
  $('minScore').value = s.minScore;
  $('minScoreValue').textContent = String(s.minScore);
  $('ttlSeconds').value = s.ttlSeconds;
  $('riskReward').value = s.riskReward;
  $('maxSignalsPerHour').value = s.maxSignalsPerHour;
  var st = s.strategies || {};
  $('stGoldPrime').checked = st.goldPrime !== false;
  $('stSessionORB').checked = st.sessionORB !== false;
  $('stTrendPullback').checked = st.trendPullback !== false;
  $('stMeanReversion').checked = st.meanReversion !== false;
  $('stAsianSweep').checked = st.asianSweep !== false;
  $('stSMC').checked = st.smc !== false;
  $('soundEnabled').checked = s.soundEnabled !== false;
}

function setStatus(text, isError) {
  var el = $('status');
  el.textContent = text;
  el.style.color = isError ? '#f85149' : '#3fb950';
}

function saveSettings(showStatus) {
  var settings = collectSettings();
  chrome.storage.local.set({ goldScalpSettings: settings }, function () {
    if (chrome.runtime.lastError) {
      setStatus('Save failed', true);
      return;
    }
    // Notify open MEXC tabs so the engine picks the new settings live.
    chrome.tabs.query({ url: ['https://www.mexc.com/*', 'https://futures.mexc.com/*', 'https://www.mexc.co/*'] }, function (tabs) {
      (tabs || []).forEach(function (tab) {
        chrome.tabs.sendMessage(tab.id, { type: 'SETTINGS_UPDATED', settings: settings }, function () {
          void chrome.runtime.lastError;
        });
      });
    });
    if (showStatus) setStatus('Saved ✓');
  });
}

document.addEventListener('DOMContentLoaded', function () {
  chrome.storage.local.get(['goldScalpSettings'], function (items) {
    var saved = (items && items.goldScalpSettings) || {};
    var merged = Object.assign({}, DEFAULT_SETTINGS, saved);
    merged.strategies = Object.assign({}, DEFAULT_SETTINGS.strategies, saved.strategies || {});
    applySettings(merged);
  });

  $('minScore').addEventListener('input', function () {
    $('minScoreValue').textContent = $('minScore').value;
  });

  $('save').addEventListener('click', function () { saveSettings(true); });
  $('enabled').addEventListener('change', function () { saveSettings(true); });

  $('syncTelegram').addEventListener('click', function () {
    saveSettings(false);
    setStatus('Syncing Chat ID…');
    setTimeout(function () {
      chrome.runtime.sendMessage({ type: 'AUTO_SYNC_TELEGRAM', token: $('telegramBotToken').value.trim() }, function (res) {
        if (chrome.runtime.lastError) { setStatus('No response from background', true); return; }
        if (res && res.ok) {
          $('telegramChatId').value = res.chatId;
          setStatus('Synced ✓ Chat ID: ' + res.chatId);
        } else if (res && res.error === 'NO_CHAT_FOUND') {
          setStatus('No chat found: message your bot first, then sync', true);
        } else {
          setStatus('Sync failed: ' + ((res && res.error) || 'unknown'), true);
        }
      });
    }, 250);
  });

  $('testTelegram').addEventListener('click', function () {
    saveSettings(false);
    setStatus('Sending test…');
    setTimeout(function () {
      chrome.runtime.sendMessage({ type: 'TEST_TELEGRAM' }, function (res) {
        if (chrome.runtime.lastError) { setStatus('No response from background', true); return; }
        if (res && res.ok) setStatus('Test sent ✓ Check Telegram');
        else setStatus('Failed: ' + ((res && res.error) || 'unknown'), true);
      });
    }, 250);
  });
});
