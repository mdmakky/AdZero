package app.adzero.data

import app.adzero.engine.NetworkKind
import org.junit.Assert.assertEquals
import org.junit.Test

class UsageTest {
    private val records = listOf(
        UsageRecord(100, 10_001, NetworkKind.WIFI, rx = 900, tx = 100, end = 5),
        UsageRecord(102, 10_001, NetworkKind.MOBILE, rx = 50, tx = 50, end = 9),
        UsageRecord(100, 10_002, NetworkKind.WIFI, rx = 10, tx = 0, end = 4),
        UsageRecord(101, 10_003, NetworkKind.WIFI, rx = 0, tx = 0, end = 7), // no traffic: not listed
    )

    @Test fun appsAreRankedWithSplitsAndDaysAreContinuous() {
        val u = Usage(0, 10, records, mapOf(10_001 to 300L))
        assertEquals(listOf(10_001, 10_002), u.apps.map { it.uid })
        val top = u.apps.first()
        assertEquals(listOf(1_100L, 950L, 150L, 1_000L, 100L, 300L, 9L), listOf(top.total, top.rx, top.tx, top.wifiRx + top.wifiTx, top.mobileRx + top.mobileTx, top.foreground, top.lastActive))
        assertEquals(0L, u.apps[1].foreground) // split given, this app had none in the foreground
        assertEquals(listOf(100L, 101L, 102L), u.days().map { it.epochDay })
        assertEquals(listOf(1_010L, 0L, 100L), u.days().map { it.total })
        assertEquals(listOf(1_000L, 0L, 100L), u.days(10_001).map { it.total })
        assertEquals(1_110L, u.total.total)
    }

    @Test fun noSplitMeansUnknownForeground() {
        assertEquals(null, Usage(0, 10, records, null).apps.first().foreground)
    }
}
