package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.local.GoldPriceEntity
import java.io.File
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class PriceCsvExport(
    val fileName: String,
    val csvContent: String,
    val rowCount: Int
)

object PriceCsvExporter {

    const val CSV_MIME_TYPE = "text/csv"

    private val CSV_HEADER = listOf(
        "id",
        "symbol",
        "timestamp_ms",
        "timestamp_utc",
        "timestamp_local",
        "price",
        "bid",
        "ask",
        "spread",
        "high_24h",
        "low_24h",
        "volume_24h",
        "change_percent"
    ).joinToString(",")

    fun suggestedFileName(
        symbol: String = "XAU_USDT",
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val cleanSymbol = symbol.trim().ifBlank { "XAU_USDT" }.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(nowMs))
        return "${cleanSymbol}_price_history_${stamp}.csv"
    }

    fun buildExport(
        entries: List<GoldPriceEntity>,
        symbol: String = "XAU_USDT",
        nowMs: Long = System.currentTimeMillis()
    ): PriceCsvExport {
        return PriceCsvExport(
            fileName = suggestedFileName(symbol, nowMs),
            csvContent = buildCsv(entries),
            rowCount = entries.size
        )
    }

    fun buildCsv(entries: List<GoldPriceEntity>): String {
        val utcFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val localFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

        return buildString {
            appendLine(CSV_HEADER)
            for (entry in entries) {
                val date = Date(entry.timestamp)
                val spread = if (entry.bid != null && entry.ask != null) {
                    formatSpread(entry.ask, entry.bid)
                } else {
                    ""
                }
                val row = listOf(
                    entry.id.toString(),
                    escapeCsv(entry.symbol),
                    entry.timestamp.toString(),
                    escapeCsv(utcFmt.format(date)),
                    escapeCsv(localFmt.format(date)),
                    formatNumber(entry.price),
                    formatNumber(entry.bid),
                    formatNumber(entry.ask),
                    spread,
                    formatNumber(entry.high24h),
                    formatNumber(entry.low24h),
                    formatNumber(entry.volume24h),
                    formatNumber(entry.changePercent)
                ).joinToString(",")
                appendLine(row)
            }
        }
    }

    fun writeCsvToUri(context: Context, uri: Uri, csvContent: String): Result<Unit> {
        return runCatching {
            val stream = context.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("تعذر فتح مسار الحفظ المحدد")
            stream.use { out ->
                out.write(csvContent.toByteArray(Charsets.UTF_8))
                out.flush()
            }
        }
    }

    fun createShareIntent(context: Context, fileName: String, csvContent: String): Result<Intent> {
        return runCatching {
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            // Keep cache tidy by deleting older temporary exports
            exportDir.listFiles()?.forEach { existing ->
                if (System.currentTimeMillis() - existing.lastModified() > 24L * 3600_000L) {
                    existing.delete()
                }
            }
            val file = File(exportDir, fileName)
            file.writeText(csvContent, Charsets.UTF_8)

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            Intent(Intent.ACTION_SEND).apply {
                type = CSV_MIME_TYPE
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, fileName)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    private fun formatNumber(value: Double?): String {
        if (value == null || !value.isFinite()) return ""
        val bd = BigDecimal.valueOf(value)
        return if (bd.compareTo(BigDecimal.ZERO) == 0) "0" else bd.stripTrailingZeros().toPlainString()
    }

    private fun formatSpread(ask: Double, bid: Double): String {
        if (!ask.isFinite() || !bid.isFinite()) return ""
        val bd = BigDecimal.valueOf(ask).subtract(BigDecimal.valueOf(bid))
        return if (bd.compareTo(BigDecimal.ZERO) == 0) "0" else bd.stripTrailingZeros().toPlainString()
    }

    private fun escapeCsv(raw: String): String {
        val needsQuotes = raw.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuotes) return raw
        return "\"${raw.replace("\"", "\"\"")}\""
    }
}
