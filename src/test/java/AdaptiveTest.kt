package app.dnsnobeti

import org.junit.Assert.*
import org.junit.Test

class AdaptiveTest {
    @Test
    fun commonWindows() {
        assertFalse(Shape(360, 640).pane)
        assertFalse(Shape(411, 914).slimDock)
        assertFalse(Shape(673, 841).pane)
        assertTrue(Shape(800, 1280).pane)
        assertTrue(Shape(914, 411).pane)
        assertTrue(Shape(640, 360).let { it.slimDock && !it.pane && it.tabs == 4 })
        assertEquals(3, Shape(1280, 800).tabs)
    }

    @Test
    fun everyWindowLeavesRoom() {
        for (width in 240..2600 step 7) for (height in 240..2000 step 40) {
            val s = Shape(width, height)
            if (s.pane) assertTrue("$s", width - s.side >= 390)
            assertTrue("$s", s.home in 200..Shape.READABLE)
            assertTrue("$s", s.scene(132) in 132..480)
            // The lighthouse and the sun need this ratio to stay in view.
            if (s.scene(132) > 132) assertTrue("$s", s.scene(132) * 10 <= s.home * 6)
        }
    }

    @Test
    fun buttonsWrap() {
        assertEquals(4, cellsPerRow(4, 300, 6, 60))
        assertEquals(2, cellsPerRow(4, 300, 6, 90))
        assertEquals(1, cellsPerRow(4, 300, 6, 200))
        assertEquals(1, cellsPerRow(1, 10, 6, 200))
        assertEquals(1, cellsPerRow(3, 10, 6, 200))
    }
}
