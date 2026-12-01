package com.streamlinemyjob.inspect.people

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.streamlinemyjob.inspect.core.People

/**
 * Hands a call, text or email request to another app (designs/stage-3-phone-book.md 4.8, choice 7). Each call returns true
 * when another app took the request, false when none could. The app never calls or sends anything itself.
 */
interface Outside {
    fun dial(phone: String): Boolean
    fun text(phone: String): Boolean
    fun email(address: String): Boolean

    /** Opens a WhatsApp chat with [phone]; false when WhatsApp is not on the phone. */
    fun whatsapp(phone: String): Boolean
}

/** The requests of 4.8 as plain `(action, data)` pairs, so the real thing and the test recorder build them the same way. */
object OutsideRequests {
    fun dial(phone: String): Pair<String, String> = Intent.ACTION_DIAL to People.telUri(phone)
    fun text(phone: String): Pair<String, String> = Intent.ACTION_SENDTO to People.smsUri(phone)
    /** WhatsApp's own link scheme: only WhatsApp answers it, so with WhatsApp missing nothing opens (and no browser page does). */
    fun whatsapp(phone: String): Pair<String, String> = Intent.ACTION_VIEW to "whatsapp://send?phone=" + People.whatsappNumber(phone)
    fun email(address: String): Pair<String, String> = Intent.ACTION_SENDTO to Uri.fromParts("mailto", address, null).toString()
}

/**
 * The real [Outside]: `startActivity` on [context] (the screen's activity), false on `ActivityNotFoundException`. Never `ACTION_CALL`,
 * no `resolveActivity`, no `<queries>` (4.8).
 */
class AndroidOutside(private val context: Context) : Outside {
    override fun dial(phone: String) = start(OutsideRequests.dial(phone))
    override fun text(phone: String) = start(OutsideRequests.text(phone))
    override fun email(address: String) = start(OutsideRequests.email(address))
    override fun whatsapp(phone: String) = start(OutsideRequests.whatsapp(phone))

    private fun start(request: Pair<String, String>): Boolean = try {
        context.startActivity(Intent(request.first, Uri.parse(request.second)))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}
