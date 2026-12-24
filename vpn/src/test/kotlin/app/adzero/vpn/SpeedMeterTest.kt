package app.adzero.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpeedMeterTest {
    private val meter = SpeedMeter()

    @Test fun dividesByTheRealTimeAndAddsNetworks() {
        assertNull(meter.sample(1_000, mapOf("wlan0" to ByteCounts(5_000, 100), "rmnet0" to ByteCounts(0, 0))))
        assertEquals(Speed(3_000, 200), meter.sample(3_000, mapOf("wlan0" to ByteCounts(9_000, 500), "rmnet0" to ByteCounts(2_000, 0))))
        assertEquals(Speed(0, 0), meter.sample(5_000, mapOf("wlan0" to ByteCounts(9_000, 500))))
    }

    @Test fun theStatusBarNumberStaysShort() {
        assertEquals("0" to "KB/s", shortSpeed(0))
        assertEquals("999" to "KB/s", shortSpeed(999_499))
        assertEquals("1.0" to "MB/s", shortSpeed(999_500))
        assertEquals("9.9" to "MB/s", shortSpeed(9_949_000))
        assertEquals("10" to "MB/s", shortSpeed(9_950_000))
        assertEquals("999" to "MB/s", shortSpeed(999_499_000))
        assertEquals("1.0" to "GB/s", shortSpeed(999_500_000))
    }

    @Test fun aNewOrRestartedInterfaceIsNotAJump() {
        meter.sample(1_000, mapOf("wlan0" to ByteCounts(1_000, 1_000)))
        assertEquals(Speed(0, 0), meter.sample(2_000, mapOf("rmnet0" to ByteCounts(900_000_000, 900_000_000))))
        assertEquals(Speed(0, 0), meter.sample(3_000, mapOf("rmnet0" to ByteCounts(10, 10))))
        assertEquals(Speed(90, 0), meter.sample(4_000, mapOf("rmnet0" to ByteCounts(100, 10))))
        assertNull(meter.sample(4_000, emptyMap()))
    }
}
