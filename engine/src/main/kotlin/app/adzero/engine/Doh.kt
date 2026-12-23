package app.adzero.engine

import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.Dns as OkHttpDns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** Addresses are pinned: finding the resolver must not itself need DNS. TLS still verifies the host name. */
enum class DnsProvider(val label: String, val url: String, vararg val addresses: String) {
    CLOUDFLARE("Cloudflare", "https://cloudflare-dns.com/dns-query", "1.1.1.1", "1.0.0.1", "2606:4700:4700::1111", "2606:4700:4700::1001"),
    QUAD9("Quad9", "https://dns.quad9.net/dns-query", "9.9.9.9", "149.112.112.112", "2620:fe::fe", "2620:fe::9"),
}

/** DNS over HTTPS (RFC 8484), with one retry on a fresh connection. */
class DohUpstream(
    private val url: String,
    addresses: List<InetAddress>,
    socketFactory: SocketFactory = SocketFactory.getDefault(),
    timeoutMs: Long = 4_000,
    configure: OkHttpClient.Builder.() -> Unit = {},
) : EncryptedUpstream {
    constructor(provider: DnsProvider, socketFactory: SocketFactory) :
        this(provider.url, provider.addresses.map(InetAddress::getByName), socketFactory)

    private val client = OkHttpClient.Builder()
        .socketFactory(socketFactory)
        .proxy(Proxy.NO_PROXY)
        .dns(object : OkHttpDns {
            override fun lookup(hostname: String) = addresses
        })
        .dispatcher(Dispatcher().apply { maxRequests = 256; maxRequestsPerHost = 256 })
        .connectTimeout(timeoutMs / 2, TimeUnit.MILLISECONDS)
        .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .followRedirects(false)
        .apply(configure)
        .build()

    override suspend fun query(message: ByteArray): ByteArray = try {
        post(message)
    } catch (_: IOException) {
        // The usual cause is a pooled connection that died with the previous network.
        client.connectionPool.evictAll()
        post(message)
    }

    /** Abandons connections tied to a network that is gone. Queries in progress retry on the new one. */
    override fun reset() {
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
    }

    override fun close() {
        reset()
        client.dispatcher.executorService.shutdown()
    }

    private suspend fun post(message: ByteArray): ByteArray = suspendCancellableCoroutine { cont ->
        val request = Request.Builder().url(url).header("Accept", TYPE).post(message.toRequestBody(MEDIA_TYPE)).build()
        val call = client.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) {
                try {
                    cont.resume(response.use(::read))
                } catch (e: IOException) {
                    cont.resumeWithException(e)
                }
            }
        })
    }

    private fun read(response: Response): ByteArray {
        if (response.code != 200) throw IOException("HTTP ${response.code}")
        val source = response.body.source()
        if (source.request(Dns.MAX_MESSAGE + 1L)) throw IOException("reply too large")
        return source.readByteArray()
    }

    private companion object {
        const val TYPE = "application/dns-message"
        val MEDIA_TYPE = TYPE.toMediaType()
    }
}
