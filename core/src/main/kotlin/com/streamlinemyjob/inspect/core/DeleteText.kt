package com.streamlinemyjob.inspect.core

/**
 * The delete dialogs' words (designs/stage-2-camera.md 4.7, C8). Each says what the delete takes with it, photos included; with
 * 0 photos the photo clause is left out. Pure Kotlin, so the wording is tested on the JVM.
 */
object DeleteText {
    /** "1 photo", "3 photos". */
    fun photos(n: Int): String = count(n, "photo", "photos")

    /** "1 inspection", "7 inspections". */
    fun count(n: Int, one: String, many: String): String = "${Photos.withCommas(n)} ${if (n == 1) one else many}"

    /** Car (T12): "Delete this car?" with the text "This deletes <i> inspections, <f> findings and <p> photos." (or "... <i> inspections and <f> findings."). */
    const val VEHICLE_TITLE = "Delete this car?"

    /** Several cars at once (Cars list, hold to select): "Delete 3 cars?"; the body is [vehicleBody] over all of them. */
    fun vehiclesTitle(n: Int): String = "Delete ${count(n, "car", "cars")}?"

    fun vehicleBody(inspections: Int, findings: Int, photos: Int): String {
        val i = count(inspections, "inspection", "inspections")
        val f = count(findings, "finding", "findings")
        return if (photos == 0) "This deletes $i and $f." else "This deletes $i, $f and ${photos(photos)}."
    }

    /** Inspection: "Delete this inspection?" with "This deletes <f> findings and <p> photos." (or "This deletes <f> findings."). */
    const val INSPECTION_TITLE = "Delete this inspection?"

    fun inspectionBody(findings: Int, photos: Int): String {
        val f = count(findings, "finding", "findings")
        return if (photos == 0) "This deletes $f." else "This deletes $f and ${photos(photos)}."
    }

    /** Finding: "Delete this finding?" with "This deletes <p> photos." with photos, and no text with none. */
    const val FINDING_TITLE = "Delete this finding?"

    fun findingBody(photos: Int): String? = if (photos == 0) null else "This deletes ${photos(photos)}."

    /** Photo viewer (4.7). */
    const val PHOTO_TITLE = "Delete this photo?"
    const val PHOTO_BODY = "This cannot be undone."
    const val PHOTO_MISSING = "This photo's file is missing from the photo folder."
}
