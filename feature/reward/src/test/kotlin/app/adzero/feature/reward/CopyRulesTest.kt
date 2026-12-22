package app.adzero.feature.reward

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Copy rules from `docs/m4/ui-plan.md`: AdZero never claims to see, verify or grant a reward. */
class CopyRulesTest {
    private val banned = listOf("reward detected", "reward event", "earned", "verified", "guaranteed", "skip", "completed")

    private val strings = File("src/main/res").walk().filter { it.extension == "xml" && it.parentFile.name.startsWith("values") }
        .flatMap { Regex(">([^<]+)<").findAll(it.readText()).map { m -> m.groupValues[1] } }.toList()

    @Test fun noStringUsesABannedWord() {
        assertTrue("no strings found", strings.size > 20)
        assertEquals(emptyList<String>(), strings.filter { s -> banned.any { s.contains(it, ignoreCase = true) } })
    }

    @Test fun allowSheetSaysTheAppGrantsItsOwnReward() {
        assertTrue(strings.contains("The app\\'s own ad will play. AdZero does not grant rewards."))
    }
}
