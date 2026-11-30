package com.streamlinemyjob.inspect.ui

import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.data.Promotion

/** The words of the phone book screens (designs/stage-3-phone-book.md 4.5, 4.9, choices 10 and 13). */
object PeopleText {
    fun kind(internal: Boolean) = if (internal) "Internal" else "External"

    fun count(n: Int) = if (n == 1) "1 person" else "$n people"

    fun jobs(n: Int) = if (n == 1) "1 job" else "$n jobs"

    /** Choice 13's line: [person] is now the default for [action]. */
    fun promotion(person: String, action: String) = "$person is now the default for $action."

    /** The delete dialog's lines (4.9): title, then the jobs line (when they do jobs), then one line per promotion, then the warning. */
    fun deleteTitle(name: String) = "Delete $name?"

    fun deleteJobs(names: List<String>) = "They will be taken off ${jobs(names.size)}: ${names.joinToString(", ")}."

    fun deletePromotion(person: String, action: String) = "$person becomes the default for $action."

    const val DELETE_WARNING = "This cannot be undone."

    /** The line under a person's name in the list: job title and what they do, joined by " · "; null when both are empty. */
    fun sub(jobTitle: String?, does: String?): String? =
        listOfNotNull(jobTitle, does).takeIf { it.isNotEmpty() }?.joinToString(" · ")

    /** The jobs of a contractor in the list: "(default)" after the ones they are default for. */
    fun jobsLine(actions: List<Pair<String, Boolean>>): String? =
        actions.takeIf { it.isNotEmpty() }?.joinToString(", ") { (name, default) -> if (default) "$name (default)" else name }

    /** Choice 13's lines for [promotions], looking names up through [container]. Run off the main thread. */
    fun promotionLines(container: AppContainer, promotions: List<Promotion>): List<String> {
        if (promotions.isEmpty()) return emptyList()
        val repository = container.repository()
        val actionNames = repository.whoDoesWhat().associate { it.actionId to it.name }
        return promotions.mapNotNull { p ->
            val person = repository.person(p.newDefaultPersonId) ?: return@mapNotNull null
            promotion(person.name, actionNames[p.actionId] ?: return@mapNotNull null)
        }
    }
}

/** The words of the import preview (4.6, 4.9). */
object ImportText {
    fun toAdd(n: Int) = "$n ${if (n == 1) "person" else "people"} to add"
    fun already(n: Int) = "$n already in the phone book"
    fun repeated(n: Int) = "$n repeated in this file"
    fun skipped(n: Int) = if (n == 1) "1 row skipped" else "$n rows skipped"
    fun unused(headings: List<String>) = "Columns not used: ${headings.joinToString(", ")}"
    fun encoding(windows: Boolean) = if (windows) "Read as Windows (Excel) text" else "Read as UTF-8"
    fun markAs(k: Int) = "Mark these $k ${if (k == 1) "person" else "people"} as:"
    fun confirm(n: Int) = "Import $n ${if (n == 1) "person" else "people"}"
    fun added(n: Int) = "$n ${if (n == 1) "person" else "people"} added."

    /** One skipped row's line: "Line 4: no name" (4.6). */
    fun skipRow(line: Int, problem: com.streamlinemyjob.inspect.core.Problem): String = "Line $line: " + when (problem.code) {
        com.streamlinemyjob.inspect.core.Codes.PERSON_NAME_EMPTY -> "no name"
        com.streamlinemyjob.inspect.core.Codes.PERSON_NAME_TOO_LONG -> "name is too long (${problem.detail} letters, the most is 60)"
        com.streamlinemyjob.inspect.core.Codes.PERSON_TITLE_TOO_LONG -> "job title is too long (${problem.detail} letters, the most is 60)"
        com.streamlinemyjob.inspect.core.Codes.PERSON_DOES_TOO_LONG -> "what they do is too long (${problem.detail} letters, the most is 200)"
        com.streamlinemyjob.inspect.core.Codes.PERSON_NAME_BAD_CHAR,
        com.streamlinemyjob.inspect.core.Codes.PERSON_TITLE_BAD_CHAR,
        com.streamlinemyjob.inspect.core.Codes.PERSON_DOES_BAD_CHAR -> "has a character that cannot be used"
        com.streamlinemyjob.inspect.core.Codes.PHONE_BAD_CHAR -> "phone number has a letter in it (${problem.detail})".takeIf { problem.detail.firstOrNull()?.isLetter() == true }
            ?: "phone number has a character that cannot be used (${problem.detail})"
        com.streamlinemyjob.inspect.core.Codes.PHONE_TOO_SHORT -> "phone number needs at least 3 digits"
        com.streamlinemyjob.inspect.core.Codes.PHONE_TOO_LONG -> "phone number is too long"
        com.streamlinemyjob.inspect.core.Codes.EMAIL_BAD -> "email address does not look right"
        com.streamlinemyjob.inspect.core.Codes.INTERNAL_BAD -> "Internal must be yes or no (${problem.detail})"
        else -> problem.toString()
    }
}

/** Lines left on the previous screen's saved state for it to show once (the promotions a delete or an edit made). */
const val NOTES_KEY = "notes"

/** The line the phone book shows once after an import ("<n> people added.", `people-imported`). */
const val IMPORTED_KEY = "imported"
