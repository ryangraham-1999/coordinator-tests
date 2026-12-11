package com.streamlinemyjob.inspect.people

/**
 * The debug build's [Outside] (designs/stage-3-phone-book.md 4.10): records each request's action and data string instead of
 * starting another app. [fails] makes it answer false, as a phone with no app for the request does.
 */
class RecordingOutside : Outside {
    private val seen = java.util.Collections.synchronizedList(ArrayList<Pair<String, String>>())

    @Volatile var fails: Boolean = false

    val requests: List<Pair<String, String>> get() = synchronized(seen) { seen.toList() }

    override fun dial(phone: String) = record(OutsideRequests.dial(phone))
    override fun text(phone: String) = record(OutsideRequests.text(phone))
    override fun email(address: String) = record(OutsideRequests.email(address))
    override fun whatsapp(phone: String) = record(OutsideRequests.whatsapp(phone))

    private fun record(request: Pair<String, String>): Boolean {
        seen += request
        return !fails
    }
}
