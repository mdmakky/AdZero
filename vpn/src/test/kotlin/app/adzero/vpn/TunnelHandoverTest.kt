package app.adzero.vpn

import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TunnelHandoverTest {
    /** Android's side: which interface carries traffic, and which descriptors are open. */
    private val made = CopyOnWriteArrayList<Fake>()
    @Volatile private var carrier: Fake? = null
    private val serving = AtomicInteger()
    private val log = CopyOnWriteArrayList<String>()
    private val wanted = MutableStateFlow("dns")

    /** What the next tunnels do when established; "ok" when empty. */
    private val outcomes = ArrayDeque<String>()
    private var loading: suspend (String) -> Unit = {}

    /** Runs inside establish(), once the interface exists. */
    private var onOpen: (String) -> Unit = {}

    private inner class Fake(val mode: String) : Tunnel {
        var open = false
        var closed = 0
        val broken = CompletableDeferred<Unit>()

        override fun establish(): Boolean {
            when (outcomes.removeFirstOrNull() ?: "ok") {
                "null" -> return false.also { log += "refuse $mode" }
                "throw" -> { log += "fail $mode"; throw IllegalStateException("establish") }
            }
            log += "open $mode"
            open = true
            // As Android does: the old interface goes down inside this call, and whoever reads it gets an error.
            carrier?.broken?.completeExceptionally(IOException("tun gone"))
            carrier = this
            onOpen(mode)
            return true
        }

        override suspend fun serve() {
            assertEquals("two tunnels served at once", 1, serving.incrementAndGet())
            log += "serve $mode"
            try {
                broken.await()
            } finally {
                assertTrue("the descriptor was closed under the engine", open)
                serving.decrementAndGet()
                log += "retire $mode"
            }
        }

        override fun close() {
            if (closed++ > 0) return
            if (open) log += "close $mode"
            open = false
            if (carrier === this) carrier = null
        }
    }

    private fun handover() = TunnelHandover(wanted, { log += "first open" }, { log += "break" }) { mode ->
        val tunnel = Fake(mode).also { made += it } // counts as a resource from here on
        try {
            loading(mode)
        } catch (e: Throwable) {
            tunnel.close()
            throw e
        }
        tunnel
    }

    private fun TestScope.started(): Deferred<Result<Boolean>> = async { runCatching { handover().run() } }.also { runCurrent() }

    private fun assertOnlyOpen(mode: String) {
        assertEquals(listOf(mode), made.filter { it.open }.map { it.mode })
        assertEquals(mode, carrier?.mode)
        assertEquals(1, serving.get())
    }

    private fun assertNothingLeft() {
        assertTrue("left open: ${made.filter { it.closed == 0 }.map { it.mode }}", made.all { it.closed > 0 && !it.open })
        assertEquals(0, serving.get())
    }

    @Test fun `the replacement is open before the old tunnel stops, and the old one closes after it stopped`() = runTest {
        val run = started()
        wanted.value = "firewall"
        runCurrent()
        assertEquals(listOf("open dns", "first open", "serve dns", "open firewall", "retire dns", "close dns", "serve firewall"), log)
        assertOnlyOpen("firewall")
        run.cancelAndJoin()
        assertNothingLeft()
    }

    @Test fun `the first tunnel being refused ends the run`() = runTest {
        outcomes += "null"
        assertEquals(false, started().await().getOrThrow())
        assertNothingLeft()
    }

    @Test fun `the first tunnel failing is thrown to the recovery loop`() = runTest {
        outcomes += "throw"
        assertTrue(started().await().exceptionOrNull() is IllegalStateException)
        assertNothingLeft()
    }

    @Test fun `a refused replacement leaves the old tunnel serving and is not retried`() = runTest {
        val run = started()
        outcomes += "null"
        wanted.value = "firewall"
        advanceTimeBy(600_000)
        assertEquals(listOf("open dns", "first open", "serve dns", "refuse firewall"), log)
        assertOnlyOpen("dns")
        assertEquals(1, made[1].closed)
        run.cancelAndJoin()
        assertNothingLeft()
    }

    @Test fun `an exception from establish leaves the old tunnel serving until a later try works`() = runTest {
        val run = started()
        outcomes += listOf("throw", "throw")
        wanted.value = "firewall"
        runCurrent()
        assertOnlyOpen("dns")
        assertFalse("retire dns" in log)
        advanceTimeBy(1_000 + 2_000 + 1)
        assertOnlyOpen("firewall")
        run.cancelAndJoin()
        assertNothingLeft()
    }

    @Test fun `failing to load a replacement leaves the old tunnel serving, and tries are limited`() = runTest {
        val run = started()
        loading = { throw IOException("filter") }
        wanted.value = "firewall"
        advanceTimeBy(3_600_000)
        assertEquals("one tunnel and five tries", 6, made.size)
        assertEquals(listOf("open dns", "first open", "serve dns"), log)
        assertOnlyOpen("dns")
        // Another change is a new request.
        loading = {}
        wanted.value = "open"
        runCurrent()
        assertOnlyOpen("open")
        run.cancelAndJoin()
        assertNothingLeft()
    }

    @Test fun `going back to the running mode drops the replacement`() = runTest {
        val run = started()
        loading = { delay(1_000) }
        wanted.value = "firewall"
        advanceTimeBy(500)
        wanted.value = "dns"
        advanceTimeBy(60_000)
        assertEquals(listOf("open dns", "first open", "serve dns"), log)
        assertOnlyOpen("dns")
        run.cancelAndJoin()
        assertNothingLeft()
    }

    @Test fun `a slow stale replacement never replaces a newer one`() = runTest {
        val run = started()
        loading = { mode -> delay(if (mode == "firewall") 5_000 else 10) }
        wanted.value = "firewall"
        advanceTimeBy(100)
        wanted.value = "open"
        advanceTimeBy(60_000)
        assertFalse(log.toString(), "open firewall" in log)
        assertOnlyOpen("open")
        run.cancelAndJoin()
        assertNothingLeft()
    }

    @Test fun `a mode that changes while the replacement opens is handed over again`() = runTest {
        val run = started()
        onOpen = { if (it == "firewall") wanted.value = "open" }
        wanted.value = "firewall"
        runCurrent()
        // The old interface is dead by then, so the outdated replacement serves until the next one is open.
        assertEquals(listOf("open dns", "open firewall", "close dns", "open open", "close firewall"), log.filter { it.startsWith("open ") || "close" in it })
        assertOnlyOpen("open")
        run.cancelAndJoin()
        assertNothingLeft()
    }

    /** A StateFlow does not repeat a value its collector already has, so giving up on it would lose the request. */
    @Test fun `a request withdrawn and made again while it loads is not lost`() = runTest {
        val run = started()
        var once = true
        loading = {
            if (once) {
                once = false
                launch { wanted.value = "firewall" } // runs before the collector hears of the next line
                wanted.value = "dns"
            }
        }
        wanted.value = "firewall"
        advanceTimeBy(60_000)
        assertOnlyOpen("firewall")
        run.cancelAndJoin()
        assertNothingLeft()
    }

    @Test fun `repeated handovers leave exactly one tunnel`() = runTest {
        val run = started()
        repeat(50) {
            wanted.value = "firewall"; runCurrent(); assertOnlyOpen("firewall")
            wanted.value = "dns"; runCurrent(); assertOnlyOpen("dns")
        }
        assertEquals(101, made.size)
        run.cancelAndJoin()
        assertNothingLeft()
    }

    @Test fun `a tunnel that breaks without a replacement is thrown to the recovery loop`() = runTest {
        val run = started()
        made.single().broken.completeExceptionally(IOException("tun"))
        assertTrue(run.await().exceptionOrNull() is IOException)
        assertNothingLeft()
    }

    @Test fun `a broken tunnel is reported before it closes, so another interface can take over`() = runTest {
        val run = started()
        made.single().broken.completeExceptionally(IOException("tun"))
        run.await()
        assertEquals(listOf("open dns", "first open", "serve dns", "retire dns", "break", "close dns"), log)
    }

    @Test fun `being stopped is not a break`() = runTest {
        val run = started()
        wanted.value = "firewall"
        runCurrent()
        run.cancelAndJoin()
        assertFalse(log.toString(), "break" in log)
        assertEquals(1, log.count { it == "first open" })
    }

    @Test fun `the old tunnel breaking because it was replaced is not a failure`() = runTest {
        val run = started()
        val old = made.single()
        wanted.value = "firewall"
        runCurrent()
        assertTrue("its reader got the error", old.broken.isCompleted)
        assertFalse(run.isCompleted)
        assertOnlyOpen("firewall")
        run.cancelAndJoin()
        assertNothingLeft()
    }

    @Test fun `turning protection off at the moment the replacement opens closes both`() = runTest {
        val run = started()
        onOpen = { run.cancel() }
        wanted.value = "firewall"
        runCurrent()
        assertTrue(run.isCancelled)
        assertTrue("open firewall" in log)
        assertFalse("serve firewall" in log)
        assertEquals(null, carrier)
        assertNothingLeft()
    }

    @Test fun `turning protection off while a replacement loads closes everything and opens nothing`() = runTest {
        val run = started()
        loading = { awaitCancellation() }
        wanted.value = "firewall"
        runCurrent()
        run.cancelAndJoin()
        runCurrent()
        assertFalse("open firewall" in log)
        assertEquals(null, carrier)
        assertNothingLeft()
    }

    @Test fun `a pause during a handover closes both, and the resumed tunnel has the newest mode`() = runTest {
        val paused = started()
        loading = { delay(1_000) }
        wanted.value = "firewall"
        advanceTimeBy(500)
        paused.cancelAndJoin() // what Banking Mode does before it reports PAUSED
        advanceTimeBy(60_000)
        assertEquals(null, carrier)
        assertNothingLeft()

        val resumed = started()
        advanceTimeBy(1_001)
        assertOnlyOpen("firewall")
        resumed.cancelAndJoin()
        assertNothingLeft()
    }

    /** On real threads: requests from several at once, and the run cancelled at arbitrary moments. */
    @Test fun `concurrent requests and cancellation never leak a tunnel or serve two`() = runBlocking {
        repeat(150) { round ->
            wanted.value = "dns"
            val run = async(Dispatchers.Default) { handover().run() }
            val requests = (0 until 4).map { n ->
                launch(Dispatchers.Default) { repeat(10) { wanted.value = MODES[(it + n) % 3]; delay((it % 2).toLong()) } }
            }
            requests.forEach { it.join() }
            if (round % 2 == 0) {
                withTimeout(5_000) { while (carrier?.mode != wanted.value || serving.get() != 1 || made.count { it.open } != 1) delay(1) }
            }
            run.cancelAndJoin()
            assertNothingLeft()
            made.clear()
            log.clear()
        }
    }

    private companion object {
        val MODES = listOf("dns", "firewall", "open")
    }
}
