package com.example.unlockcounter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF

/** The ring and the 7-day chart, drawn the same way for the widget and the app. */
object Drawings {

    /** How full the ring is (0..1+) and its colour: goal if set, else the week average. */
    fun ringState(c: Context, s: Summary): Pair<Float, Int> {
        val goal = Prefs.goal(c)
        val ref = if (goal > 0) goal else (s.weekAvg ?: 0)
        val p = if (ref > 0) s.today / ref.toFloat() else 0f
        val color = when {
            goal > 0 && p >= 1f -> c.getColor(R.color.widget_over)
            goal > 0 && p >= 0.8f -> c.getColor(R.color.widget_warn)
            else -> c.getColor(R.color.widget_accent)
        }
        return p to color
    }

    fun ring(c: Context, s: Summary, sizePx: Int = 360, trackColor: Int = c.getColor(R.color.widget_track)): Bitmap {
        val (p, color) = ringState(c, s)
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val stroke = sizePx * 0.085f
        val box = RectF(stroke / 2, stroke / 2, sizePx - stroke / 2, sizePx - stroke / 2)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND
        }
        paint.color = trackColor
        cv.drawArc(box, 0f, 360f, false, paint)
        if (p > 0f) {
            paint.color = color
            cv.drawArc(box, -90f, 360f * p.coerceAtMost(1f), false, paint)
        }
        return bmp
    }

    /** Rounded bars, today in the accent colour, the goal as a dashed line, day letters below. */
    fun chart(c: Context, s: Summary, w: Int = 720, h: Int = 260): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val accent = c.getColor(R.color.widget_accent)
        val track = c.getColor(R.color.widget_track)
        val sub = c.getColor(R.color.widget_sub)
        val ink = c.getColor(R.color.widget_ink)
        val goal = Prefs.goal(c)
        val labelH = 46f; val topPad = 40f
        val max = maxOf(s.last7.maxOrNull() ?: 0, goal, 1).toFloat()
        val plotH = h - labelH - topPad
        val slot = w / 7f; val barW = slot * 0.5f

        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 28f }
        val bar = Paint(Paint.ANTI_ALIAS_FLAG)
        s.last7.forEachIndexed { i, n ->
            val today = i == 6
            val cx = slot * i + slot / 2
            val top = minOf(topPad + plotH * (1 - n / max), topPad + plotH - barW) // at least a round dot
            bar.color = if (today) accent else (accent and 0x00FFFFFF) or 0x59000000
            cv.drawRoundRect(RectF(cx - barW / 2, top, cx + barW / 2, topPad + plotH), barW / 2, barW / 2, bar)
            text.color = if (today) ink else sub
            text.isFakeBoldText = today
            cv.drawText(s.dayLabels[i], cx, h - 10f, text)
            if (n > 0) cv.drawText(n.toString(), cx, top - 10f, text)
        }
        if (goal > 0) {
            val y = topPad + plotH * (1 - goal / max)
            cv.drawLine(0f, y, w.toFloat(), y, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = sub; alpha = 140; strokeWidth = 3f; style = Paint.Style.STROKE
                pathEffect = DashPathEffect(floatArrayOf(12f, 10f), 0f)
            })
        }
        return bmp
    }
}
