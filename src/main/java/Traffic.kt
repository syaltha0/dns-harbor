package app.dnsnobeti

import java.util.Locale

/** Foreground-only rate calculation. Counter resets and gaps start a new series. */
data class Rates(val down: Long, val up: Long)

class RateWindow(val capacity: Int) {
    private var previous: Rates? = null
    private var timestamp = 0L
    val samples = ArrayDeque<Rates>()

    /** The end of each measured interval, parallel to [samples]. */
    val times = ArrayDeque<Long>()

    private fun reset() {
        samples.clear()
        times.clear()
    }

    fun record(now: Long, rx: Long, tx: Long): Rates? {
        val last = previous
        val dt = now - timestamp
        if (rx < 0 || tx < 0) {
            previous = null
            reset()
            return null
        }
        if (last != null && dt in 0..899) return samples.lastOrNull()
        previous = Rates(rx, tx)
        timestamp = now
        if (last == null || dt !in 900..4000 || rx < last.down || tx < last.up) {
            reset()
            return null
        }
        val value = Rates((rx - last.down) * 1000 / dt, (tx - last.up) * 1000 / dt)
        if (samples.size >= capacity) {
            samples.removeFirst()
            times.removeFirst()
        }
        samples.addLast(value)
        times.addLast(now)
        return value
    }
}

/**
 * A smooth curve through the samples that never dips below or rises above its neighbours, so it
 * does not invent traffic peaks (Fritsch–Carlson).
 */
class RateCurve(private val x: FloatArray, private val y: FloatArray) {
    private val slope = FloatArray(x.size)

    init {
        val n = x.size
        if (n > 1) {
            val d = FloatArray(n - 1) { (y[it + 1] - y[it]) / (x[it + 1] - x[it]) }
            slope[0] = d[0]
            slope[n - 1] = d[n - 2]
            for (i in 1 until n - 1) slope[i] =
                if (d[i - 1] * d[i] <= 0) 0f else 2 * d[i - 1] * d[i] / (d[i - 1] + d[i])
        }
    }

    /** Emits the exact cubic segments, so peaks keep their shape while the chart scrolls. */
    fun trace(
        limit: Float,
        move: (Float, Float) -> Unit,
        cubic: (Float, Float, Float, Float, Float, Float) -> Unit,
    ) {
        move(x[0], y[0])
        for (i in 0 until x.size - 1) {
            if (x[i] >= limit) return
            val step = x[i + 1] - x[i]
            val a = y[i] + slope[i] * step / 3
            val b = y[i + 1] - slope[i + 1] * step / 3
            // Split the segment that crosses the limit (de Casteljau). x is linear in t.
            val t = ((limit - x[i]) / step).coerceAtMost(1f)
            fun mix(from: Float, to: Float) = from + (to - from) * t
            val ab = mix(a, b)
            val first = mix(y[i], a)
            val second = mix(first, ab)
            val end = mix(second, mix(ab, mix(b, y[i + 1])))
            val third = step * t / 3
            cubic(x[i] + third, first, x[i] + 2 * third, second, x[i] + 3 * third, end)
        }
    }

    fun at(value: Float): Float {
        val n = x.size
        if (value <= x[0]) return y[0]
        if (value >= x[n - 1]) return y[n - 1]
        val found = x.binarySearch(value)
        if (found >= 0) return y[found]
        val i = -found - 2
        val h = x[i + 1] - x[i]
        val t = (value - x[i]) / h
        val u = 1 - t
        return y[i] * (1 + 2 * t) * u * u +
            slope[i] * h * t * u * u +
            y[i + 1] * t * t * (3 - 2 * t) - slope[i + 1] * h * t * t * u
    }
}

/** The next 1, 2 or 5 step, so the scale stays still while the rate moves a little. */
fun rateCeiling(peak: Long): Long {
    var step = 1000L
    while (true) {
        for (factor in listOf(1, 2, 5)) if (step * factor >= peak) return step * factor
        if (step > Long.MAX_VALUE / 100) return peak
        step *= 10
    }
}

fun formatRate(bytes: Long, bits: Boolean, locale: Locale): String {
    val units =
        if (bits) listOf("bit/s", "kbit/s", "Mbit/s", "Gbit/s")
        else listOf("B/s", "kB/s", "MB/s", "GB/s")
    var value = bytes.toDouble() * if (bits) 8 else 1
    var index = 0
    while (value >= 1000 && index < units.lastIndex) {
        index++
        value /= 1000
    }
    return String.format(
        locale,
        if (index == 0 || value >= 100) "%.0f %s" else "%.1f %s",
        value,
        units[index],
    )
}
