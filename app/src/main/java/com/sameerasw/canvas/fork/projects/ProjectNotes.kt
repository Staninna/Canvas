package com.sameerasw.canvas.fork.projects

import androidx.annotation.Keep

/**
 * A project's notebook: a checklist (to do and materials), free notes, and a dated log of what
 * was done. Stored as JSON in [ProjectNotesEntity]. Every field has a default so Gson uses the
 * no-arg constructor and old or partial JSON still reads.
 */
@Keep
data class ProjectNotes(
    val checklist: List<CheckItem> = emptyList(),
    val text: String = "",
    val log: List<LogEntry> = emptyList()
) {
    /** Gson can leave fields null and lists with null entries: make it safe to use. */
    @Suppress("SENSELESS_COMPARISON", "USELESS_ELVIS")
    fun sanitized(): ProjectNotes = ProjectNotes(
        checklist = (checklist ?: emptyList()).filter { it != null }.map { it.copy(text = it.text ?: "") }
            .distinctBy { it.id },
        text = text ?: "",
        log = (log ?: emptyList()).filter { it != null }.map { it.copy(text = it.text ?: "") }.distinctBy { it.id }
    )

    val isEmpty: Boolean get() = checklist.isEmpty() && text.isBlank() && log.isEmpty()

    /** Items still to do. */
    val openCount: Int get() = checklist.count { !it.done }

    /** Open items first (in the order added), then done ones. */
    val sortedChecklist: List<CheckItem> get() = checklist.filter { !it.done } + checklist.filter { it.done }

    /** Newest first. */
    val sortedLog: List<LogEntry> get() = log.sortedByDescending { it.time }

    private fun nextId(): Long = maxOf(
        checklist.maxOfOrNull { it.id } ?: 0L,
        log.maxOfOrNull { it.id } ?: 0L
    ) + 1L

    /** Adds checklist items (blank lines and duplicates of open items are skipped). */
    fun plusItems(texts: List<String>): ProjectNotes {
        var id = nextId()
        val open = checklist.filter { !it.done }.map { it.text.trim().lowercase() }.toMutableSet()
        val added = texts.map { it.trim() }.filter { it.isNotEmpty() && open.add(it.lowercase()) }
            .map { CheckItem(id++, it) }
        return if (added.isEmpty()) this else copy(checklist = checklist + added)
    }

    fun toggled(id: Long): ProjectNotes = copy(checklist = checklist.map { if (it.id == id) it.copy(done = !it.done) else it })

    fun renamedItem(id: Long, text: String): ProjectNotes {
        val clean = text.trim()
        if (clean.isEmpty()) return this
        return copy(checklist = checklist.map { if (it.id == id) it.copy(text = clean) else it })
    }

    fun minusItem(id: Long): ProjectNotes = copy(checklist = checklist.filterNot { it.id == id })

    fun withoutDone(): ProjectNotes = copy(checklist = checklist.filterNot { it.done })

    fun plusLog(text: String, time: Long): ProjectNotes {
        val clean = text.trim()
        if (clean.isEmpty()) return this
        return copy(log = log + LogEntry(nextId(), time, clean))
    }

    fun minusLog(id: Long): ProjectNotes = copy(log = log.filterNot { it.id == id })

    /** Plain text for copying or sharing: checklist, notes, then the log. */
    fun toText(
        title: String,
        checklistTitle: String,
        notesTitle: String,
        logTitle: String,
        formatTime: (Long) -> String
    ): String = buildString {
        append(title).append('\n')
        if (checklist.isNotEmpty()) {
            append('\n').append(checklistTitle).append('\n')
            sortedChecklist.forEach { append(if (it.done) "[x] " else "[ ] ").append(it.text).append('\n') }
        }
        if (text.isNotBlank()) {
            append('\n').append(notesTitle).append('\n').append(text.trim()).append('\n')
        }
        if (log.isNotEmpty()) {
            append('\n').append(logTitle).append('\n')
            sortedLog.forEach { append(formatTime(it.time)).append(": ").append(it.text).append('\n') }
        }
    }.trimEnd()
}

@Keep
data class CheckItem(
    val id: Long = 0L,
    val text: String = "",
    val done: Boolean = false
)

@Keep
data class LogEntry(
    val id: Long = 0L,
    val time: Long = 0L,
    val text: String = ""
)
