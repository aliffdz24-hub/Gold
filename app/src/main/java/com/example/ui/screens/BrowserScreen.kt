package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * Silent hidden background market slot while MEXC Futures candles (1m/5m/15m/1h),
 * order flow, and tickers are fetched natively via OkHttp (`MexcClient`) without
 * spawning a heavy Chromium WebView render process or third-party WebRTC telemetry.
 */
@Composable
fun HiddenBackgroundMarketWebView(
    symbol: String = "XAU_USDT",
    modifier: Modifier = Modifier
) {
    @Suppress("UNUSED_VARIABLE")
    val cleanSym = symbol.trim().ifBlank { "XAU_USDT" }
    Box(
        modifier = modifier
            .size(1.dp)
            .alpha(0f)
            .testTag("hidden_background_browser")
    )
}

fun openExternalUrl(context: Context, rawUrl: String) {
    val clean = rawUrl.trim()
    if (clean.isEmpty()) return
    try {
        val uri = Uri.parse(
            if (clean.startsWith("http://") || clean.startsWith("https://")) clean else "https://$clean"
        )
        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (_: Exception) {
    }
}
