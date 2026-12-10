@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.videomerge

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.media3.effect.BitmapOverlay

class SubStyle(val yFrac: Float, val sizeFrac: Float, val box: Boolean)

fun drawSubtitle(canvas: Canvas, text: String, w: Int, h: Int, st: SubStyle) {
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = h * st.sizeFrac
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
    }
    val maxW = (w * 0.92f).toInt()
    val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, maxW)
        .setAlignment(Layout.Alignment.ALIGN_CENTER)
        .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
        .build()
    var lineMax = 0f
    for (i in 0 until layout.lineCount) lineMax = maxOf(lineMax, layout.getLineWidth(i))
    val left = (w - layout.width) / 2f
    val top = (st.yFrac * h - layout.height / 2f).coerceIn(0f, (h - layout.height).toFloat().coerceAtLeast(0f))
    canvas.save()
    canvas.translate(left, top)
    if (st.box) {
        val pad = paint.textSize * 0.25f
        val bx = (layout.width - lineMax) / 2f
        val bp = Paint().apply { color = 0xB3000000.toInt() }
        canvas.drawRect(bx - pad, -pad * 0.5f, bx + lineMax + pad, layout.height + pad * 0.5f, bp)
    }
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = paint.textSize * 0.14f
    paint.strokeJoin = Paint.Join.ROUND
    paint.color = Color.BLACK
    layout.draw(canvas)
    paint.style = Paint.Style.FILL
    paint.color = Color.WHITE
    layout.draw(canvas)
    canvas.restore()
}

class SubtitleOverlay(
    private val cues: List<Cue>,
    private val w: Int,
    private val h: Int,
    private val style: SubStyle
) : BitmapOverlay() {

    private val empty: Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    private var lastIndex = -2
    private var current: Bitmap = empty

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val ms = presentationTimeUs / 1000
        val idx = cues.indexOfFirst { ms >= it.startMs && ms < it.endMs }
        if (idx != lastIndex) {
            lastIndex = idx
            current = if (idx < 0) {
                empty
            } else {
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                drawSubtitle(Canvas(bmp), cues[idx].text, w, h, style)
                bmp
            }
        }
        return current
    }
}
