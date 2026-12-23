package app.adzero.vpn.banking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ForegroundAppTest {
    private fun on(pkg: String, activity: String = "Main") = ScreenEvent(pkg, activity, true)
    private fun off(pkg: String, activity: String = "Main") = ScreenEvent(pkg, activity, false)

    @Test fun newestResumedIsInFront() =
        assertEquals("bank", latestForeground(null, listOf(on("home"), off("home"), on("bank")))?.packageName)

    @Test fun noNewsKeepsTheLastAnswer() = assertEquals(on("bank"), latestForeground(on("bank"), emptyList()))

    @Test fun pausingTheFrontClearsItEvenWhenItsStartIsLongGone() = assertNull(latestForeground(on("bank"), listOf(off("bank"))))

    @Test fun aLateReportFromAnotherScreenOrAppClearsNothing() {
        assertEquals("Pin", latestForeground(on("bank", "Login"), listOf(on("bank", "Pin"), off("bank", "Login")))?.activity)
        assertEquals("bank", latestForeground(on("home"), listOf(on("bank"), off("home")))?.packageName)
    }

    @Test fun readingTheSameEventsTwiceChangesNothing() {
        val events = listOf(on("bank"), off("bank"), on("home"))
        val once = latestForeground(null, events)
        assertEquals(once, latestForeground(once, events))
    }
}
