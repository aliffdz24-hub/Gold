package com.example.ui.screens

import com.example.engine.LiveMarketSnapshot
import java.util.Locale

enum class ChartFeedSource(val labelAr: String, val url: String, val tag: String) {
    MEXC(
        labelAr = "MEXC XAU/USDT",
        url = LiveChartWebPresets.MEXC_XAU_FUTURES_URL,
        tag = "chart_chip_mexc"
    ),
    TRADINGVIEW(
        labelAr = "TradingView XAU/USD",
        url = LiveChartWebPresets.TRADINGVIEW_XAUUSD_URL,
        tag = "chart_chip_tradingview"
    ),
    LOCAL(
        labelAr = "شارت محلي فوري",
        url = LiveChartWebPresets.LOCAL_CHART_URL,
        tag = "chart_chip_local"
    )
}

object LiveChartWebPresets {
    const val LOCAL_CHART_URL = "local://chart"
    const val MEXC_XAU_FUTURES_URL = "https://www.mexc.com/futures/XAU_USDT"
    const val TRADINGVIEW_XAUUSD_URL = "https://www.tradingview.com/chart/?symbol=OANDA%3AXAUUSD"

    fun detectSource(currentUrl: String): ChartFeedSource? {
        val normalized = currentUrl.trim().lowercase(Locale.US)
        return when {
            normalized == LOCAL_CHART_URL -> ChartFeedSource.LOCAL
            normalized.contains("mexc.com") -> ChartFeedSource.MEXC
            normalized.contains("tradingview.com") -> ChartFeedSource.TRADINGVIEW
            else -> null
        }
    }

    fun isPresetUrl(url: String): Boolean {
        val clean = url.trim().lowercase(Locale.US)
        return clean == LOCAL_CHART_URL ||
            clean.startsWith(MEXC_XAU_FUTURES_URL.lowercase(Locale.US)) ||
            clean.startsWith("https://www.tradingview.com/chart/?symbol=oanda%3axauusd")
    }

    fun buildLocalChartHubHtml(snapshot: LiveMarketSnapshot, serverBaseUrl: String, isDark: Boolean): String {
        val priceStr = snapshot.price?.let { String.format(Locale.US, "%.2f", it) } ?: "—"
        val regimeStr = snapshot.regime?.type ?: "—"
        val biasStr = snapshot.bias15 ?: "—"
        val bgHex = if (isDark) "#0A0D12" else "#F7F5EE"
        val cardHex = if (isDark) "#121720" else "#FFFFFF"
        val borderHex = if (isDark) "#283142" else "#D9D2BE"
        val textHex = if (isDark) "#E6EDF3" else "#181C24"
        val subHex = if (isDark) "#8B949E" else "#58606E"
        val goldHex = if (isDark) "#F5C542" else "#9A6F00"
        val canvasBg = if (isDark) "#070A0F" else "#EEEADF"
        val linkBg = if (isDark) "#1A212E" else "#EEEADF"
        return """
            <!DOCTYPE html>
            <html lang="ar" dir="rtl">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>GoldScalp Pro — شارت المتصفح المحلي</title>
              <style>
                *{box-sizing:border-box}
                body{margin:0;padding:14px;background:$bgHex;color:$textHex;font-family:system-ui,-apple-system,sans-serif}
                .card{background:$cardHex;border:1px solid $borderHex;border-radius:14px;padding:14px;margin-bottom:12px}
                .row{display:flex;justify-content:space-between;align-items:center;gap:8px;flex-wrap:wrap}
                .gold{color:$goldHex;font-weight:700}
                .price{font-size:28px;font-weight:800;font-family:monospace;color:$goldHex}
                .sub{color:$subHex;font-size:12px}
                canvas{width:100%;height:210px;background:$canvasBg;border:1px solid $borderHex;border-radius:10px;display:block;margin-top:10px}
                .search{display:flex;gap:8px;margin-top:8px}
                input{flex:1;padding:10px 12px;border-radius:10px;border:1px solid $borderHex;background:$bgHex;color:$textHex;font-size:14px}
                button{padding:10px 14px;border-radius:10px;border:none;background:$goldHex;color:${if (isDark) "#1A1405" else "#FFFFFF"};font-weight:700;cursor:pointer}
                .links{display:grid;grid-template-columns:1fr 1fr;gap:8px;margin-top:8px}
                .linkCard{display:block;padding:10px;border-radius:10px;background:$linkBg;border:1px solid $borderHex;color:$textHex;text-decoration:none;font-size:13px}
                .linkCard small{display:block;color:$subHex;font-size:11px;margin-top:2px}
              </style>
            </head>
            <body>
              <div class="card">
                <div class="row">
                  <div>
                    <div class="gold">XAU_USDT · شارت الخادم المحلي</div>
                    <div class="price" id="livePrice">$priceStr</div>
                  </div>
                  <div style="text-align:left">
                    <div class="sub" id="liveMeta">Regime: $regimeStr · Bias 15m: $biasStr</div>
                    <div class="sub" id="vpMeta">VAH/POC/VAL: —</div>
                  </div>
                </div>
                <canvas id="chart" width="640" height="240"></canvas>
              </div>

              <div class="card">
                <div class="gold">فتح شارت مباشر أو بحث سريع</div>
                <form class="search" onsubmit="event.preventDefault(); var q=document.getElementById('q').value.trim(); if(q) window.location.href='https://duckduckgo.com/?q='+encodeURIComponent(q);">
                  <input id="q" type="text" placeholder="ابحث عن أخبار الذهب أو رابط شارت..." />
                  <button type="submit">بحث</button>
                </form>
                <div class="links">
                  <a class="linkCard" href="$MEXC_XAU_FUTURES_URL"><b>MEXC XAU_USDT</b><small>شارت العقود الآجلة المباشر</small></a>
                  <a class="linkCard" href="$TRADINGVIEW_XAUUSD_URL"><b>TradingView XAU/USD</b><small>شارت TradingView التفاعلي</small></a>
                  <a class="linkCard" href="https://www.investing.com/commodities/gold"><b>Investing.com Gold</b><small>سعر الذهب والأخبار</small></a>
                  <a class="linkCard" href="$serverBaseUrl/"><b>لوحة الخادم المحلي</b><small>بيانات Room JSON</small></a>
                </div>
              </div>

              <script>
                async function loadChart() {
                  try {
                    const [stRes, cRes] = await Promise.all([
                      fetch('$serverBaseUrl/api/status'),
                      fetch('$serverBaseUrl/api/candles?tf=1m')
                    ]);
                    const st = await stRes.json();
                    const candles = await cRes.json();
                    if (st.price) document.getElementById('livePrice').textContent = Number(st.price).toFixed(2);
                    document.getElementById('liveMeta').textContent = 'Regime: ' + (st.regime||'—') + ' · Bias 15m: ' + (st.bias15||'—');
                    if (st.poc) document.getElementById('vpMeta').textContent = 'VAH ' + Number(st.vah).toFixed(2) + ' · POC ' + Number(st.poc).toFixed(2) + ' · VAL ' + Number(st.val).toFixed(2);
                    drawCandles(candles, st.poc);
                  } catch(e) {}
                }
                function drawCandles(list, poc) {
                  const cv = document.getElementById('chart');
                  const ctx = cv.getContext('2d');
                  const W = cv.width, H = cv.height;
                  ctx.clearRect(0, 0, W, H);
                  if (!Array.isArray(list) || list.length < 2) {
                    ctx.fillStyle = '#8B949E';
                    ctx.font = '14px sans-serif';
                    ctx.fillText('في انتظار تجميع الشموع في الخادم المحلي...', 20, H/2);
                    return;
                  }
                  const slice = list.slice(-70);
                  let minP = Infinity, maxP = -Infinity;
                  for (const c of slice) { if (c.l < minP) minP = c.l; if (c.h > maxP) maxP = c.h; }
                  const pad = (maxP - minP) * 0.1 || 1;
                  minP -= pad; maxP += pad;
                  const yOf = p => H - ((p - minP) / (maxP - minP)) * (H - 16) - 8;
                  if (poc && poc >= minP && poc <= maxP) {
                    ctx.strokeStyle = 'rgba(245,197,66,0.45)';
                    ctx.setLineDash([4,4]);
                    ctx.beginPath(); ctx.moveTo(0, yOf(poc)); ctx.lineTo(W, yOf(poc)); ctx.stroke();
                    ctx.setLineDash([]);
                  }
                  const step = W / slice.length;
                  const bw = Math.max(2, step * 0.62);
                  slice.forEach((c, i) => {
                    const x = i * step + step * 0.5;
                    const up = c.c >= c.o;
                    ctx.strokeStyle = up ? '#3FB950' : '#F85149';
                    ctx.fillStyle = up ? '#3FB950' : '#F85149';
                    ctx.beginPath(); ctx.moveTo(x, yOf(c.h)); ctx.lineTo(x, yOf(c.l)); ctx.stroke();
                    const top = Math.min(yOf(c.o), yOf(c.c));
                    const bh = Math.max(2, Math.abs(yOf(c.c) - yOf(c.o)));
                    ctx.fillRect(x - bw/2, top, bw, bh);
                  });
                }
                loadChart();
                setInterval(loadChart, 1000);
              </script>
            </body>
            </html>
        """.trimIndent()
    }
}
