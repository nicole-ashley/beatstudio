package kiwi.ashley.nicole.beatstudio.core

object TestResources {
    fun bytes(path: String): ByteArray =
        requireNotNull(javaClass.classLoader.getResourceAsStream(path)) { "Missing test resource $path" }.use { it.readBytes() }

    fun text(path: String): String = bytes(path).decodeToString()
}
