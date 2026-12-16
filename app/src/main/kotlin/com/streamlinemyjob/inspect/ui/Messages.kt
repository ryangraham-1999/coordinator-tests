package com.streamlinemyjob.inspect.ui

import com.streamlinemyjob.inspect.core.Codes
import com.streamlinemyjob.inspect.core.Photos
import com.streamlinemyjob.inspect.data.RepoCodes

/**
 * The owner's text for a refused write (designs/stage-1-foundation.md 4.16). The code goes in the
 * test, the text goes to the owner. Codes these screens do not have a text for show the code itself,
 * so it can be reported.
 */
object Messages {
    const val REG = "Use letters, numbers, spaces and hyphens (2–10 letters and numbers)."
    const val REG_TAKEN = "That reg is already saved."
    const val MILEAGE = "Type the mileage as a whole number up to 999,999."
    const val DATE = "Type a date as DD/MM/YYYY, from 1990 up to today."

    /** Stage 4 design 4.3, 4.5: the Theme screen's texts. */
    const val LOGO_TOO_BIG = "That picture is too big (over 20 MB)."
    const val LOGO_TOO_SMALL = "That picture is too small for a logo (at least 64 pixels across)."
    const val LOGO_BAD = "That picture could not be used."
    const val COLOUR_BAD = "Type a colour as a hex code like #1565C0, or as RGB like 21, 101, 192."
    const val COMPANY_TOO_LONG = "The company name can be up to 40 characters."
    const val COMPANY_BAD_CHAR = "The company name has a character that cannot be used."

    const val NAME_EMPTY = "Type a name."
    const val NAME_TOO_LONG = "Names can be up to 40 characters."
    const val LAST_DAMAGE_VALUE = "Keep at least one damage type."
    const val LAST_AREA_VALUE = "Keep at least one area to pick."

    /** 4.12: a picked folder that cannot be written. */
    const val PHOTO_FOLDER_UNUSABLE = "That folder can't be used. Pick another one."

    /** The backup copy of the database (owner's request, 1 Dec 2026). */
    const val BACKUP_WRITE = "The backup copy could not be saved in that folder. Pick another one."
    const val BACKUP_NONE = "There is no Coordinator backup in that folder. Pick the folder the backup is in."
    const val BACKUP_DAMAGED = "The backup in that folder is damaged and can't be used. Nothing was changed."
    const val BACKUP_WONT_OPEN = "The backup in that folder couldn't be opened by this version of the app. Nothing was changed."
    const val BACKUP_TOO_NEW = "That backup was made by a newer version of the app. Update the app, then try again. Nothing was changed."

    /** 4.5: what the owner sees for a photo that could not be saved (`PHOTO_TOO_BIG`, `PHOTO_BAD`, `PHOTO_WRITE`, `CAMERA_CAPTURE`). */
    const val PHOTO_NOT_SAVED = "The photo could not be saved. Try again."
    const val PHOTO_LIMIT = "This finding has 20 photos, the most it can hold."
    const val GALLERY_ONE_FAILED = "One photo could not be added."
    fun galleryManyFailed(n: Int) = "$n photos could not be added."
    const val LOW_SPACE = "Phone storage is nearly full (under 500 MB free)."
    const val CAMERA_DENIED = "The camera is off for Coordinator. Allow it in the phone's settings to take photos."

    /** Stage 3 design 4.5: the texts of the person codes. */
    const val PERSON_NAME_EMPTY = "Type a name."
    const val PERSON_NAME_TOO_LONG = "A name can be at most 60 letters."
    const val PERSON_TITLE_TOO_LONG = "A job title or company name can be at most 60 letters."
    const val PERSON_DOES_TOO_LONG = "The names can be at most 200 letters."
    const val PERSON_BAD_CHAR = "This has a character that cannot be used."
    const val PHONE_BAD_CHAR = "A phone number can only have digits, spaces, ( ) - . and a + at the start."
    const val PHONE_TOO_SHORT = "A phone number needs at least 3 digits."
    const val PHONE_TOO_LONG = "A phone number can have at most 15 digits."
    const val EMAIL_BAD = "This does not look like an email address."
    const val PERSON_KIND_NOT_PICKED = "Pick Internal or External."
    const val NO_APP = "No app on this phone can do that."
    const val NO_WHATSAPP = "WhatsApp is not installed on this phone."
    /** Stage 3 design 4.7 and 4.9: the import texts. */
    const val CONTACT_UNREADABLE = "That contact could not be read."
    const val CONTACT_REFUSED = "Your phone did not let Coordinator read that contact."
    const val CSV_TOO_BIG = "This file is too big to import (over 5 MB or 10,000 rows)."
    const val CSV_NO_NAME_COLUMN = "This file has no Name column."
    const val CSV_UNREADABLE = "That file could not be read."
    fun csvBadQuotes(line: String) = "This file has a quote that is never closed (line $line)."
    fun sameName(name: String) = "There is already someone called $name. Save anyway?"

    /** A backup message with what went wrong in small print after it, so a fault on the phone can be traced from a screenshot. */
    fun withDetails(message: String, detail: String): String = if (detail.isBlank()) message else "$message\n\nDetails: $detail"

    fun nameTaken(name: String) = "This list already has \"$name\"."
    fun nameTakenByRemoved(name: String) = "A removed value is called \"$name\". Restore it instead, or pick another name."

    /** [name] is the name the owner typed, for the texts that quote it. */
    fun forCode(code: String, detail: String = "", name: String = ""): String = when {
        code == RepoCodes.LOGO_TOO_BIG -> LOGO_TOO_BIG
        code == RepoCodes.LOGO_TOO_SMALL -> LOGO_TOO_SMALL
        code == RepoCodes.LOGO_BAD -> LOGO_BAD
        code == RepoCodes.COLOUR_BAD -> COLOUR_BAD
        code == Codes.COMPANY_TOO_LONG -> COMPANY_TOO_LONG
        code == Codes.COMPANY_BAD_CHAR -> COMPANY_BAD_CHAR
        code == Codes.NAME_EMPTY -> NAME_EMPTY
        code == Codes.NAME_TOO_LONG -> NAME_TOO_LONG
        code == Codes.NAME_TAKEN -> nameTaken(name)
        code == RepoCodes.NAME_TAKEN_BY_REMOVED -> nameTakenByRemoved(name)
        code == RepoCodes.LAST_DAMAGE_VALUE -> LAST_DAMAGE_VALUE
        code == RepoCodes.LAST_AREA_VALUE -> LAST_AREA_VALUE
        code == RepoCodes.PHOTO_FOLDER_UNUSABLE -> PHOTO_FOLDER_UNUSABLE
        code == RepoCodes.PHOTO_LIMIT -> PHOTO_LIMIT
        code == RepoCodes.BACKUP_WRITE -> BACKUP_WRITE
        code == RepoCodes.BACKUP_NONE -> BACKUP_NONE
        code == RepoCodes.BACKUP_DAMAGED -> withDetails(BACKUP_DAMAGED, detail)
        code == RepoCodes.BACKUP_WONT_OPEN -> withDetails(BACKUP_WONT_OPEN, detail)
        code == RepoCodes.BACKUP_TOO_NEW -> BACKUP_TOO_NEW
        code == Photos.PHOTO_TOO_BIG || code == RepoCodes.PHOTO_BAD || code == RepoCodes.PHOTO_WRITE ||
            code == RepoCodes.CAMERA_CAPTURE -> PHOTO_NOT_SAVED
        code == Codes.PERSON_NAME_EMPTY -> PERSON_NAME_EMPTY
        code == Codes.PERSON_NAME_TOO_LONG -> PERSON_NAME_TOO_LONG
        code == Codes.PERSON_TITLE_TOO_LONG -> PERSON_TITLE_TOO_LONG
        code == Codes.PERSON_DOES_TOO_LONG -> PERSON_DOES_TOO_LONG
        code == Codes.PERSON_NAME_BAD_CHAR || code == Codes.PERSON_TITLE_BAD_CHAR || code == Codes.PERSON_DOES_BAD_CHAR -> PERSON_BAD_CHAR
        code == Codes.PHONE_BAD_CHAR -> PHONE_BAD_CHAR
        code == Codes.PHONE_TOO_SHORT -> PHONE_TOO_SHORT
        code == Codes.PHONE_TOO_LONG -> PHONE_TOO_LONG
        code == Codes.EMAIL_BAD -> EMAIL_BAD
        code == RepoCodes.BAD_LINK -> "Not a web link"
        code == RepoCodes.NOTE_EMPTY -> "Type a note first."
        code == Codes.NOTE_TOO_LONG -> "That note is too long (500 characters at most)."
        code == RepoCodes.PERSON_KIND_NOT_PICKED -> PERSON_KIND_NOT_PICKED
        code == Codes.REG_TAKEN -> REG_TAKEN
        code.startsWith("REG_") -> REG
        code.startsWith("MILEAGE_") -> MILEAGE
        code.startsWith("DATE_") -> DATE
        detail.isEmpty() -> code
        else -> "$code $detail"
    }
}
