package kiwi.ashley.nicole.beatstudio.platform

/** A web answer that was not a success, or a body over the size allowed. */
class HttpException(message: String, val code: Int = 0) : Exception(message)

/** A web answer: the status and the body (an error's body too). */
class HttpResponse(val code: Int, val body: ByteArray) {
    val isSuccess: Boolean get() = code in 200..299
}

/** Web access. Blocking: call it off the main thread. */
interface Http {
    /** GETs [url]. A body over [maxBytes] throws an [HttpException]. */
    fun get(url: String, headers: Map<String, String> = emptyMap(), maxBytes: Int = MAX_PAGE_BYTES): HttpResponse

    /**
     * GETs [url] and streams its body to [onData] (the array is reused). [onStart] gets the
     * body's length, or null when unknown. An answer that is not a success throws an [HttpException].
     */
    fun download(url: String, onStart: (length: Long?) -> Unit, onData: (bytes: ByteArray, count: Int) -> Unit)

    companion object {
        /** Web pages and API answers are a few megabytes at most. */
        const val MAX_PAGE_BYTES = 16 * 1024 * 1024

        /** Thumbnails are well under this. */
        const val MAX_IMAGE_BYTES = 5 * 1024 * 1024
    }
}

/** A plain GET of a small file (a thumbnail), up to [maxBytes]. An answer that is not a success throws an [HttpException]. */
fun Http.getBytes(url: String, maxBytes: Int = Http.MAX_IMAGE_BYTES): ByteArray {
    val response = get(url, maxBytes = maxBytes)
    if (!response.isSuccess) throw HttpException("HTTP ${response.code}", response.code)
    return response.body
}
