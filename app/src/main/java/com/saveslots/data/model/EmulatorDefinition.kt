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
    val layouts: List<SaveLayout>,
    val cores: Map<String, String> = emptyMap(),  // libretro core file id -> folder name ({core})
    /** Apps this definition recognises (launch wizard), as "package/activity" components. */
    val apps: List<String> = emptyList()
) {
    fun supportsSystem(system: String) = "*" in systems || system in systems
    fun layout(id: String) = layouts.firstOrNull { it.id == id }

    /** The activity to start for [packageName] if this definition recognises the app. */
    fun componentFor(packageName: String): String? = apps.firstOrNull { it.substringBefore('/') == packageName }

    companion object {
        const val CORE_VAR = "{core}"
        private val CORE_FILE = Regex("""/cores/(\S+?)_libretro_android\.so""")

        /** The libretro core an ES-DE command loads ("gambatte" for .../cores/gambatte_libretro_android.so). */
        fun coreId(command: String): String? = CORE_FILE.find(command)?.groupValues?.get(1)
    }
}

data class SaveLayout(
    val id: String,
    val label: String,
    val base: String,               // may contain variables, e.g. {romDir}; {core} is resolved at setup
    val entries: List<SaveEntry>
) {
    /** True when the base folder differs per ROM, so there is no single folder to pick. */
    val isPerRom get() = '{' in base.replace(EmulatorDefinition.CORE_VAR, "")
}

data class SaveEntry(
    val isDir: Boolean,
    val path: String,               // relative to the layout base; may contain variables and `*` in the last segment
    val optionalLabel: String?      // non-null = user can switch it on/off (e.g. "Save states")
)
