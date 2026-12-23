package app.adzero.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class RuleCheckTest {
    private val filter = Filter(
        lists = mapOf(
            Category.ADS to DomainSet.of(sequenceOf("ads.example")),
            Category.MALWARE to DomainSet.of(sequenceOf("bad.example")),
        ),
    )

    @Test fun notesEachKindOfRule() {
        val rules = mapOf(
            "x.ads.example" to false, // under a listed name
            "www.bad.example" to true, // allows a threat
            "site.example" to false,
            "cdn.site.example" to true, // overrides its parent rule
            "fine.example" to true, // nothing to say
        )
        assertEquals(
            mapOf(
                "x.ads.example" to RuleNote.ALREADY_LISTED,
                "www.bad.example" to RuleNote.ALLOWS_THREAT,
                "cdn.site.example" to RuleNote.OVERRIDES_PARENT,
            ),
            RuleCheck.check(rules, filter),
        )
    }

    @Test fun adblockBasicRulesAreRead() {
        assertEquals(listOf("ads.example.com"), Domains.fromHostsLine("||Ads.Example.com^"))
        for (skipped in listOf("||a.com^\$third-party", "@@||a.com^", "||a.com/path^", "||a.com", "! comment", "||*.a.com^")) {
            assertEquals(skipped, emptyList<String>(), Domains.fromHostsLine(skipped))
        }
        assertEquals(Category.ADS, filter.listed("x.ads.example"))
    }
}
