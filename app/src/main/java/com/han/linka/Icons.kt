package com.han.linka

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Clean line icons drawn with Canvas — no emoji, no icon font, no assets. */
enum class Icon {
    CLIPBOARD, BOOKMARK, EDIT, EMOJI, SPARKLE, MIC, SPEAKER, CHEVRON_DOWN,
    GEAR, CLOSE, PIN, CHECK, BACKSPACE, SHIFT, GLOBE, ENTER, UNDO, REDO,
    KEYBOARD, PLAY, STOP, PLUS, MORE, SEARCH, LOCK, REFRESH, STICKER
}

class IconView(
    context: Context,
    private var icon: Icon,
    color: Int,
    /** Drawn icon size in dp, independent of the (larger) touch target. */
    private val iconSizeDp: Float = 22f
) : View(context) {

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }

    fun setIcon(icon: Icon, color: Int) {
        this.icon = icon
        stroke.color = color
        fill.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val density = resources.displayMetrics.density
        // Fixed drawn size (~22dp toolbar / 24dp function keys, Gboard-like),
        // never scaled up to fill a wide key — that made shift/backspace huge.
        val size = min(min(width, height).toFloat(), iconSizeDp * density)
        if (size <= 0f) return
        // Icons are designed on a 24x24 grid. Stroke width is in grid units:
        // the canvas transform already scales it, so it must NOT be multiplied
        // by scale again (that double-scaling turned every icon into a blob).
        val scale = size / 24f
        stroke.strokeWidth = 1.75f
        canvas.save()
        canvas.translate((width - 24f * scale) / 2f, (height - 24f * scale) / 2f)
        canvas.scale(scale, scale)
        drawIcon(canvas)
        canvas.restore()
    }

    private fun line(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float) =
        c.drawLine(x1, y1, x2, y2, stroke)

    private fun path(c: Canvas, close: Boolean = false, build: Path.() -> Unit) {
        val p = Path()
        p.build()
        if (close) p.close()
        c.drawPath(p, stroke)
    }

    private fun roundRect(c: Canvas, l: Float, t: Float, r: Float, b: Float, rad: Float) =
        c.drawRoundRect(RectF(l, t, r, b), rad, rad, stroke)

    private fun circle(c: Canvas, cx: Float, cy: Float, r: Float, filled: Boolean = false) =
        c.drawCircle(cx, cy, r, if (filled) fill else stroke)

    private fun drawIcon(c: Canvas) {
        when (icon) {
            Icon.CLIPBOARD -> {
                roundRect(c, 6.5f, 5f, 17.5f, 20.5f, 2f)
                roundRect(c, 9.5f, 2.8f, 14.5f, 6.8f, 1.4f)
                line(c, 9.5f, 11.5f, 14.5f, 11.5f)
                line(c, 9.5f, 15f, 14.5f, 15f)
                line(c, 9.5f, 18.5f, 12.5f, 18.5f)
            }
            Icon.BOOKMARK -> path(c, close = true) {
                moveTo(7f, 3.5f); lineTo(17f, 3.5f); lineTo(17f, 20.5f)
                lineTo(12f, 16.5f); lineTo(7f, 20.5f)
            }
            Icon.EDIT -> {
                path(c, close = true) {
                    moveTo(4.5f, 19.5f); lineTo(5.6f, 15.4f); lineTo(16.2f, 4.8f)
                    lineTo(19.2f, 7.8f); lineTo(8.6f, 18.4f)
                }
                line(c, 14.5f, 6.5f, 17.5f, 9.5f)
            }
            Icon.EMOJI -> {
                circle(c, 12f, 12f, 8.6f)
                circle(c, 9f, 10f, 1.05f, filled = true)
                circle(c, 15f, 10f, 1.05f, filled = true)
                path(c) {
                    moveTo(8.2f, 14.2f)
                    cubicTo(9.6f, 16.2f, 14.4f, 16.2f, 15.8f, 14.2f)
                }
            }
            Icon.SPARKLE -> {
                path(c, close = true) {
                    moveTo(10.5f, 3f)
                    cubicTo(11.2f, 7.6f, 12.9f, 9.3f, 17.5f, 10f)
                    cubicTo(12.9f, 10.7f, 11.2f, 12.4f, 10.5f, 17f)
                    cubicTo(9.8f, 12.4f, 8.1f, 10.7f, 3.5f, 10f)
                    cubicTo(8.1f, 9.3f, 9.8f, 7.6f, 10.5f, 3f)
                }
                path(c, close = true) {
                    moveTo(18.5f, 14.5f)
                    cubicTo(18.9f, 16.6f, 19.9f, 17.6f, 22f, 18f)
                    cubicTo(19.9f, 18.4f, 18.9f, 19.4f, 18.5f, 21.5f)
                    cubicTo(18.1f, 19.4f, 17.1f, 18.4f, 15f, 18f)
                    cubicTo(17.1f, 17.6f, 18.1f, 16.6f, 18.5f, 14.5f)
                }
            }
            Icon.MIC -> {
                roundRect(c, 9f, 2.8f, 15f, 13.5f, 3f)
                path(c) {
                    moveTo(5.8f, 11f)
                    cubicTo(5.8f, 15.4f, 8.6f, 17.8f, 12f, 17.8f)
                    cubicTo(15.4f, 17.8f, 18.2f, 15.4f, 18.2f, 11f)
                }
                line(c, 12f, 17.8f, 12f, 21f)
                line(c, 8.8f, 21f, 15.2f, 21f)
            }
            Icon.SPEAKER -> {
                path(c, close = true) {
                    moveTo(4f, 9.5f); lineTo(7.5f, 9.5f); lineTo(13f, 5f)
                    lineTo(13f, 19f); lineTo(7.5f, 14.5f); lineTo(4f, 14.5f)
                }
                path(c) {
                    moveTo(16f, 9.2f)
                    cubicTo(17.4f, 10.6f, 17.4f, 13.4f, 16f, 14.8f)
                }
                path(c) {
                    moveTo(18.4f, 6.8f)
                    cubicTo(21f, 9.4f, 21f, 14.6f, 18.4f, 17.2f)
                }
            }
            Icon.CHEVRON_DOWN -> path(c) {
                moveTo(5.5f, 9f); lineTo(12f, 15.5f); lineTo(18.5f, 9f)
            }
            Icon.GEAR -> {
                // Toothed gear outline: 8 teeth alternating outer/root radius.
                val teeth = 8
                val p = Path()
                for (i in 0 until teeth) {
                    val a = i * 360.0 / teeth
                    // tooth flank points (degrees offset, radius)
                    val pts = listOf(
                        -16.0 to 6.4f, -9.0 to 6.4f, -6.0 to 8.6f,
                        6.0 to 8.6f, 9.0 to 6.4f, 16.0 to 6.4f
                    )
                    for ((off, r) in pts) {
                        val rad = Math.toRadians(a + off - 90.0)
                        val x = 12f + r * cos(rad).toFloat()
                        val y = 12f + r * sin(rad).toFloat()
                        if (i == 0 && off == -16.0) p.moveTo(x, y) else p.lineTo(x, y)
                    }
                }
                p.close()
                c.drawPath(p, stroke)
                circle(c, 12f, 12f, 3f)
            }
            Icon.CLOSE -> {
                line(c, 6f, 6f, 18f, 18f)
                line(c, 18f, 6f, 6f, 18f)
            }
            Icon.PIN -> {
                path(c) {
                    moveTo(12f, 21f)
                    cubicTo(12f, 21f, 5.5f, 15.2f, 5.5f, 10.2f)
                    cubicTo(5.5f, 6.6f, 8.4f, 3.8f, 12f, 3.8f)
                    cubicTo(15.6f, 3.8f, 18.5f, 6.6f, 18.5f, 10.2f)
                    cubicTo(18.5f, 15.2f, 12f, 21f, 12f, 21f)
                }
                circle(c, 12f, 10.2f, 2.4f)
            }
            Icon.CHECK -> path(c) {
                moveTo(4.5f, 12.5f); lineTo(9.5f, 17.5f); lineTo(19.5f, 6.5f)
            }
            Icon.BACKSPACE -> {
                path(c, close = true) {
                    moveTo(8.5f, 5f); lineTo(19f, 5f)
                    cubicTo(20.1f, 5f, 21f, 5.9f, 21f, 7f)
                    lineTo(21f, 17f)
                    cubicTo(21f, 18.1f, 20.1f, 19f, 19f, 19f)
                    lineTo(8.5f, 19f); lineTo(3.5f, 12f)
                }
                line(c, 11.5f, 9.5f, 16.5f, 14.5f)
                line(c, 16.5f, 9.5f, 11.5f, 14.5f)
            }
            Icon.SHIFT -> path(c, close = true) {
                moveTo(12f, 3.8f); lineTo(19.5f, 11.3f); lineTo(15.2f, 11.3f)
                lineTo(15.2f, 20.2f); lineTo(8.8f, 20.2f); lineTo(8.8f, 11.3f)
                lineTo(4.5f, 11.3f)
            }
            Icon.GLOBE -> {
                circle(c, 12f, 12f, 8.6f)
                c.drawOval(RectF(8f, 3.4f, 16f, 20.6f), stroke)
                line(c, 3.6f, 12f, 20.4f, 12f)
            }
            Icon.ENTER -> {
                path(c) {
                    moveTo(20f, 4.5f); lineTo(20f, 13f)
                    cubicTo(20f, 15.2f, 18.2f, 17f, 16f, 17f)
                    lineTo(6.5f, 17f)
                }
                path(c) {
                    moveTo(10.5f, 12.5f); lineTo(6f, 17f); lineTo(10.5f, 21.5f)
                }
            }
            Icon.UNDO -> {
                path(c) {
                    moveTo(8.5f, 6f); lineTo(4.5f, 10f); lineTo(8.5f, 14f)
                }
                path(c) {
                    moveTo(5f, 10f); lineTo(14.5f, 10f)
                    cubicTo(17.8f, 10f, 20f, 12.2f, 20f, 15f)
                    cubicTo(20f, 17.8f, 17.8f, 20f, 14.5f, 20f)
                    lineTo(10f, 20f)
                }
            }
            Icon.REDO -> {
                path(c) {
                    moveTo(15.5f, 6f); lineTo(19.5f, 10f); lineTo(15.5f, 14f)
                }
                path(c) {
                    moveTo(19f, 10f); lineTo(9.5f, 10f)
                    cubicTo(6.2f, 10f, 4f, 12.2f, 4f, 15f)
                    cubicTo(4f, 17.8f, 6.2f, 20f, 9.5f, 20f)
                    lineTo(14f, 20f)
                }
            }
            Icon.KEYBOARD -> {
                roundRect(c, 2.8f, 6f, 21.2f, 18f, 2.4f)
                for (x in listOf(6f, 9.3f, 12.6f, 15.9f)) {
                    circle(c, x + 1.1f, 9.8f, 0.95f, filled = true)
                }
                line(c, 7.5f, 14.8f, 16.5f, 14.8f)
            }
            Icon.PLAY -> {
                val p = Path()
                p.moveTo(8f, 5f); p.lineTo(19f, 12f); p.lineTo(8f, 19f); p.close()
                c.drawPath(p, fill)
            }
            Icon.STOP -> c.drawRoundRect(RectF(6.5f, 6.5f, 17.5f, 17.5f), 2f, 2f, fill)
            Icon.PLUS -> {
                line(c, 12f, 5f, 12f, 19f)
                line(c, 5f, 12f, 19f, 12f)
            }
            Icon.SEARCH -> {
                circle(c, 10.5f, 10.5f, 6.2f)
                line(c, 15.2f, 15.2f, 20.5f, 20.5f)
            }
            Icon.LOCK -> {
                roundRect(c, 5.5f, 10.5f, 18.5f, 20.5f, 2.2f)
                path(c) {
                    moveTo(8.5f, 10.5f); lineTo(8.5f, 7.8f)
                    cubicTo(8.5f, 5.2f, 10.1f, 3.8f, 12f, 3.8f)
                    cubicTo(13.9f, 3.8f, 15.5f, 5.2f, 15.5f, 7.8f)
                    lineTo(15.5f, 10.5f)
                }
                circle(c, 12f, 15.2f, 1.5f, filled = true)
            }
            Icon.REFRESH -> {
                path(c) {
                    moveTo(19.5f, 12f)
                    cubicTo(19.5f, 16.1f, 16.1f, 19.5f, 12f, 19.5f)
                    cubicTo(7.9f, 19.5f, 4.5f, 16.1f, 4.5f, 12f)
                    cubicTo(4.5f, 7.9f, 7.9f, 4.5f, 12f, 4.5f)
                    cubicTo(14.6f, 4.5f, 16.8f, 5.9f, 18.2f, 8f)
                }
                path(c) {
                    moveTo(18.6f, 3.8f); lineTo(18.4f, 8.4f); lineTo(13.9f, 8.2f)
                }
            }
            Icon.STICKER -> {
                // Rounded square with a peeled bottom-right corner.
                path(c) {
                    moveTo(5f, 4f); lineTo(19f, 4f)
                    cubicTo(20.1f, 4f, 21f, 4.9f, 21f, 6f)
                    lineTo(21f, 13f); lineTo(14f, 20f); lineTo(5f, 20f)
                    cubicTo(3.9f, 20f, 3f, 19.1f, 3f, 18f)
                    lineTo(3f, 6f)
                    cubicTo(3f, 4.9f, 3.9f, 4f, 5f, 4f)
                }
                path(c) {
                    moveTo(21f, 13f); lineTo(14f, 13f)
                    cubicTo(14f, 16.9f, 14f, 20f, 14f, 20f)
                }
                circle(c, 9f, 9.5f, 1f, filled = true)
                circle(c, 15f, 9.5f, 1f, filled = true)
            }
            Icon.MORE -> {
                circle(c, 5f, 12f, 1.55f, filled = true)
                circle(c, 12f, 12f, 1.55f, filled = true)
                circle(c, 19f, 12f, 1.55f, filled = true)
            }
        }
    }
}
