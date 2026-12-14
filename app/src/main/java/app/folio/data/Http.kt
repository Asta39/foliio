package app.folio.data

import app.folio.BuildConfig
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

object Http {
    /**
     * Project Gutenberg asks apps to identify themselves with a way to reach the developer.
     * Fill CONTACT_URL in app/build.gradle.kts before release.
     */
    val userAgent: String =
        "Folio/${BuildConfig.VERSION_NAME} (Android" +
            (if (BuildConfig.CONTACT_URL.isNotBlank()) "; +${BuildConfig.CONTACT_URL}" else "") + ")"

    /** GET [url] and read the whole response, for the free libraries' feeds and search APIs. */
    suspend fun <T> get(url: String, read: (java.io.InputStream) -> T): T = withContext(Dispatchers.IO) {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            setRequestProperty("User-Agent", userAgent)
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw java.io.IOException("HTTP $code for $url")
            connection.inputStream.use(read)
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Download [url] into [target] through a temporary file. Called only when the reader taps
     * Get (one book at a time, like a browser) or by the weekly catalog worker.
     */
    suspend fun download(url: String, target: File, onProgress: (Float) -> Unit = {}) = withContext(Dispatchers.IO) {
        val tmp = File(target.parentFile, target.name + ".part")
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            setRequestProperty("User-Agent", userAgent)
            connectTimeout = 15_000
            // Wikisource builds a book's EPUB when it's asked for, which can take a while.
            readTimeout = 90_000
            instanceFollowRedirects = true
        }
        try {
            val code = connection.responseCode
            check(code in 200..299) { "HTTP $code for $url" }
            val total = connection.contentLengthLong
            var done = 0L
            connection.inputStream.use { input ->
                tmp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        if (total > 0) onProgress(done.toFloat() / total)
                    }
                }
            }
            check(tmp.renameTo(target)) { "Could not save $target" }
        } finally {
            connection.disconnect()
            tmp.delete()
        }
    }
}
