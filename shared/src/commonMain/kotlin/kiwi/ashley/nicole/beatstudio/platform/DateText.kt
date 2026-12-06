package kiwi.ashley.nicole.beatstudio.platform

/** Dates and times as text, in the user's language and format. */
interface DateText {
    /** The date and time of [millis] (since 1970 UTC), in the local time zone, with the month as a word. */
    fun dateTime(millis: Long): String

    /** How long before now [millis] was, to the minute, such as "5 minutes ago". */
    fun ago(millis: Long): String
}
