package kiwi.ashley.nicole.beatstudio.platform

/** The licence texts shipped with the app, for the About page. */
fun interface Licences {
    /** The text of the licence [file] (such as "GPL-3.0.txt"). */
    fun read(file: String): String
}
