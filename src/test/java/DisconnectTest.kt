package app.dnsnobeti

import org.junit.Assert.*
import org.junit.Test

class DisconnectTest {
    @Test
    fun pauseWithoutDeadline() {
        val hold = keepDisconnected(false, "TAIL", Route.TAIL, "disconnect")
        assertTrue(hold)
        assertTrue(keepDisconnected(hold, "TAIL", Route.TAIL, ""))
        assertTrue(keepDisconnected(hold, "TAIL", Route.PRIVATE, ""))
        assertEquals(0L, deadline(Route.PRIVATE, !hold, 12345, 400000))
    }

    @Test
    fun timerDoesNotComeBack() {
        for (route in listOf(Route.PRIVATE, Route.HOME, Route.OFFLINE, Route.OTHER)) {
            for (command in listOf("", "reset", "later", "now", "connect")) {
                assertTrue(keepDisconnected(true, null, route, command))
            }
        }
        assertTrue(keepDisconnected(false, "PRIVATE", Route.PRIVATE, "disconnect"))
        assertFalse(keepDisconnected(false, "OTHER", Route.OTHER, "disconnect"))
    }

    @Test
    fun ordinaryBreaksResumeAfterManualConnection() {
        assertFalse(keepDisconnected(true, "PRIVATE", Route.TAIL, ""))
        assertFalse(keepDisconnected(true, "HOME", Route.TAIL, ""))
        assertFalse(keepDisconnected(true, "TAIL", Route.TAIL, "break"))
        assertFalse(keepDisconnected(false, "TAIL", Route.PRIVATE, ""))
        assertEquals(300001L, deadline(Route.PRIVATE, true, 0, 1))
    }

    @Test
    fun manualPauseHasItsOwnLogLabel() {
        val held = Entry(1000, Kind.VPN, "Stay disconnected")
        assertEquals(held, highlight(listOf(Entry(1500, Kind.TIMER, "Timer stopped"), held)))
    }
}
