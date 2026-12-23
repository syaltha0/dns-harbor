package app.dnsnobeti

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.util.AttributeSet
import android.view.Choreographer
import android.view.View
import android.view.ViewOutlineProvider
import kotlin.math.*

private const val SCENE_W = 360f
private const val SCENE_H = 142f
private const val HORIZON = 94f

/** Phase in 0..1 for a loop of [period] seconds. Every motion wraps while it is out of sight. */
internal fun loop(seconds: Double, period: Double, offset: Double = 0.0): Float {
    val phase = (seconds / period + offset) % 1.0
    return (if (phase < 0) phase + 1 else phase).toFloat()
}

/** Small landscape, drawn locally. The lantern is lit while the connection is protected. */
class Harbor @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    View(context, attrs), Choreographer.FrameCallback {
    var night = false
    var movement = true
    var linked = true
        set(value) {
            if (field != value) {
                field = value
                if (!running) lamp = if (value) 1f else 0f
                invalidate()
            }
        }

    private class Tree(val x: Float, val y: Float, val h: Float)

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val matrix = Matrix()
    private val seen = Rect()
    private var running = false
    private var lamp = 1f
    private var last = 0L

    /** The clock is shared by every instance, so the scene continues when a page is rebuilt. */
    private var s = SystemClock.uptimeMillis() / 1000.0

    private val pine =
        shape(
            "0 -1 -.17 -.55 -.09 -.58 -.22 -.3 -.14 -.32 -.26 0 .26 0 .14 -.32 .22 -.3 .09 -.58 .17 -.55"
        )
    private val farHills =
        ridge("0 58 37 70 59 60 105 82 143 70 159 73 178 65 200 76 242 63 290 72 360 70", 120f)
    private val nearHills =
        ridge("0 62 28 72 58 79 90 94 142 82 185 95 239 78 284 79 325 62 360 45", 122f)
    private val headland =
        shape("198 109 229 99 256 92 278 89 315 78 340 80 360 69 360 131 272 114")
    private val leftBank = ridge("0 73 29 85 76 111 127 121 172 142", 142f)
    private val rightBank = shape("229 142 284 120 325 115 360 96 360 142")
    private val tower = shape("-7 -48 7 -48 13 1 -13 1")
    private val band = shape("-9.3 -32 8.7 -37 10.2 -26 -10.5 -21")
    private val roof = shape("-10 -62 0 -71 10 -62")
    private val beam = shape("0 -2.4 1 -13 1 13 0 2.4")
    private val hull = shape("-9 0 9 0 6 3.6 -6.5 3.6")
    private val mainsail = shape("-.6 -15 -.6 -1.2 -7.5 -1.2")
    private val jib = shape(".8 -13 .8 -1.2 6.8 -1.2")
    private val moon =
        Path().apply {
            addCircle(100f, 60f, 26f, Path.Direction.CW)
            op(Path().apply { addCircle(88f, 51f, 23f, Path.Direction.CW) }, Path.Op.DIFFERENCE)
        }
    private val cloud =
        Path().apply {
            addRoundRect(0f, 5f, 46f, 11f, 3f, 3f, Path.Direction.CW)
            addRoundRect(9f, 1.5f, 33f, 9f, 3.7f, 3.7f, Path.Direction.CW)
        }
    private val bird = Path()

    private val farTrees = List(16) { Tree(294f + it * 5, 94f - it * 1.2f, 12f + (it * 7 % 22)) }
    private val leftTrees = List(14) { Tree(it * 5f, 93f + it * 1.8f, 14f + (it * 13 % 32)) }
    private val rightTrees = List(10) { Tree(319f + it * 5, 121f - it * 2, 16f + (it * 7 % 27)) }

    private val daySky = vertical(0f, HORIZON, 0xfff0d2a4, 0xfffbeccb)
    private val nightSky = vertical(0f, HORIZON, 0xff14243a, 0xff35506a)
    private val daySea = vertical(HORIZON, SCENE_H, 0xffb4d0be, 0xff7fb0a3)
    private val nightSea = vertical(HORIZON, SCENE_H, 0xff44697c, 0xff1f4152)
    private val sunHalo = halo(0xffffc98a)
    private val moonHalo = halo(0xffbfd2ea)
    private val lampHalo = halo(0xffffdf8f)
    private val ray =
        LinearGradient(
            0f,
            0f,
            1f,
            0f,
            intArrayOf(0xf2fffbe0.toInt(), 0x90fff6d0.toInt(), 0x00fff6d0),
            floatArrayOf(0f, .4f, 1f),
            Shader.TileMode.CLAMP,
        )

    init {
        val radius = 18 * resources.displayMetrics.density
        outlineProvider =
            object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) =
                    o.setRoundRect(0, 0, v.width, v.height, radius)
            }
        clipToOutline = true
    }

    private fun shape(points: String) =
        Path().apply {
            val xy = points.split(' ').map { it.toFloat() }
            moveTo(xy[0], xy[1])
            for (i in 2 until xy.size step 2) lineTo(xy[i], xy[i + 1])
            close()
        }

    /** Rounds the ridge line and closes it at [base]. */
    private fun ridge(points: String, base: Float) =
        Path().apply {
            val xy = points.split(' ').map { it.toFloat() }
            moveTo(xy[0], xy[1])
            for (i in 2 until xy.size - 2 step 2) quadTo(
                xy[i],
                xy[i + 1],
                (xy[i] + xy[i + 2]) / 2,
                (xy[i + 1] + xy[i + 3]) / 2,
            )
            lineTo(xy[xy.size - 2], xy[xy.size - 1])
            lineTo(xy[xy.size - 2], base)
            lineTo(xy[0], base)
            close()
        }

    private fun vertical(top: Float, bottom: Float, a: Long, b: Long) =
        LinearGradient(0f, top, 0f, bottom, a.toInt(), b.toInt(), Shader.TileMode.CLAMP)

    private fun halo(color: Long) =
        RadialGradient(
            0f,
            0f,
            1f,
            intArrayOf(color.toInt(), color.toInt() and 0xffffff),
            null,
            Shader.TileMode.CLAMP,
        )

    override fun onVisibilityAggregated(visible: Boolean) {
        super.onVisibilityAggregated(visible)
        val run = visible && movement && ValueAnimator.areAnimatorsEnabled()
        if (run == running) return
        running = run
        last = 0L
        Choreographer.getInstance().removeFrameCallback(this)
        if (run) Choreographer.getInstance().postFrameCallback(this)
        else lamp = if (linked) 1f else 0f
    }

    override fun onDetachedFromWindow() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
        super.onDetachedFromWindow()
    }

    override fun doFrame(nanos: Long) {
        if (!running) return
        if (!getLocalVisibleRect(seen)) {
            Choreographer.getInstance().postFrameCallbackDelayed(this, 250)
            return
        }
        Choreographer.getInstance().postFrameCallback(this)
        val now = SystemClock.uptimeMillis()
        // The scene moves slowly. Sixty frames are enough on faster displays.
        if (now - last < 14) return
        val dt = if (last == 0L) 16L else (now - last).coerceAtMost(100)
        last = now
        s = now / 1000.0
        val goal = if (linked) 1f else 0f
        lamp += (goal - lamp) * (1 - exp(-dt / 260f))
        invalidate()
    }

    private fun wave(period: Double, offset: Double = 0.0) =
        sin(2 * PI * (s / period + offset)).toFloat()

    private fun ink(day: Long, dusk: Long, alpha: Float = 1f) {
        p.shader = null
        p.color = (if (night) dusk else day).toInt()
        p.alpha = (255 * alpha.coerceIn(0f, 1f)).toInt()
    }

    private fun shine(c: Canvas, shader: Shader, x: Float, y: Float, r: Float, alpha: Float) {
        matrix.setScale(r, r)
        matrix.postTranslate(x, y)
        shader.setLocalMatrix(matrix)
        glow.shader = shader
        glow.alpha = (255 * alpha.coerceIn(0f, 1f)).toInt()
        c.drawCircle(x, y, r, glow)
    }

    private fun trees(c: Canvas, list: List<Tree>, sway: Float) {
        for ((i, tree) in list.withIndex()) {
            c.save()
            c.translate(tree.x, tree.y)
            c.scale(tree.h, tree.h)
            c.skew(sway * (wave(5.2, i * .07) + .4f * wave(2.3, i * .19)), 0f)
            c.drawPath(pine, p)
            c.restore()
        }
    }

    override fun onDraw(c: Canvas) {
        // Cover the view without stretching, so the sun stays round at every size.
        val scale = max(width / SCENE_W, height / SCENE_H)
        c.scale(scale, scale)
        c.translate(-(SCENE_W - width / scale) * .5f, -(SCENE_H - height / scale) * .45f)
        sky(c)
        ink(0xffc3c4ad, 0xff435b75)
        c.drawPath(farHills, p)
        ink(0xff83a698, 0xff304c5d)
        c.drawPath(nearHills, p)
        water(c)
        boat(c)
        ink(0xff3a665a, 0xff1f3b45)
        c.drawPath(headland, p)
        trees(c, farTrees, .035f)
        lighthouse(c)
        ink(0xff153f39, 0xff0f232d)
        c.drawPath(leftBank, p)
        trees(c, leftTrees, .05f)
        c.drawPath(rightBank, p)
        trees(c, rightTrees, .05f)
        birds(c)
    }

    private fun sky(c: Canvas) {
        p.alpha = 255
        p.shader = if (night) nightSky else daySky
        c.drawRect(0f, 0f, SCENE_W, HORIZON + 30, p)
        if (night)
            for (i in 0..25) {
                val x = (i * 83 % 353).toFloat() + 3
                val y = (i * 47 % 58).toFloat() + 3
                ink(0xffffffff, 0xffe8f0ff, .45f + .4f * wave(2.6 + i % 5 * .7, i * .31))
                c.drawCircle(x, y, .45f + i % 3 * .22f, p)
            }
        val pulse = wave(7.0)
        if (night) {
            shine(c, moonHalo, 100f, 60f, 58f + pulse * 2, .3f)
            ink(0xffffe9b8, 0xffffe9b8)
            c.drawPath(moon, p)
        } else {
            shine(c, sunHalo, 100f, 60f, 62f + pulse * 3, .75f)
            ink(0xffea9258, 0xffea9258)
            c.drawCircle(100f, 60f, 29f, p)
        }
        for (i in 0..4) {
            val size = .62f + i % 3 * .22f
            val width = 46 * size
            // Start and end outside the scene.
            val x = -width + (SCENE_W + width) * loop(s, 95.0 + i * 23, i * .37)
            c.save()
            c.translate(x, 6f + i * 31 % 38)
            c.scale(size, size)
            ink(0xfffff8e6, 0xff8ba0b8, if (night) .3f else .72f)
            c.drawPath(cloud, p)
            c.restore()
        }
    }

    private fun water(c: Canvas) {
        p.alpha = 255
        p.shader = if (night) nightSea else daySea
        c.drawRect(0f, HORIZON, SCENE_W, SCENE_H, p)
        // Long swells drift at different speeds and fade at both ends of their path.
        for (i in 0..19) {
            val depth = (i * 7 % 20) / 19f
            val y = 97f + depth * 42
            val length = 7f + depth * 13 + i * 5 % 7
            val phase = loop(s, 46.0 - depth * 18, i * .137)
            val x = phase * (SCENE_W + 40) - 30
            ink(0xff4f8677, 0xff9cc3d2, (.16f + .2f * depth) * sin(PI * phase).toFloat())
            c.drawRoundRect(x, y, x + length, y + .7f + depth * .7f, 1f, 1f, p)
        }
        // The reflection breaks into strips that widen toward the viewer.
        for (i in 0..15) {
            val depth = i / 15f
            val y = 95.5f + 2.7f * i
            val sway = wave(3.4, i * .21) * (1f + depth * 3)
            val half =
                (13f + 7 * sin(i * 1.9f)) * (1 - depth * .35f) * (1 + .22f * wave(2.7, i * .37))
            ink(0xffffdf9c, 0xffdfe9f2, (.85f - depth * .55f) * (.8f + .2f * wave(1.9, i * .29)))
            c.drawRoundRect(
                100 + sway - half,
                y,
                100 + sway + half,
                y + 1.1f + depth * .5f,
                1f,
                1f,
                p,
            )
        }
    }

    private fun boat(c: Canvas) {
        // The headland and the left bank hide both ends of the route.
        val x = 292f - 330f * loop(s, 140.0, .35)
        val y = 105f + .5f * wave(3.1)
        c.save()
        c.translate(x, y)
        ink(0xffffffff, 0xffc8dbe6, .3f)
        c.drawRoundRect(-8f, 4.6f, 8f + wave(2.2), 5.5f, 1f, 1f, p)
        c.rotate(1.7f * wave(4.3))
        ink(0xff8d4a35, 0xff5b3a38)
        c.drawPath(hull, p)
        ink(0xfffff7e4, 0xffb9c6d0)
        c.drawPath(mainsail, p)
        ink(0xfff3cf9e, 0xff94a7b6)
        c.drawPath(jib, p)
        c.restore()
    }

    private fun lighthouse(c: Canvas) {
        c.save()
        c.translate(263f, 95f)
        // One turn of the lantern. The beam shortens as it swings past the viewer.
        val turn = 2 * PI * loop(s, 11.0, .5)
        val reach = cos(turn).toFloat()
        val facing = max(0f, sin(turn).toFloat())
        if (lamp > .01f) {
            c.save()
            c.translate(0f, -56f)
            c.scale(-178f * reach, 1.15f)
            glow.shader = ray
            glow.alpha = (lamp * (if (night) 225 else 255) * abs(reach).pow(.6f)).toInt()
            c.drawPath(beam, glow)
            c.restore()
        }
        ink(0xfffff6de, 0xffe2d2ae)
        c.drawPath(tower, p)
        ink(0xffd26844, 0xffb0553d)
        c.drawPath(band, p)
        ink(0xff153f39, 0xff0f232d)
        c.drawRoundRect(-11f, -50f, 11f, -46.4f, .8f, .8f, p)
        c.drawRect(-7f, -63f, 7f, -49f, p)
        c.drawRoundRect(-2.4f, -10f, 2.4f, 1f, 2.4f, 2.4f, p)
        c.drawRoundRect(-1f, -42f, 1f, -38f, .8f, .8f, p)
        c.drawPath(roof, p)
        c.drawCircle(0f, -71f, 1.3f, p)
        ink(0xff557069, 0xff34505c)
        c.drawRoundRect(-5f, -60f, 5f, -52f, 1f, 1f, p)
        if (lamp > .01f) {
            ink(0xffffd473, 0xffffdf94, lamp)
            c.drawRoundRect(-5f, -60f, 5f, -52f, 1f, 1f, p)
            shine(c, lampHalo, 0f, -56f, 15f + 9 * facing, lamp * (.5f + .45f * facing))
        }
        c.restore()
    }

    private fun birds(c: Canvas) {
        ink(0xff2c514a, 0xffb8c9d6, if (night) .5f else .9f)
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = 1.1f
        val trip = loop(s, 64.0, .2)
        for (i in 0..2) {
            val x = -40f + 440 * trip + i * 13
            val y = 33f - 13 * sin(PI * trip).toFloat() + i * 23 % 13 + 1.6f * wave(5.0, i * .3)
            // Flap in short bursts and glide between them.
            val burst = (wave(6.5, i * .11) * 1.8f).coerceIn(0f, 1f)
            val lift = -1.6f + burst * 2.9f * wave(.62, i * .27)
            bird.rewind()
            bird.moveTo(x - 5, y + lift)
            bird.quadTo(x - 2.2f, y - 1.6f + lift * .3f, x, y)
            bird.quadTo(x + 2.2f, y - 1.6f + lift * .3f, x + 5, y + lift)
            c.drawPath(bird, p)
        }
        p.style = Paint.Style.FILL
    }
}
