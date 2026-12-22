package app.adzero.firewall

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class OpenFlowsTest {
    @Test fun tracksDistinctUidsOfOpenFlows() {
        val open = OpenFlows()
        open.opened(1, 10_100)
        open.opened(2, 10_100)
        open.opened(3, 10_200)
        assertArrayEquals(intArrayOf(10_100, 10_200), open.uids().sortedArray())
        assertEquals(3, open.size)

        open.closed(1)
        assertArrayEquals("one flow of 10_100 still open", intArrayOf(10_100, 10_200), open.uids().sortedArray())
        open.closed(2)
        assertArrayEquals(intArrayOf(10_200), open.uids())
    }

    @Test fun closingAnUnknownFlowIsHarmless() {
        val open = OpenFlows()
        open.closed(42) // refused flows also report closing, with no open entry
        assertEquals(0, open.size)
        assertArrayEquals(IntArray(0), open.uids())
    }
}
