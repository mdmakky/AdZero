package app.adzero

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.adzero.feature.home.POWER_TAG
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.HttpsURLConnection
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Drives the real VPN from the UI and checks it from the network side. Needs internet access, and both
 * Wi-Fi and mobile data for the switching test. Lookups made here pass through the tunnel like any app's.
 */
@RunWith(AndroidJUnit4::class)
class ProtectionTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before fun turnOn() {
        shell("appops set app.adzero ACTIVATE_VPN allow") // the consent dialog belongs to Android
        shell("pm grant app.adzero android.permission.POST_NOTIFICATIONS")
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(5_000) { shown("Continue") || shown("Not protected") || shown("Protected") }
        if (shown("Continue")) {
            repeat(3) { tap("Continue") }
            tap("Get started")
        }
        if (shown("Not protected")) power()
        waitFor("Protected")
    }

    @After fun turnOff() {
        shell("svc wifi enable")
        // Relaunched because a failed test can leave any screen open.
        scenario.close()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(5_000) { shown("Protected") || shown("Not protected") }
        if (shown("Protected")) {
            power()
            waitFor("Not protected")
        }
        scenario.close()
    }

    @Test fun filtersDnsAndLeavesOtherTrafficAlone() {
        // The system resolver, as every app uses it.
        assertTrue(resolve("ad.doubleclick.net").all(InetAddress::isAnyLocalAddress))
        assertFalse(resolve("example.com").any(InetAddress::isAnyLocalAddress))

        // Each transport and address family, straight at the virtual servers.
        for (server in listOf("10.215.173.2", "fd4a:6f3c:91d2::2")) {
            for (ask in listOf(::askUdp, ::askTcp)) {
                assertBlocked(ask(server, "ad.doubleclick.net", 1), 4)
                assertBlocked(ask(server, "ad.doubleclick.net", 28), 16)
                val allowed = ask(server, "example.com", 1)
                assertEquals(0, allowed[3].toInt() and 0xF)
                assertTrue(allowed[7] > 0)
            }
            val started = SystemClock.elapsedRealtime()
            assertThrows(ConnectException::class.java) { Socket().use { it.connect(InetSocketAddress(server, 853), 3_000) } }
            assertTrue("refused at once", SystemClock.elapsedRealtime() - started < 1_000)
        }

        // Traffic that is not addressed to AdZero: HTTPS by name, TCP by address, UDP by address.
        val https = URL("https://example.com/").openConnection() as HttpsURLConnection
        assertEquals(200, https.responseCode)
        Socket().use { it.connect(InetSocketAddress("1.1.1.1", 443), 5_000) }
        assertTrue(askUdp("8.8.8.8", "example.com", 1).size > 12)

        // A rule added in the UI applies without restarting.
        tap("Blocking")
        tap("Blocklists and rules")
        waitFor("StevenBlack hosts")
        // The nav bar leaves less room, so the rule field starts below the fold.
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasSetTextAction())
        compose.onNode(hasSetTextAction()).performTextInput("iana.org")
        compose.onNodeWithText("Block").performSemanticsAction(SemanticsActions.OnClick) // the keyboard is still moving
        compose.waitUntil(5_000) {
            compose.onAllNodesWithContentDescription("Delete rule for iana.org").fetchSemanticsNodes().isNotEmpty()
        }
        SystemClock.sleep(1_000) // looking the name up too early would cache the unblocked answer
        eventually { resolve("www.iana.org").all(InetAddress::isAnyLocalAddress) }
        compose.onNodeWithContentDescription("Delete rule for iana.org").performScrollTo().performClick()
        // The header scrolls away with the list, and a lazy list keeps no off-screen rows: scroll back up first.
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        compose.onNodeWithContentDescription("Back").performClick()

        tap("Activity")
        tap("Log")
        tap("Blocked")
        compose.waitUntil(5_000) { shown("www.iana.org") }
        compose.onNodeWithText("Clear").performClick()
        compose.waitUntil(5_000) { !shown("www.iana.org") }
        tap("Home") // the log is the Activity tab itself, so there is no Back
        waitFor("Protected")
    }

    @Suppress("DEPRECATION") // allNetworks: a one-off check
    @Test fun survivesNetworkSwitchThenStopsWhenRevoked() {
        // Turning Wi-Fi off only switches networks when there is mobile data to fall back on (not on the test S20).
        val cm = InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(ConnectivityManager::class.java)
        assumeTrue(
            "no mobile data to switch to",
            cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true },
        )
        assertFalse(resolve("example.net").any(InetAddress::isAnyLocalAddress))
        for ((command, host) in listOf("disable" to "www.wikipedia.org", "enable" to "www.debian.org")) {
            shell("svc wifi $command")
            SystemClock.sleep(3_000)
            eventually { resolve(host).none(InetAddress::isAnyLocalAddress) }
            assertTrue(resolve("ad.doubleclick.net").all(InetAddress::isAnyLocalAddress))
            assertTrue(shown("Protected"))
        }

        shell("appops set app.adzero.test ACTIVATE_VPN allow")
        val result = shell("am broadcast -n app.adzero.test/app.adzero.rival.TakeOverReceiver")
        assertTrue(result, "result=1" in result)
        compose.waitUntil(10_000) { shown("Not protected") }
        assertTrue(compose.onAllNodesWithText("Another VPN", substring = true).fetchSemanticsNodes().isNotEmpty())
        eventually { resolve("example.com").none(InetAddress::isAnyLocalAddress) }

        shell("appops set app.adzero ACTIVATE_VPN allow")
        power()
        waitFor("Protected")
        eventually { resolve("ad.doubleclick.net").all(InetAddress::isAnyLocalAddress) }
    }

    private fun resolve(host: String): List<InetAddress> = InetAddress.getAllByName(host).toList()

    private fun assertBlocked(reply: ByteArray, addressSize: Int) {
        assertEquals("one answer", 1, reply[7].toInt())
        assertTrue(reply.takeLast(addressSize).all { it == 0.toByte() })
    }

    private fun dnsQuery(host: String, type: Int): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            writeShort(77); writeShort(0x0100); writeShort(1); writeShort(0); writeInt(0)
            host.split('.').forEach { writeByte(it.length); writeBytes(it) }
            writeByte(0); writeShort(type); writeShort(1)
        }
        return bytes.toByteArray()
    }

    private fun askUdp(server: String, host: String, type: Int): ByteArray = DatagramSocket().use { socket ->
        socket.soTimeout = 5_000
        socket.connect(InetSocketAddress(server, 53))
        val query = dnsQuery(host, type)
        socket.send(DatagramPacket(query, query.size))
        val packet = DatagramPacket(ByteArray(1500), 1500)
        socket.receive(packet)
        packet.data.copyOf(packet.length)
    }

    private fun askTcp(server: String, host: String, type: Int): ByteArray = Socket().use { socket ->
        socket.soTimeout = 5_000
        socket.connect(InetSocketAddress(server, 53), 3_000)
        val query = dnsQuery(host, type)
        DataOutputStream(socket.getOutputStream()).apply { writeShort(query.size); write(query); flush() }
        DataInputStream(socket.getInputStream()).run { ByteArray(readUnsignedShort()).also(::readFully) }
    }

    /** Android's resolver may need a few seconds and retries after a network change. */
    private fun eventually(check: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 20_000
        while (true) {
            val ok = try { check() } catch (_: UnknownHostException) { false }
            if (ok) return
            assertTrue("condition not met within 20 s", SystemClock.elapsedRealtime() < deadline)
            SystemClock.sleep(500)
        }
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    /** The Home protection switch row. */
    private fun power() = compose.onNodeWithTag(POWER_TAG).performClick()

    private fun waitFor(text: String) = compose.waitUntil(10_000) { shown(text) }

    private fun tap(text: String) {
        waitFor(text)
        compose.onAllNodesWithText(text).onFirst().performClick()
        compose.waitForIdle()
    }

    private fun shell(command: String): String {
        val fd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText() }
    }
}
