package com.brew.browser

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

class ProgressLine(context: Context) : View(context) {
    private val paint = Paint().apply { color = Ui.MAGENTA }
    var value = 0
        set(v) {
            field = v
            visibility = if (v in 1..99) VISIBLE else INVISIBLE
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width * value / 100f, height.toFloat(), paint)
    }
}
