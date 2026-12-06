package kiwi.ashley.nicole.beatstudio.platform

import android.net.Uri

/** On Android a [DocRef] is a URI (content: or file:). */
fun Uri.toDocRef() = DocRef(toString())

fun DocRef.toUri(): Uri = Uri.parse(value)
