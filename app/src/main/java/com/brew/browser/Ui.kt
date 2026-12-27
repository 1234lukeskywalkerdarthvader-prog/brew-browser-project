package com.brew.browser

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View

object Ui {
    const val INK = 0xFF160829.toInt()
    const val CARD = 0xFF27134A.toInt()
    const val LINE = 0xFF47297F.toInt()
    const val VIOLET = 0xFF7C3AED.toInt()
    const val LAV = 0xFFCDB4FF.toInt()
    const val MUTED = 0xFFB7A3DD.toInt()
    const val TEXT = 0xFFF6F0FF.toInt()
    const val MAGENTA = 0xFFD65CFF.toInt()
    const val PILL = 0xFF9D5CFF.toInt()
    const val ACTIVE = 0xFF3A1F6B.toInt()
    const val AMBER = 0xFFFFC857.toInt()

    var regular: Typeface = Typeface.DEFAULT
    var medium: Typeface = Typeface.DEFAULT
    var bold: Typeface = Typeface.DEFAULT_BOLD

    fun init(ctx: Context) {
        try {
            regular = Typeface.createFromAsset(ctx.assets, "fonts/bricolage-regular.ttf")
            medium = Typeface.createFromAsset(ctx.assets, "fonts/bricolage-medium.ttf")
            bold = Typeface.createFromAsset(ctx.assets, "fonts/bricolage-bold.ttf")
        } catch (e: Exception) {
            // keep the system fonts
        }
    }

    fun round(color: Int, radius: Float, strokeWidth: Int = 0, strokeColor: Int = 0): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        d.cornerRadius = radius
        if (strokeWidth > 0) d.setStroke(strokeWidth, strokeColor)
        return d
    }

    /** A sheet with rounded top corners and a 1px line along the top edge. */
    fun sheet(color: Int, radius: Float, line: Int, lineWidth: Int): LayerDrawable {
        val radii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
        val outer = GradientDrawable()
        outer.setColor(line)
        outer.cornerRadii = radii
        val inner = GradientDrawable()
        inner.setColor(color)
        inner.cornerRadii = radii
        val layers = LayerDrawable(arrayOf(outer, inner))
        layers.setLayerInset(1, 0, lineWidth, 0, 0)
        return layers
    }
}

class ProgressLine(ctx: Context) : View(ctx) {
    private val paint = Paint().apply { color = Ui.MAGENTA }
    var value: Int = 0
        set(v) {
            field = v
            visibility = if (v in 1..99) VISIBLE else INVISIBLE
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width * value / 100f, height.toFloat(), paint)
    }
}
