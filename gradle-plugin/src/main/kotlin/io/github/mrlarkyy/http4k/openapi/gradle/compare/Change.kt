package io.github.mrlarkyy.http4k.openapi.gradle.compare

/** One difference between the baseline and the current document. */
internal data class Change(
    val severity: ChangeSeverity,
    /** JSON pointer of the place in the current document, or where it was in the baseline. */
    val pointer: String,
    val message: String,
    /** Why a change that would break no client by itself is breaking at this place, or `null` when nothing is to be added. */
    val reason: String? = null,
    /** The pointer that the reports name, see [ListedPointers]. */
    val listedAt: String = pointer,
) {
    /** Whether the change is about something that only the baseline has. */
    val isRemoval: Boolean get() = message.endsWith(" removed")

    /** Whether the change is about something that only the current document has. */
    val isAddition: Boolean get() = message.endsWith(" added")
}
