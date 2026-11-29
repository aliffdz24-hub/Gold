package com.example.server

import com.example.data.GoldScalpRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket

class LocalHttpServer(
    private val repository: GoldScalpRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    @Volatile var isRunning: Boolean = false
        private set
    @Volatile var currentPort: Int = 8765
        private set
    @Volatile var startedAt: Long = 0L
        private set

    fun start(port: Int = 8765): Boolean {
        if (isRunning && currentPort == port) return true
        stop()
        return try {
            val socket = ServerSocket()
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(port))
            serverSocket = socket
            currentPort = port
            isRunning = true
            startedAt = System.currentTimeMillis()
            acceptJob = scope.launch {
                repository.addLog("HTTP", "SERVER", "تم تشغيل الخادم المحلي على المنفذ $port")
                while (isActive && isRunning) {
                    try {
                        val client = socket.accept()
                        launch { handleClient(client) }
                    } catch (_: Exception) {
                        if (!isRunning) break
                    }
                }
            }
            true
        } catch (e: Exception) {
            isRunning = false
            scope.launch {
                repository.addLog("WARN", "SERVER", "تعذر فتح المنفذ $port: ${e.message}")
            }
            false
        }
    }

    fun stop() {
        isRunning = false
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        acceptJob?.cancel()
        acceptJob = null
    }

    fun getDisplayUrl(): String {
        val ip = getLocalIpAddress() ?: "127.0.0.1"
        return "http://$ip:$currentPort"
    }

    fun getLocalhostUrl(): String = "http://127.0.0.1:$currentPort"

    private suspend fun handleClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 5000
            val reader = BufferedReader(InputStreamReader(s.getInputStream()))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            val rawPath = if (parts.size >= 2) parts[1] else "/"
            val path = rawPath.substringBefore("?")
            val query = rawPath.substringAfter("?", "")

            // Consume headers
            while (true) {
                val line = reader.readLine()
                if (line.isNullOrEmpty()) break
            }

            val out = s.getOutputStream()
            when (path) {
                "/", "/index.html" -> writeResponse(out, 200, "text/html; charset=utf-8", buildDashboardHtml())
                "/api/status" -> writeResponse(out, 200, "application/json; charset=utf-8", buildStatusJson())
                "/api/signals" -> writeResponse(out, 200, "application/json; charset=utf-8", buildSignalsJson())
                "/api/candles" -> {
                    val tf = query.split("&")
                        .firstOrNull { it.startsWith("tf=") }
                        ?.substringAfter("tf=")
                        ?: "1m"
                    writeResponse(out, 200, "application/json; charset=utf-8", buildCandlesJson(tf))
                }
                "/api/flow" -> writeResponse(out, 200, "application/json; charset=utf-8", buildFlowJson())
                "/api/prices" -> writeResponse(out, 200, "application/json; charset=utf-8", buildPricesJson())
                else -> writeResponse(out, 404, "application/json; charset=utf-8", """{"error":"Not found"}""")
            }
        }
    }

    private fun writeResponse(
        out: OutputStream,
        code: Int,
        contentType: String,
        body: String,
        contentDisposition: String? = null
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val statusText = if (code == 200) "OK" else "Not Found"
        val headers = buildString {
            append("HTTP/1.1 $code $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            if (contentDisposition != null) {
                append("Content-Disposition: $contentDisposition\r\n")
            }
            append("Content-Length: ${bytes.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    private fun buildStatusJson(): String {
        val snap = repository.snapshot.value
        val obj = JSONObject().apply {
            put("version", "42.0.0")
            put("symbol", snap.symbol)
            put("price", snap.price ?: JSONObject.NULL)
            put("rsi1m", snap.rsi1m ?: JSONObject.NULL)
            put("atr1m", snap.atr1m ?: JSONObject.NULL)
            put("ema200_5m", snap.ema200_5m ?: JSONObject.NULL)
            put("bias15", snap.bias15 ?: JSONObject.NULL)
            put("session", snap.session?.name ?: JSONObject.NULL)
            put("regime", snap.regime?.type ?: JSONObject.NULL)
            put("adx", snap.regime?.adx ?: JSONObject.NULL)
            put("atrPercentile", snap.regime?.atrPercentile ?: JSONObject.NULL)
            put("cvd", snap.flow.cvd)
            put("lastDelta", snap.flow.lastDelta)
            put("buyPressure30m", snap.flow.buyPressureWindow ?: JSONObject.NULL)
            put("vah", snap.volumeProfile?.vah ?: JSONObject.NULL)
            put("poc", snap.volumeProfile?.poc ?: JSONObject.NULL)
            put("val", snap.volumeProfile?.valPrice ?: JSONObject.NULL)
            put("candleCount1m", snap.candleCount1m)
            put("lastPollAt", snap.lastPollAt)
            put("uptimeSec", if (startedAt > 0) (System.currentTimeMillis() - startedAt) / 1000 else 0)
        }
        return obj.toString()
    }

    private suspend fun buildSignalsJson(): String {
        val list = repository.getRecentSignalsOnce()
        val arr = JSONArray()
        for (s in list) {
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("symbol", s.symbol)
                put("strategy", s.strategy)
                put("direction", s.direction)
                put("entry", s.entry)
                put("stopLoss", s.stopLoss)
                put("takeProfit1", s.takeProfit1)
                put("takeProfit2", s.takeProfit2)
                put("takeProfit3", s.takeProfit3)
                put("score", s.score)
                put("verdict", s.analystVerdict)
                put("confidence", s.analystConfidence)
                put("hardVeto", s.hardVeto ?: JSONObject.NULL)
                put("telegramStatus", s.telegramStatus)
                put("createdAt", s.createdAt)
            })
        }
        return arr.toString()
    }

    private suspend fun buildCandlesJson(tf: String): String {
        val list = repository.getLocalCandlesOnce(tf).takeLast(120)
        val arr = JSONArray()
        for (c in list) {
            arr.put(JSONObject().apply {
                put("t", c.t)
                put("o", c.o)
                put("h", c.h)
                put("l", c.l)
                put("c", c.c)
                put("v", c.v)
            })
        }
        return arr.toString()
    }

    private fun buildFlowJson(): String {
        val flow = repository.flowEngine.getSnapshot()
        val series = JSONArray()
        for (p in flow.cvdSeries.takeLast(90)) {
            series.put(JSONObject().apply {
                put("t", p.t)
                put("cvd", p.cvd)
            })
        }
        return JSONObject().apply {
            put("cvd", flow.cvd)
            put("lastDelta", flow.lastDelta)
            put("buyPressureWindow", flow.buyPressureWindow ?: JSONObject.NULL)
            put("tradeCount", flow.tradeCount)
            put("series", series)
        }.toString()
    }

    private suspend fun buildPricesJson(): String {
        val prices = repository.getPriceHistoryOnce()
        val arr = JSONArray()
        for (p in prices) {
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("symbol", p.symbol)
                put("price", p.price)
                put("bid", p.bid ?: JSONObject.NULL)
                put("ask", p.ask ?: JSONObject.NULL)
                put("high24h", p.high24h ?: JSONObject.NULL)
                put("low24h", p.low24h ?: JSONObject.NULL)
                put("changePercent", p.changePercent ?: JSONObject.NULL)
                put("timestamp", p.timestamp)
            })
        }
        return arr.toString()
    }

    private fun buildDashboardHtml(): String = """
        <!DOCTYPE html>
        <html lang="ar" dir="rtl">
        <head>
          <meta charset="UTF-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1.0" />
          <title>GoldScalp Pro — الخادم المحلي</title>
          <style>
            body{margin:0;padding:16px;font-family:system-ui,sans-serif;background:#0A0D12;color:#E6EDF3}
            .card{background:#121720;border:1px solid #283142;border-radius:14px;padding:14px;margin-bottom:12px}
            .gold{color:#F5C542;font-weight:700}
            .price{font-size:32px;font-weight:800;font-family:monospace;color:#F5C542}
            .grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(130px,1fr));gap:8px;margin-top:10px}
            .cell{background:#1A212E;border-radius:10px;padding:10px}
            .cell span{color:#8B949E;font-size:11px;display:block}
            .cell b{font-family:monospace;font-size:15px}
            .sig{border-right:4px solid #3FB950;padding:10px;background:#1A212E;border-radius:8px;margin:8px 0}
            .sig.short{border-color:#F85149}
            .sig.veto{border-color:#D29922;opacity:.85}
            a{color:#58A6FF;text-decoration:none;margin-left:10px;font-size:12px}
          </style>
        </head>
        <body>
          <div class="card">
            <div class="gold">GoldScalp Pro V42 — خادم الهاتف المحلي</div>
            <div class="price" id="price">—</div>
            <div id="meta" style="color:#8B949E;font-size:12px">جارٍ تحميل البيانات الحية من MEXC...</div>
            <div class="grid">
              <div class="cell"><span>النظام (Regime)</span><b id="regime">—</b></div>
              <div class="cell"><span>انحياز 15m</span><b id="bias">—</b></div>
              <div class="cell"><span>RSI 1m</span><b id="rsi">—</b></div>
              <div class="cell"><span>ATR 1m</span><b id="atr">—</b></div>
              <div class="cell"><span>CVD</span><b id="cvd">—</b></div>
              <div class="cell"><span>POC</span><b id="poc">—</b></div>
            </div>
            <div style="margin-top:10px">
              <a href="/api/status" target="_blank">/api/status</a>
              <a href="/api/signals" target="_blank">/api/signals</a>
              <a href="/api/candles?tf=1m" target="_blank">/api/candles</a>
              <a href="/api/flow" target="_blank">/api/flow</a>
              <a href="/api/prices" target="_blank">/api/prices</a>
            </div>
          </div>
          <div class="card">
            <div style="display:flex;justify-content:space-between;align-items:center">
              <div class="gold">منحنى اتجاه XAU/USDT المباشر (الجلسة الحالية)</div>
              <small id="trendMeta" style="color:#8B949E;font-family:monospace">—</small>
            </div>
            <svg id="trendSvg" viewBox="0 0 600 180" style="width:100%;height:180px;background:#070A0F;border:1px solid #283142;border-radius:10px;margin-top:8px"></svg>
          </div>
          <div class="card">
            <div class="gold">أحدث الصفقات (+90% · الجلسة الحية)</div>
            <div id="signals"></div>
          </div>
          <script>
            function renderTrendSvg(rows){
              const svg = document.getElementById('trendSvg');
              if(!Array.isArray(rows) || rows.length < 2){
                svg.innerHTML = '<text x="20" y="95" fill="#8B949E" font-size="13">في انتظار تدفق أسعار XAU/USDT الحية من MEXC...</text>';
                return;
              }
              const pts = rows.slice(0, 80).reverse();
              const W = 600, H = 180, padL = 10, padR = 64, padT = 16, padB = 22;
              const pw = W - padL - padR, ph = H - padT - padB;
              let minP = Infinity, maxP = -Infinity;
              pts.forEach(p => { if(p.price < minP) minP = p.price; if(p.price > maxP) maxP = p.price; });
              const dPad = (maxP - minP) * 0.1 || 0.5;
              const yMin = minP - dPad, yMax = maxP + dPad;
              const xOf = i => padL + (i / (pts.length - 1)) * pw;
              const yOf = p => padT + ph - ((p - yMin) / (yMax - yMin)) * ph;
              const up = pts[pts.length - 1].price >= pts[0].price;
              const col = up ? '#3FB950' : '#F85149';
              let lineD = '';
              pts.forEach((p, i) => { lineD += (i===0?'M':'L') + xOf(i).toFixed(1) + ',' + yOf(p.price).toFixed(1) + ' '; });
              const areaD = lineD + 'L' + xOf(pts.length-1).toFixed(1) + ',' + (padT+ph) + ' L' + padL + ',' + (padT+ph) + ' Z';
              const delta = pts[pts.length - 1].price - pts[0].price;
              document.getElementById('trendMeta').textContent = pts.length + ' pts | ' + (delta>=0?'+':'') + delta.toFixed(2);
              svg.innerHTML =
                '<defs><linearGradient id="gFill" x1="0" y1="0" x2="0" y2="1"><stop offset="0%" stop-color="'+col+'" stop-opacity="0.32"/><stop offset="100%" stop-color="'+col+'" stop-opacity="0"/></linearGradient></defs>' +
                '<line x1="'+padL+'" y1="'+yOf(maxP).toFixed(1)+'" x2="'+(padL+pw)+'" y2="'+yOf(maxP).toFixed(1)+'" stroke="#222B3A" stroke-dasharray="4 4"/>' +
                '<line x1="'+padL+'" y1="'+yOf(minP).toFixed(1)+'" x2="'+(padL+pw)+'" y2="'+yOf(minP).toFixed(1)+'" stroke="#222B3A" stroke-dasharray="4 4"/>' +
                '<text x="'+(padL+pw+6)+'" y="'+(yOf(maxP)+4).toFixed(1)+'" fill="#8B949E" font-size="10" font-family="monospace">'+maxP.toFixed(2)+'</text>' +
                '<text x="'+(padL+pw+6)+'" y="'+(yOf(minP)+4).toFixed(1)+'" fill="#8B949E" font-size="10" font-family="monospace">'+minP.toFixed(2)+'</text>' +
                '<path d="'+areaD+'" fill="url(#gFill)"/>' +
                '<path d="'+lineD+'" fill="none" stroke="'+col+'" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"/>' +
                '<circle cx="'+xOf(pts.length-1).toFixed(1)+'" cy="'+yOf(pts[pts.length-1].price).toFixed(1)+'" r="4" fill="#F5C542"/>';
            }
            async function refresh(){
              try{
                const st = await (await fetch('/api/status')).json();
                document.getElementById('price').textContent = st.price ? Number(st.price).toFixed(2) : '—';
                document.getElementById('regime').textContent = st.regime || '—';
                document.getElementById('bias').textContent = st.bias15 || '—';
                document.getElementById('rsi').textContent = st.rsi1m ? Number(st.rsi1m).toFixed(1) : '—';
                document.getElementById('atr').textContent = st.atr1m ? Number(st.atr1m).toFixed(2) : '—';
                document.getElementById('cvd').textContent = st.cvd ? Number(st.cvd).toFixed(0) : '0';
                document.getElementById('poc').textContent = st.poc ? Number(st.poc).toFixed(2) : '—';
                document.getElementById('meta').textContent = st.symbol + ' · الجلسة: ' + (st.session||'—') + ' · شموع MEXC: ' + st.candleCount1m;
                const prices = await (await fetch('/api/prices')).json();
                renderTrendSvg(prices);
                const sigs = await (await fetch('/api/signals')).json();
                document.getElementById('signals').innerHTML = sigs.slice(0,15).map(s =>
                  '<div class="sig ' + (s.verdict==='VETO'?'veto':(s.direction==='SHORT'?'short':'')) + '">' +
                  '<b>' + s.direction + ' · ' + s.strategy + '</b> (' + s.score + '% · ' + s.verdict + ')<br>' +
                  'دخول: ' + s.entry + ' | وقف خسارة: ' + s.stopLoss + ' | ربح 1: ' + s.takeProfit1 + ' | ربح 2: ' + s.takeProfit2 + ' | ربح 3: ' + (s.takeProfit3 || s.takeProfit2) +
                  (s.hardVeto ? '<br><small>سبب الرفض: ' + s.hardVeto + '</small>' : '') +
                  '</div>'
                ).join('') || '<p style="color:#8B949E">لا توجد صفقات +90% في هذه الجلسة بعد.</p>';
              }catch(e){}
            }
            refresh();
            setInterval(refresh, 1000);
          </script>
        </body>
        </html>
    """.trimIndent()

    companion object {
        fun getLocalIpAddress(): String? {
            return try {
                val interfaces = NetworkInterface.getNetworkInterfaces()
                for (intf in interfaces) {
                    if (!intf.isUp || intf.isLoopback) continue
                    val addrs = intf.inetAddresses
                    for (addr in addrs) {
                        if (!addr.isLoopbackAddress && addr is Inet4Address) {
                            return addr.hostAddress
                        }
                    }
                }
                null
            } catch (_: Exception) {
                null
            }
        }
    }
}
