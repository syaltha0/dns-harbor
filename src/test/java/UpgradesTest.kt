package app.dnsnobeti

import org.junit.Assert.*
import org.junit.Test

class UpgradesTest {
    @Test
    fun upgradesAreExplicit() {
        assertEquals(listOf(EVENT_KIND_INDEX), eventMigrations(1, 2))
        assertTrue(eventMigrations(EVENT_SCHEMA, EVENT_SCHEMA).isEmpty())
        assertTrue(runCatching { eventMigrations(2, 1) }.isFailure)
        assertTrue(runCatching { eventMigrations(1, EVENT_SCHEMA + 1) }.isFailure)
    }
}
