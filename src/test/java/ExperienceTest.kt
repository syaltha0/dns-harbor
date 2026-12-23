package app.dnsnobeti

import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class ExperienceTest {
    @Test
    fun singleBurst() {
        val sample =
            listOf(
                Entry(3010, Kind.NETWORK, "VPN"),
                Entry(3005, Kind.VPN, "Break requested · 5 min"),
                Entry(2990, Kind.APP, "Command · break"),
                Entry(2980, Kind.APP, "Process start"),
            )
        val groups = eventGroups(sample, 0)
        assertEquals(2, groups.size)
        assertEquals(Kind.VPN, highlight(groups.first()).kind)
        assertEquals(sample, groups.flatten())
        assertEquals(4, eventGroups(sample, 1).size)
    }

    @Test
    fun logBoundaries() {
        val sample =
            listOf(
                Entry(20000, Kind.DNS, "ok"),
                Entry(14000, Kind.DNS, "ok"),
                Entry(13000, Kind.ERROR, "error"),
                Entry(12900, Kind.NETWORK, "VPN"),
            )
        assertEquals(4, eventGroups(sample, 0).size)
        assertEquals(1, eventGroups(sample, 2).size)
        assertTrue(eventGroups(emptyList(), 0).isEmpty())
    }

    @Test
    fun counters() {
        val window = RateWindow(2)
        assertNull(window.record(0, 0, 0))
        assertEquals(Rates(50, 20), window.record(2000, 100, 40))
        assertEquals(Rates(50, 20), window.record(2100, 100, 40))
        window.record(3000, 300, 80)
        window.record(4000, 400, 90)
        assertEquals(2, window.samples.size)
        assertNull(window.record(5000, 0, 0))
        assertTrue(window.samples.isEmpty())
        assertNull(window.record(6000, -1, -1))
        assertNull(window.record(7000, 40, 60))
        assertNull(window.record(12000, 200, 300))
    }

    @Test
    fun formatting() {
        assertEquals("1.0 MB/s", formatRate(1000000, false, Locale.US))
        assertEquals("8.0 Mbit/s", formatRate(1000000, true, Locale.US))
        assertEquals("1,5 kB/s", formatRate(1500, false, Locale.forLanguageTag("tr")))
        assertEquals(5, quickDurations(0)[1])
        assertTrue((0..2).flatMap(::quickDurations).all { it in 1..120 })
    }

    @Test
    fun smoothCurveStaysBetweenSamples() {
        val curve = RateCurve(floatArrayOf(0f, 1f, 2f, 3f), floatArrayOf(0f, 0f, 100f, 100f))
        for (i in 0..300) assertTrue(curve.at(i / 100f) in -.01f..100.01f)
        assertEquals(0f, curve.at(.5f), .001f)
        assertEquals(100f, curve.at(9f), .001f)
        assertEquals(50f, curve.at(1.5f), .001f)
    }

    @Test
    fun reusedCurveMatchesNewOne() {
        val curve = RateCurve(FloatArray(6), FloatArray(6))
        val x = floatArrayOf(0f, 1f, 2f, 3f)
        for (y in listOf(floatArrayOf(5f, 90f, 10f, 40f), floatArrayOf(1f, 2f, 9f, 9f))) {
            x.copyInto(curve.x)
            y.copyInto(curve.y)
            curve.update(4)
            val fresh = RateCurve(x, y)
            for (i in 0..40) assertEquals(fresh.at(i / 10f), curve.at(i / 10f), .0001f)
        }
    }

    @Test
    fun statusSurvivesLanguageChanges() {
        assertEquals(Status.PRIVATE, Status.of("PRIVATE"))
        // Versions before 0.9.5 stored the translated text.
        assertNull(Status.of("Private DNS active"))
        assertNull(Status.of(null))
        assertEquals(Status.entries.size, Status.entries.map { it.log }.distinct().size)
        assertTrue(Status.entries.none { it.good && it.failed })
    }

    @Test
    fun chartScaleUsesRoundSteps() {
        assertEquals(1000L, rateCeiling(0))
        assertEquals(2000L, rateCeiling(1001))
        assertEquals(5_000_000L, rateCeiling(2_400_000))
    }

    @Test
    fun sceneLoops() {
        assertEquals(.25f, loop(25.0, 100.0), .0001f)
        assertEquals(.05f, loop(980.0, 100.0, .25), .0001f)
        assertTrue(loop(-1.0, 100.0) in 0f..1f)
    }

    @Test
    fun tracedCurveKeepsPeaks() {
        val curve = RateCurve(floatArrayOf(0f, 1f, 2f), floatArrayOf(0f, 90f, 10f))
        val points = mutableListOf<Pair<Float, Float>>()
        curve.trace(
            9f,
            { x, y -> points.add(x to y) },
            { _, _, x2, y2, x, y ->
                // A flat handle before the peak keeps its top round and at the sampled height.
                if (x == 1f) assertEquals(90f, y2, .001f)
                assertTrue(x2 < x)
                points.add(x to y)
            },
        )
        assertEquals(listOf(0f to 0f, 1f to 90f, 2f to 10f), points)
        points.clear()
        curve.trace(1.4f, { _, _ -> }, { _, _, _, _, x, y -> points.add(x to y) })
        assertEquals(1.4f, points.last().first, .001f)
        assertEquals(curve.at(1.4f), points.last().second, .01f)
    }
}
