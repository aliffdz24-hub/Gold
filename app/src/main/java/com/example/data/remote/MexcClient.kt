package com.example.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class MexcClient {
    companion object {
        private const val BASE_URL = "https://contract.mexc.com/api/v1/contract"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun fetchKlines(symbol: String, interval: String, limit: Int): Result<String> =
        withContext(Dispatchers.IO) {
            val encSymbol = URLEncoder.encode(symbol, "UTF-8")
            val encInterval = URLEncoder.encode(interval, "UTF-8")
            val url = "$BASE_URL/kline/$encSymbol?interval=$encInterval&limit=$limit"
            executeGet(url)
        }

    suspend fun fetchDeals(symbol: String, limit: Int = 100): Result<String> =
        withContext(Dispatchers.IO) {
            val encSymbol = URLEncoder.encode(symbol, "UTF-8")
            val url = "$BASE_URL/deals/$encSymbol?limit=$limit"
            executeGet(url)
        }

    suspend fun fetchTicker(symbol: String): Result<String> =
        withContext(Dispatchers.IO) {
            val encSymbol = URLEncoder.encode(symbol, "UTF-8")
            val url = "$BASE_URL/ticker/$encSymbol"
            executeGet(url)
        }

    private fun executeGet(url: String): Result<String> {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", "GoldScalpPro-Android/42.0")
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    return Result.failure(IllegalStateException("HTTP ${res.code} من MEXC"))
                }
                val body = res.body?.string() ?: ""
                Result.success(body)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
