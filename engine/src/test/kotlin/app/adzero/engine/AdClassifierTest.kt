package app.adzero.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdClassifierTest {
    private fun l(time: Long, domain: String, outcome: Outcome, uid: Int = 10_100, category: Category? = Category.ADS) =
        AdLookup(time, uid, domain, outcome, category)

    private val B = Outcome.BLOCKED_BY_LIST
    private val A = Outcome.ALLOWED

    /** The last state of each session after the lookups, with every session closed. */
    private fun run(lookups: List<AdLookup>, c: AdClassifier = AdClassifier()): List<AdActivityState> =
        (c.offer(lookups, lookups.maxOf { it.time }) + c.offer(emptyList(), Long.MAX_VALUE)).associateBy { it.key }.values.toList()

    private class Row(val name: String, val confidence: Confidence, val finding: AdFinding, vararg val lookups: AdLookup)

    @Test fun oneRowPerRule() {
        val rows = listOf(
            Row("2 blocked requests, none allowed", Confidence.HIGH, AdFinding.NOT_LOADED_PROBABLY, l(0, "ms.applovin.com", B), l(1, "ms.applovin.com", B)),
            Row("request and media of one family", Confidence.HIGH, AdFinding.NOT_LOADED_PROBABLY, l(0, "api.vungle.com", B), l(1, "x.liftoff-creatives.io", B)),
            Row("one request and one tracking lookup blocked", Confidence.HIGH, AdFinding.NOT_LOADED_PROBABLY, l(0, "ms.applovin.com", B), l(1, "safedk.com", B)),
            Row("blocked and allowed of one family", Confidence.MEDIUM, AdFinding.PARTLY_BLOCKED, l(0, "ms.applovin.com", B), l(1, "ms.applovin.com", B), l(2, "d.applovin.com", A)),
            Row("only config and tracking blocked", Confidence.MEDIUM, AdFinding.PARTLY_BLOCKED, l(0, "config.unityads.unity3d.com", B), l(1, "safedk.com", B)),
            Row("single blocked lookup", Confidence.LOW, AdFinding.NOT_LOADED_PROBABLY, l(0, "ms.applovin.com", B)),
            Row("single blocked config lookup", Confidence.LOW, AdFinding.PARTLY_BLOCKED, l(0, "config.inmobi.com", B)),
            Row("unlisted ad host only", Confidence.LOW, AdFinding.NOT_LOADED_PROBABLY, l(0, "x.unknown-sdk.example", B), l(1, "x.unknown-sdk.example", B)),
            Row("not recorded", Confidence.LOW, AdFinding.NOT_LOADED_PROBABLY, l(0, "ms.applovin.com", B, uid = -1), l(1, "ms.applovin.com", B, uid = -1)),
            Row("nothing blocked", Confidence.LOW, AdFinding.ALLOWED, l(0, "ms.applovin.com", A), l(1, "ms.applovin.com", Outcome.ALLOWED_BY_ALLOWANCE)),
        )
        for (r in rows) {
            val s = run(r.lookups.toList()).single()
            assertEquals(r.name, r.confidence to r.finding, s.confidence to s.finding)
        }
    }

    @Test fun ignoresFailedAndNonAdLookups() {
        val c = AdClassifier()
        val out = c.offer(
            listOf(
                l(0, "ms.applovin.com", Outcome.FAILED),
                l(1, "tracker.example", B, category = Category.TRACKERS),
                l(2, "cdn.example", A, category = null),
            ),
            2,
        )
        assertTrue(out.isEmpty())
    }

    @Test fun countsPerDomainAndOutcome() {
        val s = run(listOf(l(0, "ms.applovin.com", B), l(1, "ms.applovin.com", B), l(2, "x.unknown-sdk.example", A), l(3, "an.facebook.com", A, category = null))).single()
        assertEquals(setOf("applovin", "meta"), s.families)
        assertEquals(
            mapOf(DomainKey("ms.applovin.com", true, "applovin") to 2, DomainKey("x.unknown-sdk.example", false, null) to 1, DomainKey("an.facebook.com", false, "meta") to 1),
            s.domains,
        )
        assertEquals(2 to 2, s.blocked to s.allowed)
    }

    @Test fun gapOfExactlyThirtySecondsKeepsTheSession() {
        val c = AdClassifier()
        val first = c.offer(listOf(l(0, "ms.applovin.com", B)), 0).single()
        assertEquals("not closed at exactly 30 s", emptyList<AdActivityState>(), c.offer(emptyList(), 30_000))
        val same = c.offer(listOf(l(30_000, "ms.applovin.com", B)), 30_000).single()
        assertEquals(first.key, same.key)
        assertEquals(2, same.blocked)
        val split = c.offer(listOf(l(60_001, "ms.applovin.com", B)), 60_001)
        assertEquals(listOf(true to first.key, false to first.key + 1), split.map { it.closed to it.key })
        assertTrue(c.offer(emptyList(), 90_002).single().closed)
    }

    @Test fun mixedFamiliesInOneSession() {
        // AppLovin is fully blocked; Meta was also allowed once. One family is enough for High.
        val s = run(listOf(l(0, "ms.applovin.com", B), l(1, "ms.applovin.com", B), l(2, "an.facebook.com", B), l(3, "an.facebook.com", A))).single()
        assertEquals(setOf("applovin", "meta"), s.families)
        assertEquals(Confidence.HIGH to AdFinding.PARTLY_BLOCKED, s.confidence to s.finding)
    }

    @Test fun allowedAfterBlockedIsMedium() {
        val c = AdClassifier()
        assertEquals(Confidence.HIGH, c.offer(listOf(l(0, "ms.applovin.com", B), l(1, "ms.applovin.com", B)), 1).single().confidence)
        val after = c.offer(listOf(l(10_000, "ms.applovin.com", Outcome.ALLOWED_BY_ALLOWANCE)), 10_000).single()
        assertEquals(Confidence.MEDIUM to AdFinding.PARTLY_BLOCKED, after.confidence to after.finding)
        assertEquals(2 to 1, after.blocked to after.allowed)
    }

    @Test fun sessionsArePerUid() {
        val out = run(listOf(l(0, "ms.applovin.com", B, uid = 1), l(1, "ms.applovin.com", B, uid = 2), l(2, "ms.applovin.com", B, uid = -1)))
        assertEquals(listOf(1, 2, -1), out.map { it.uid })
        assertTrue(out.all { it.blocked == 1 && it.confidence == Confidence.LOW })
    }

    @Test fun capClosesTheOldestSession() {
        val c = AdClassifier(maxOpen = 256)
        val opened = c.offer((0 until 256).map { l(it.toLong(), "ms.applovin.com", B, uid = it) }, 255)
        assertEquals(256, opened.size)
        assertTrue(opened.none { it.closed })
        c.offer(listOf(l(300, "ms.applovin.com", B, uid = 1)), 300) // uid 0 is now the oldest
        val out = c.offer(listOf(l(301, "ms.applovin.com", B, uid = 999)), 301)
        assertEquals(listOf(0 to true, 999 to false), out.map { it.uid to it.closed })
    }

    /** A regression guard from test-plan.md §6: 50,000 lookups in batches of 1,024. */
    @Test fun batchStaysFast() {
        val c = AdClassifier()
        val hosts = listOf("ms.applovin.com", "an.facebook.com", "x.unknown-sdk.example", "cdn.example")
        val all = (0 until 50_000).map { l(it * 10L, hosts[it % 4], if (it % 3 == 0) A else B, uid = it % 500, category = if (it % 4 == 3) null else Category.ADS) }
        var worst = 0L
        for (batch in all.chunked(1024)) {
            val start = System.nanoTime()
            c.offer(batch, batch.last().time)
            worst = maxOf(worst, System.nanoTime() - start)
        }
        println("AdClassifier worst batch ${worst / 1_000_000} ms")
        assertTrue("worst ${worst / 1_000_000} ms", worst < 50_000_000)
    }

    /**
     * The trace corpus (test-plan.md §5): no High finding on any negative trace. Recall of
     * "probably did not load (High)" on the positives is printed, not asserted.
     */
    @Test fun traceCorpus() {
        val files = File(javaClass.getResource("/ad-traces")!!.toURI()).listFiles()!!.sorted()
        val found = mutableListOf<String>()
        val missed = mutableListOf<String>()
        for (f in files) {
            val lines = f.readLines()
            val expect = lines.first { it.startsWith("# expect:") }.substringAfter(':').trim()
            val lookups = lines.filter { it.isNotBlank() && !it.startsWith("#") }.drop(1).map {
                val (t, uid, domain, outcome, category) = it.split(',')
                AdLookup(t.toLong(), uid.toInt(), domain, Outcome.valueOf(outcome), category.takeIf(String::isNotEmpty)?.let(Category::valueOf))
            }
            val c = AdClassifier()
            // Fed one lookup at a time; each session is judged by its final state.
            val states = (lookups.flatMap { c.offer(listOf(it), it.time) } + c.offer(emptyList(), Long.MAX_VALUE)).associateBy { it.key }.values
            when (expect) {
                "negative" -> assertTrue("High on negative ${f.name}", states.none { it.confidence == Confidence.HIGH })
                "positive" -> {
                    val hit = states.any { it.confidence == Confidence.HIGH && it.finding == AdFinding.NOT_LOADED_PROBABLY }
                    (if (hit) found else missed) += f.nameWithoutExtension
                }
                else -> error("bad header in ${f.name}")
            }
        }
        assertTrue(files.size >= 30)
        println("Ad trace corpus: recall ${found.size}/${found.size + missed.size}, missed $missed")
    }
}
