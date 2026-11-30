package com.saveslots.data.model

/**
 * Describes where an emulator family keeps its saves. Loaded from the XML files in `assets/emulators`
 * (or the user override dir). Launching is not described here — that comes from ES-DE.
 *
 * A save is always a set of files and folders ([SaveEntry]) relative to a base folder; the
 * user picks one [SaveLayout] and may relocate its base folder during setup.
 */
data class EmulatorDefinition(
    val id: String,
    val name: String,
    val systems: Set<String>,                 // ES-DE system names, or "*" for any
    val esdeEmulators: Map<String, String?>,  // ES-DE find-rule name -> default base override
    val layouts: List<SaveLayout>
) {
    fun supportsSystem(system: String) = "*" in systems || system in systems
    fun layout(id: String) = layouts.firstOrNull { it.id == id }
}

data class SaveLayout(
    val id: String,
    val label: String,
    val base: String,               // may contain variables, e.g. {romDir}
    val entries: List<SaveEntry>
) {
    /** True when the base folder differs per ROM, so there is no single folder to pick. */
    val isPerRom get() = '{' in base
}

data class SaveEntry(
    val isDir: Boolean,
    val path: String,               // relative to the layout base; may contain variables and `*` in the last segment
    val optionalLabel: String?      // non-null = user can switch it on/off (e.g. "Save states")
)
