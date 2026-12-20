package io.github.xefise.golsp.coverage.model

import org.junit.Assert.assertEquals
import org.junit.Test

class GoLineStatusTest {
    @Test
    fun `a line that never ran is not covered`() {
        assertEquals(GoLineStatus.NONE, GoLineStatus.of(hits = 0, partial = false))
    }

    @Test
    fun `a line that ran once is fully covered`() {
        assertEquals(GoLineStatus.FULL, GoLineStatus.of(hits = 1, partial = false))
    }

    @Test
    fun `a line with a saturated counter is fully covered`() {
        assertEquals(GoLineStatus.FULL, GoLineStatus.of(hits = Int.MAX_VALUE, partial = false))
    }

    @Test
    fun `a line shared by a run and a never-run block is partial despite its hits`() {
        assertEquals(GoLineStatus.PARTIAL, GoLineStatus.of(hits = 3, partial = true))
    }
}
