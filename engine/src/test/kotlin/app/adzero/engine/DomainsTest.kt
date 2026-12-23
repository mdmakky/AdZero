package app.adzero.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class DomainsTest {
    /** M5 C-1: the label loop accepts exactly what M4's regex accepted. */
    @Test fun labelCheckMatchesTheOldRegex() {
        val old = Regex("[a-z0-9_]([a-z0-9_-]{0,61}[a-z0-9_])?")
        val chars = "az09_-.A~\u00e9 "
        val samples = mutableListOf("", "-", "a-", "-a", "a--b", "x".repeat(63), "x".repeat(64), "_a_", "a" + "-".repeat(61) + "b")
        // Every string of up to 3 of those characters, plus long ones around the 63 limit.
        fun grow(prefix: String, n: Int) {
            samples += prefix
            if (n > 0) for (c in chars) grow(prefix + c, n - 1)
        }
        grow("", 3)
        for (len in 60..66) for (c in chars) samples += "a" + c.toString().repeat(len - 2) + "b"
        for (s in samples) assertEquals("'$s'", old.matches(s), Domains.isLabel(s))
    }
}
