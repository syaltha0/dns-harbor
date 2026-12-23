package app.dnsnobeti

import android.content.Context
import android.graphics.*
import android.view.View

class Glyph
@JvmOverloads
constructor(
    context: Context,
    attrs: android.util.AttributeSet? = null,
    private val kind: String = "network",
    color: Int = Color.BLACK,
) : View(context, attrs) {
    constructor(context: Context, kind: String, color: Int) : this(context, null, kind, color)

    private val p =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeWidth = 1.7f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

    override fun onDraw(c: Canvas) {
        val scale = resources.displayMetrics.density
        c.translate(width / 2f, height / 2f)
        c.scale(scale, scale)
        fun line(a: Int, b: Int, d: Int, e: Int) =
            c.drawLine(a.toFloat(), b.toFloat(), d.toFloat(), e.toFloat(), p)
        when (kind) {
            "close" -> {
                line(-5, -5, 5, 5)
                line(-5, 5, 5, -5)
            }
            "search" -> {
                c.drawCircle(-2f, -2f, 6f, p)
                line(3, 3, 9, 9)
            }
            "export" -> {
                line(0, -9, 0, 4)
                line(-5, 0, 0, 5)
                line(0, 5, 5, 0)
                line(-9, 5, -9, 9)
                line(-9, 9, 9, 9)
                line(9, 9, 9, 5)
            }
            "refresh" -> {
                c.drawArc(-8f, -8f, 8f, 8f, -35f, 285f, false, p)
                line(2, -4, 7, -5)
                line(7, -5, 6, -10)
            }
            "trash" -> {
                line(-9, -6, 9, -6)
                line(-3, -9, 3, -9)
                line(-7, -6, -6, 9)
                line(7, -6, 6, 9)
                line(-6, 9, 6, 9)
                line(-2, -2, -2, 5)
                line(2, -2, 2, 5)
            }
            "home" -> {
                line(-10, -1, 0, -10)
                line(0, -10, 10, -1)
                line(-8, -2, -8, 8)
                line(8, -2, 8, 8)
                line(-8, 8, -2, 8)
                line(-2, 8, -2, 2)
                line(-2, 2, 2, 2)
                line(2, 2, 2, 8)
                line(2, 8, 8, 8)
            }
            "log" -> {
                c.drawRoundRect(-8f, -10f, 8f, 10f, 2f, 2f, p)
                line(-4, -5, 4, -5)
                line(-4, 0, 4, 0)
                line(-4, 5, 1, 5)
            }
            "clock" -> {
                c.drawCircle(0f, 0f, 9f, p)
                line(0, -5, 0, 0)
                line(0, 0, 4, 2)
            }
            "swap" -> {
                line(-9, -4, 8, -4)
                line(4, -8, 8, -4)
                line(4, 0, 8, -4)
                line(9, 4, -8, 4)
                line(-4, 0, -8, 4)
                line(-4, 8, -8, 4)
            }
            "network" -> {
                line(-10, 0, -6, 0)
                line(-6, 0, -3, -7)
                line(-3, -7, 1, 7)
                line(1, 7, 5, -3)
                line(5, -3, 7, 0)
                line(7, 0, 10, 0)
            }
            "check" -> {
                c.drawCircle(0f, 0f, 9f, p)
                line(-4, 0, -1, 3)
                line(-1, 3, 4, -3)
            }
            "alert" -> {
                c.drawCircle(0f, 0f, 9f, p)
                line(0, -5, 0, 1)
                c.drawPoint(0f, 4.6f, p)
            }
            "info" -> {
                c.drawCircle(0f, 0f, 9f, p)
                line(0, -1, 0, 4)
                c.drawPoint(0f, -4.6f, p)
            }
            "code" -> {
                line(-5, -6, -10, 0)
                line(-10, 0, -5, 6)
                line(5, -6, 10, 0)
                line(10, 0, 5, 6)
                line(2, -8, -2, 8)
            }
            "back" -> {
                line(8, 0, -8, 0)
                line(-8, 0, -1, 7)
                line(-8, 0, -1, -7)
            }
            "right" -> {
                line(-2, -5, 3, 0)
                line(3, 0, -2, 5)
            }
            "settings" -> {
                c.drawCircle(0f, 0f, 3.2f, p)
                for (i in 0..7) {
                    line(-2, -8, -1, -10)
                    line(-1, -10, 1, -10)
                    line(1, -10, 2, -8)
                    c.drawArc(-8f, -8f, 8f, 8f, -76f, 17f, false, p)
                    c.rotate(45f)
                }
            }
            else -> {
                line(-9, -4, -6, -4)
                line(0, -4, 9, -4)
                c.drawCircle(-3f, -4f, 3f, p)
                line(-9, 4, 0, 4)
                line(6, 4, 9, 4)
                c.drawCircle(3f, 4f, 3f, p)
            }
        }
    }
}
