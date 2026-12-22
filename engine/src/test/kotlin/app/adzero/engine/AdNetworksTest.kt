package app.adzero.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdNetworksTest {
    private val c = AdNetworks.catalog

    @Test fun matchesOnLabelBoundaries() {
        assertEquals("applovin", c.match("a.b.applovin.com")?.first?.id)
        assertEquals("applovin", c.match("applovin.com")?.first?.id)
        assertNull(c.match("notapplovin.com"))
        assertNull(c.match("applovin.com.evil.net"))
        assertNull(c.match("com"))
        assertNull(c.match(""))
    }

    @Test fun ignoresCaseAndTrailingDot() {
        assertEquals("admob", c.match("GoogleAds.G.DoubleClick.net.")?.first?.id)
    }

    @Test fun mostSpecificHostGivesTheRole() {
        assertEquals(AdRole.CONFIG, c.match("config.unityads.unity3d.com")?.second)
        assertEquals(AdRole.AD_REQUEST, c.match("auction.unityads.unity3d.com")?.second)
        assertEquals(AdRole.MEDIA, c.match("x.liftoff-creatives.io")?.second)
        assertEquals(AdRole.TRACKING, c.match("www.googleadservices.com")?.second)
        assertNull("other Google hosts are not ad hosts", c.match("www.google.com"))
        assertNull("TikTok's own CDN is not listed", c.match("p16-sign.byteoversea.com"))
    }

    @Test fun elevenFamiliesEachWithASource() {
        assertEquals(11, AdNetworks.families.size)
        assertEquals(11, AdNetworks.families.map { it.id }.toSet().size)
        AdNetworks.families.forEach { assertTrue(it.id, it.source.startsWith("https://") && it.hosts.isNotEmpty()) }
    }

    @Test fun duplicateHostsAreRejected() {
        val f = AdFamily("x", "X", mapOf("a.com" to AdRole.MEDIA), "s")
        assertTrue(runCatching { AdCatalog(listOf(f, f.copy(id = "y"))) }.isFailure)
    }

    @Test fun labFamilyIsSeparateUntilAdded() {
        assertNull(c.match("req.sdk-a.adzero-lab.test"))
        val debug = AdCatalog(AdNetworks.families + AdNetworks.LAB)
        assertEquals(AdNetworks.LAB to AdRole.AD_REQUEST, debug.match("req.sdk-a.adzero-lab.test"))
        assertEquals(AdRole.MEDIA, debug.match("cdn.sdk-a.adzero-lab.test")?.second)
        assertEquals(AdRole.TRACKING, debug.match("trk.sdk-a.adzero-lab.test")?.second)
    }
}
