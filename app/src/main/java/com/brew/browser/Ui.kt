package com.brew.browser

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable

object Ui {
    val INK = 0xFF160829.toInt()
    val CARD = 0xFF27134A.toInt()
    val ACTIVE = 0xFF3D2270.toInt()
    val LINE = 0xFF4A2A85.toInt()
    val PILL = 0xFF9D5CFF.toInt()
    val VIOLET = 0xFF7C3AED.toInt()
    val MAGENTA = 0xFFD65CFF.toInt()
    val AMBER = 0xFFFFC857.toInt()
    val LAV = 0xFFCDB4FF.toInt()
    val TEXT = 0xFFF6F0FF.toInt()
    val MUTED = 0xFFB7A3DD.toInt()

    var regular: Typeface = Typeface.DEFAULT
    var medium: Typeface = Typeface.DEFAULT
    var bold: Typeface = Typeface.DEFAULT_BOLD

    fun init(context: Context) {
        medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    fun round(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
        if (stroke > 0) setStroke(stroke, strokeColor)
    }

    fun sheet(color: Int, radius: Float, line: Int, width: Int) = round(color, 0f, width, line).apply {
        cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
    }
}
