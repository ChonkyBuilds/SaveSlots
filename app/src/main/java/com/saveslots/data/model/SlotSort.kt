package com.saveslots.data.model

/** What the slot list is ordered by. */
enum class SortKey { Saved, Created, Name }

/** Slot list order, chosen in the picker's sort dialog and kept in DataStore for all games. */
data class SlotSort(val key: SortKey, val descending: Boolean) {

    /** Shown in the sort dialog (next to its icons) and read out by screen readers. */
    val label: String
        get() = when (key) {
            SortKey.Saved -> "Last saved, " + if (descending) "newest first" else "oldest first"
            SortKey.Created -> "Created, " + if (descending) "newest first" else "oldest first"
            SortKey.Name -> "Name, " + if (descending) "Z to A" else "A to Z"
        }

    fun serialize() = "${key.name},$descending"

    companion object {
        val DEFAULT = SlotSort(SortKey.Saved, descending = true)

        /** The dialog's choices, in display order: for dates newest first, for names A to Z. */
        val ALL = listOf(
            SlotSort(SortKey.Saved, true), SlotSort(SortKey.Saved, false),
            SlotSort(SortKey.Created, true), SlotSort(SortKey.Created, false),
            SlotSort(SortKey.Name, false), SlotSort(SortKey.Name, true)
        )

        fun parse(s: String?): SlotSort {
            val parts = s?.split(',') ?: return DEFAULT
            val key = SortKey.entries.firstOrNull { it.name == parts.getOrNull(0) } ?: return DEFAULT
            val desc = parts.getOrNull(1)?.toBooleanStrictOrNull() ?: return DEFAULT
            return SlotSort(key, desc)
        }
    }
}
