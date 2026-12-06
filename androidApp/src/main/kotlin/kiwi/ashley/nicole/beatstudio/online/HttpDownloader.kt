package kiwi.ashley.nicole.beatstudio.online

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

/** NewPipe Extractor's web access, over the platform's [HttpURLConnection]. */
class HttpDownloader : Downloader() {
    override fun execute(request: Request): Response {
        val connection = open(request.url())
        try {
            connection.requestMethod = request.httpMethod()
            for ((name, values) in request.headers()) {
                values.forEachIndexed { i, value ->
                    if (i == 0) connection.setRequestProperty(name, value) else connection.addRequestProperty(name, value)
                }
            }
            val body = request.dataToSend()
            if (body != null) {
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            // YouTube answers "too many requests" when it wants a captcha solved.
            if (code == 429) throw ReCaptchaException("YouTube asked for a captcha", request.url())
            val text = if (request.httpMethod() == "HEAD") null else {
                (if (code >= 400) connection.errorStream else connection.inputStream)?.use { readCapped(it, MAX_PAGE_BYTES).decodeToString() }
            }
            val headers = buildMap { connection.headerFields.forEach { (k, v) -> if (k != null) put(k, v) } }
            return Response(code, connection.responseMessage, headers, text, connection.url.toString())
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        /** A desktop browser, which is what YouTube's web pages expect. */
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

        fun open(url: String): HttpURLConnection {
            val connection = URL(url).openConnection() as? HttpURLConnection ?: throw IOException("Not a web address: $url")
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", USER_AGENT)
            return connection
        }

        /** Web pages and API answers are a few megabytes at most. */
        const val MAX_PAGE_BYTES = 16 * 1024 * 1024

        /** Thumbnails are well under this. */
        const val MAX_IMAGE_BYTES = 5 * 1024 * 1024

        /** All of [input], or an [IOException] when it is longer than [max] bytes. */
        fun readCapped(input: java.io.InputStream, max: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) return out.toByteArray()
                if (out.size() + n > max) throw IOException("The answer is too big (over ${max / (1024 * 1024)} MB)")
                out.write(buffer, 0, n)
            }
        }

        /** A plain GET of a small file (a thumbnail), up to [maxBytes]. */
        fun getBytes(url: String, maxBytes: Int = MAX_IMAGE_BYTES): ByteArray {
            val connection = open(url)
            try {
                val code = connection.responseCode
                if (code !in 200..299) throw IOException("HTTP $code")
                return connection.inputStream.use { readCapped(it, maxBytes) }
            } finally {
                connection.disconnect()
            }
        }
    }
}
