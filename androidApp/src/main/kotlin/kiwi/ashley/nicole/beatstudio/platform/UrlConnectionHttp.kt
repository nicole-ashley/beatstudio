package kiwi.ashley.nicole.beatstudio.platform

import kiwi.ashley.nicole.beatstudio.online.HttpDownloader

/** [Http] over Android's HttpURLConnection. */
object UrlConnectionHttp : Http {
    override fun get(url: String, headers: Map<String, String>, maxBytes: Int): HttpResponse {
        val connection = HttpDownloader.open(url)
        try {
            for ((name, value) in headers) connection.setRequestProperty(name, value)
            val code = connection.responseCode
            val body = (if (code >= 400) connection.errorStream else connection.inputStream)
                ?.use { HttpDownloader.readCapped(it, maxBytes) } ?: ByteArray(0)
            return HttpResponse(code, body)
        } finally {
            connection.disconnect()
        }
    }

    override fun download(url: String, onStart: (length: Long?) -> Unit, onData: (bytes: ByteArray, count: Int) -> Unit) {
        val connection = HttpDownloader.open(url)
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw HttpException("HTTP $code", code)
            onStart(connection.contentLengthLong.takeIf { it > 0 })
            connection.inputStream.use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    onData(buffer, n)
                }
            }
        } finally {
            connection.disconnect()
        }
    }
}
