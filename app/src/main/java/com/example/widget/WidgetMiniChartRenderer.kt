package com.example.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import com.example.data.local.GoldPriceEntity

object WidgetMiniChartRenderer {

    fun renderBitmap(
        chronologicalPrices: List<GoldPriceEntity>,
        widthPx: Int = 520,
        heightPx: Int = 140
    ): Bitmap {
        val w = widthPx.coerceAtLeast(120)
        val h = heightPx.coerceAtLeast(60)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Subtle chart container background
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF0A0F18.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), 16f, 16f, bgPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF222B3A.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRoundRect(1f, 1f, (w - 1).toFloat(), (h - 1).toFloat(), 16f, 16f, borderPaint)

        val points = chronologicalPrices.takeLast(40)
        if (points.size < 2) {
            val emptyLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF3A4659.toInt()
                strokeWidth = 3f
                pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
            }
            canvas.drawLine(20f, h / 2f, (w - 20).toFloat(), h / 2f, emptyLine)
            return bitmap
        }

        val padX = 14f
        val padY = 14f
        val plotW = (w - padX * 2f).coerceAtLeast(10f)
        val plotH = (h - padY * 2f).coerceAtLeast(10f)

        val minP = points.minOf { it.price }
        val maxP = points.maxOf { it.price }
        val span = (maxP - minP).takeIf { it > 0.001 } ?: 1.0
        val paddedMin = minP - span * 0.1
        val paddedMax = maxP + span * 0.1
        val yRange = (paddedMax - paddedMin).coerceAtLeast(0.001)

        val isUp = points.last().price >= points.first().price
        val lineColor = if (isUp) 0xFF3FB950.toInt() else 0xFFF85149.toInt()
        val fillTop = if (isUp) 0x553FB950 else 0x55F85149

        // Mid reference dashed line
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x44F5C542
            strokeWidth = 1.5f
            pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
        }
        canvas.drawLine(padX, padY + plotH / 2f, padX + plotW, padY + plotH / 2f, gridPaint)

        val linePath = Path()
        val areaPath = Path()
        var lastX = padX
        var lastY = padY + plotH / 2f

        for (i in points.indices) {
            val x = padX + (i.toFloat() / (points.size - 1).toFloat()) * plotW
            val normY = ((points[i].price - paddedMin) / yRange).toFloat().coerceIn(0f, 1f)
            val y = padY + plotH - normY * plotH
            if (i == 0) {
                linePath.moveTo(x, y)
                areaPath.moveTo(x, padY + plotH)
                areaPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                areaPath.lineTo(x, y)
            }
            lastX = x
            lastY = y
        }
        areaPath.lineTo(lastX, padY + plotH)
        areaPath.close()

        val areaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                0f, padY, 0f, padY + plotH,
                fillTop, 0x00000000,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(areaPath, areaPaint)

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lineColor
            style = Paint.Style.STROKE
            strokeWidth = 4.2f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(linePath, strokePaint)

        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillTop
            style = Paint.Style.FILL
        }
        canvas.drawCircle(lastX, lastY, 9f, haloPaint)

        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF5C542.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawCircle(lastX, lastY, 4.5f, dotPaint)

        return bitmap
    }
}
