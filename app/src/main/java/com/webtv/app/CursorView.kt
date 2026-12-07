package com.webtv.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View

/** Cursor tipo "mouse" que se mueve con las flechas del control remoto. */
class CursorView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    var cx = 0f
        private set
    var cy = 0f
        private set
    var down = false
        set(v) { field = v; invalidate() }

    private val path = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * resources.displayMetrics.density
        strokeJoin = Paint.Join.ROUND
    }

    fun moveTo(x: Float, y: Float) {
        cx = x; cy = y
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val s = resources.displayMetrics.density * 1.4f
        path.reset()
        path.moveTo(cx, cy)
        path.lineTo(cx, cy + 20 * s)
        path.lineTo(cx + 5 * s, cy + 15.5f * s)
        path.lineTo(cx + 9 * s, cy + 24 * s)
        path.lineTo(cx + 12.5f * s, cy + 22.5f * s)
        path.lineTo(cx + 8.5f * s, cy + 14.5f * s)
        path.lineTo(cx + 15 * s, cy + 14.5f * s)
        path.close()
        fill.color = if (down) 0xFF8AB4F8.toInt() else Color.WHITE
        c.drawPath(path, fill)
        c.drawPath(path, stroke)
    }
}
