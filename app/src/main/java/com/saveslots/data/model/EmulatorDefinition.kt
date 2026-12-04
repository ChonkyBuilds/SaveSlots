package com.saveslots.data.model

/**
 * Where an emulator family keeps its saves: SaveSlots' own knowledge, independent of any launcher.
 * Loaded from the XML files in `assets/emulators` (or the user override dir). The apps it covers
 * are named by Android package ([apps]), which is how every launcher's launch identifies them.
 *
 * A save is always a set of files and folders ([SaveEntry]) relative to a base folder; the
 * user picks one [SaveLayout] per platform and may relocate its base folder (Setup → Emulators).
 */
data class EmulatorDefinition(
    val id: String,
    val name: String,
    val systems: Set<String>,                 // platforms (ES-DE system names), or "*" for any
    val apps: List<EmulatorApp>,
    val layouts: List<SaveLayout>,
    val cores: Map<String, String> = emptyMap()   // libretro core file id -> folder name ({core})
) {
    fun supportsSystem(system: String) = "*" in systems || system in systems
    fun layout(id: String) = layouts.firstOrNull { it.id == id }
    fun app(packageName: String) = apps.firstOrNull { it.packageName == packageName }

    /** Each layout's base folder for [packageName]: the app's own default replaces the first single-folder one. */
    fun defaultBase(layout: SaveLayout, packageName: String): String {
        val own = app(packageName)?.base ?: return layout.base
        return if (layout == layouts.firstOrNull { !it.isPerRom }) own else layout.base
    }

    companion object {
        const val CORE_VAR = "{core}"
        private val CORE_FILE = Regex("""/cores/(\S+?)_libretro_android\.so""")

        /** The libretro core a launch names ("gambatte" for .../cores/gambatte_libretro_android.so). */
        fun coreId(text: String): String? = CORE_FILE.find(text)?.groupValues?.get(1)
    }
}

/**
 * An app a definition covers. [activity] (optional) is what to start when a launch doesn't say
 * (the launch wizard); [base] (optional) is this app's default save folder where it differs from
 * the definition's (e.g. Citra vs Azahar).
 */
data class EmulatorApp(val packageName: String, val activity: String? = null, val base: String? = null) {
    /** "package/activity" for [activity], or null. */
    val component: String? get() = activity?.let { if (it.startsWith(".")) "$packageName/$packageName$it" else "$packageName/$it" }
}

data class SaveLayout(
    val id: String,
    val label: String,
    val base: String,               // may contain variables, e.g. {romDir}; {core} is resolved at launch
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
