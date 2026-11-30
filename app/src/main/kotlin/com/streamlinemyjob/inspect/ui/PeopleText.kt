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

/** Lines left on the previous screen's saved state for it to show once (the promotions a delete or an edit made). */
const val NOTES_KEY = "notes"
