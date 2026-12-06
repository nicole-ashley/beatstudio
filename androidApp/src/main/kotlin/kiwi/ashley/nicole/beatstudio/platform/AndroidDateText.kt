package kiwi.ashley.nicole.beatstudio.platform

import android.text.format.DateUtils
import java.text.DateFormat
import java.util.Date

/** [DateText] with the system's date formats and relative times, in the phone's language. */
object AndroidDateText : DateText {
    override fun dateTime(millis: Long): String =
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))

    override fun ago(millis: Long): String =
        DateUtils.getRelativeTimeSpanString(millis, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
}
