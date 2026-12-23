package app.adzero.engine

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import okhttp3.OkHttpClient
import okhttp3.Request

/** The list is larger than the caller's cap. Nothing was kept. */
class ListTooLargeException : IOException("list too large")

/** The server answered with an error status, e.g. 403 when it refuses automated downloads. */
class HttpStatusException(val code: Int) : IOException("HTTP $code")

/** Outcome of [ListFetch.fetch]. Errors are thrown as [IOException] ([ListTooLargeException] for the cap). */
sealed interface FetchResult {
    /** 304: the copy the caller has is current. */
    data object NotModified : FetchResult

    /** 200: the body is in [file], a new file the caller now owns. [etag] and [lastModified] are null when not sent. */
    class Fetched(val file: File, val etag: String?, val lastModified: String?, val sha256: String) : FetchResult
}

/** Downloads a blocklist with a conditional GET (M5). Blocking: call it off the main thread. */
object ListFetch {
    /**
     * Sends If-None-Match / If-Modified-Since from [etag] and [lastModified] when given. A 200 body is streamed into
     * a temporary file in [dir], at most [maxBytes]. Any failure deletes that file and throws.
     */
    fun fetch(
        client: OkHttpClient,
        url: String,
        etag: String?,
        lastModified: String?,
        dir: File,
        maxBytes: Long,
        onProgress: (read: Long, total: Long) -> Unit = { _, _ -> },
    ): FetchResult {
        val request = Request.Builder().url(url).apply {
            etag?.let { header("If-None-Match", it) }
            lastModified?.let { header("If-Modified-Since", it) }
        }.build()
        client.newCall(request).execute().use { response ->
            if (response.code == 304) return FetchResult.NotModified
            if (!response.isSuccessful) throw HttpStatusException(response.code)
            val length = response.body.contentLength() // -1 when unknown, or when OkHttp unzipped the body
            if (length > maxBytes) throw ListTooLargeException()
            val file = File.createTempFile("update", null, dir)
            try {
                val sha256 = response.body.byteStream().use { copy(it, file, maxBytes) { read -> onProgress(read, length) } }
                // OkHttp did not flag a body cut short here (ListFetchTest); it would otherwise pass as a short list.
                if (length >= 0 && file.length() != length) throw IOException("truncated: ${file.length()} of $length bytes")
                return FetchResult.Fetched(file, response.header("ETag"), response.header("Last-Modified"), sha256)
            } catch (e: Throwable) {
                file.delete()
                throw e
            }
        }
    }

    /** Copies [input] into [to], at most [maxBytes], and returns the SHA-256 of what was written, in hex. */
    fun copy(input: InputStream, to: File, maxBytes: Long, onProgress: (read: Long) -> Unit = {}): String {
        val digest = MessageDigest.getInstance("SHA-256")
        to.outputStream().use { output ->
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                if (total > maxBytes) throw ListTooLargeException()
                output.write(buffer, 0, n)
                digest.update(buffer, 0, n)
                onProgress(total)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
