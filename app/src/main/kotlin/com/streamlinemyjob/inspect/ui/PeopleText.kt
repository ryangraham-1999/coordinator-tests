package com.streamlinemyjob.inspect.ui

import androidx.annotation.PluralsRes
import com.streamlinemyjob.inspect.AppContainer
import com.streamlinemyjob.inspect.CoordinatorApp
import com.streamlinemyjob.inspect.R
import com.streamlinemyjob.inspect.data.Promotion

/** A count word from `res/values/strings.xml` ("1 person", "2 people"): the one place those words are edited. */
fun countWord(@PluralsRes id: Int, n: Int): String = CoordinatorApp.current.resources.getQuantityString(id, n, n)

/** The words of the phone book screens (designs/stage-3-phone-book.md 4.5, 4.9, choices 10 and 13). */
object PeopleText {
    fun kind(internal: Boolean) = if (internal) "Internal" else "External"

    fun count(n: Int) = countWord(R.plurals.people_count, n)

    fun jobs(n: Int) = countWord(R.plurals.jobs_count, n)

    /** Who does what: "<n> actions have no one yet". */
    fun noOne(n: Int) = countWord(R.plurals.actions_with_no_one, n)

    /** Choice 13's line: [person] is now the default for [action]. */
    fun promotion(person: String, action: String) = "$person is now the default for $action."

    /** The delete dialog's lines (4.9): title, then the jobs line (when they do jobs), then one line per promotion, then the warning. */
    fun deleteTitle(name: String) = "Delete $name?"

    fun deleteJobs(names: List<String>) = "They will be taken off ${jobs(names.size)}: ${names.joinToString(", ")}."

    fun deletePromotion(person: String, action: String) = "$person becomes the default for $action."

    const val DELETE_WARNING = "This cannot be undone."

    /** The label of the box the stored job title lives in: "Job title" for an Internal person, "Company name" for an External one (or when neither is picked yet). */
    fun titleLabel(internal: Boolean?): String = if (internal == true) "Job title" else "Company name"

    /** The line under a person's name in the list: the job title or company name; null when it is empty. */
    fun sub(jobTitle: String?, name: String? = null): String? =
        jobTitle?.takeIf { it.isNotEmpty() && (name == null || com.streamlinemyjob.inspect.core.Text.key(it) != com.streamlinemyjob.inspect.core.Text.key(name)) }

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
    fun toAdd(n: Int) = countWord(R.plurals.import_to_add, n)
    fun already(n: Int) = "$n already in the phone book"
    fun repeated(n: Int) = "$n repeated in this file"
    fun skipped(n: Int) = countWord(R.plurals.import_rows_skipped, n)
    fun unused(headings: List<String>) = "Columns not used: ${headings.joinToString(", ")}"
    fun encoding(windows: Boolean) = if (windows) "Read as Windows (Excel) text" else "Read as UTF-8"
    fun markAs(k: Int) = countWord(R.plurals.import_mark_as, k)
    fun confirm(n: Int) = countWord(R.plurals.import_confirm, n)
    fun added(n: Int) = countWord(R.plurals.import_added, n)

    /** One skipped row's line: "Line 4: no name" (4.6). */
    fun skipRow(line: Int, problem: com.streamlinemyjob.inspect.core.Problem): String = "Line $line: " + when (problem.code) {
        com.streamlinemyjob.inspect.core.Codes.PERSON_NAME_EMPTY -> "no name"
        com.streamlinemyjob.inspect.core.Codes.PERSON_NAME_TOO_LONG -> "name is too long (${problem.detail} letters, the most is 60)"
        com.streamlinemyjob.inspect.core.Codes.PERSON_TITLE_TOO_LONG -> "job title or company name is too long (${problem.detail} letters, the most is 60)"
        com.streamlinemyjob.inspect.core.Codes.PERSON_DOES_TOO_LONG -> "who answers is too long (${problem.detail} letters, the most is 200)"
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
