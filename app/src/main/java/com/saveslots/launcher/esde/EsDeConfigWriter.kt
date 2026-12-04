package com.saveslots.launcher.esde

import android.content.ComponentName
import com.saveslots.data.db.LauncherProfileEntity
import com.saveslots.data.model.EmulatorDefinition
import com.saveslots.launcher.LaunchContract
import java.io.File

/**
 * Writes `ES-DE/custom_systems/es_systems.xml` and `es_find_rules.xml` so each profile appears
 * as a "SaveSlots: …" alternative emulator in ES-DE (see [label]).
 *
 * A custom `<system>` replaces ES-DE's bundled one entirely, so for systems the user hasn't
 * customized we write a full copy of the bundled entry marked [MARKER] (regenerated on every
 * write). Systems the user did customize are kept verbatim; only our commands are swapped.
 * Edits are done on the text so the user's formatting and comments survive.
 */
class EsDeConfigWriter {

    companion object {
        const val MARKER = "<!-- Managed by SaveSlots: regenerated on every write, manual edits are lost -->"
        // The launch contract's extras, filled in by ES-DE (%EXTRA_…%=…) in our commands.
        private const val EXTRA_PROFILE = LaunchContract.EXTRA_PROFILE
        private const val EXTRA_ROM_PATH = LaunchContract.EXTRA_ROM_PATH
        private const val EXTRA_LAUNCHER = LaunchContract.EXTRA_LAUNCHER
        /** Our launcher id, so launches say they came from ES-DE (see EsDeIntegration.id). */
        const val LAUNCHER_ID = "esde"
        private const val INDENT = "        "
        private val SYSTEM_BLOCK = Regex("""(?s)[ \t]*<system>.*?</system>[ \t]*\r?\n?""")
        private val SYSTEM_NAME = Regex("""<name>\s*(.*?)\s*</name>""")
        private val OUR_COMMAND = Regex("""[ \t]*<command[^>]*>[^<]*%EXTRA_$EXTRA_PROFILE%[^<]*</command>[ \t]*\r?\n?""")
        private val OUR_RULE = Regex("""(?s)[ \t]*<emulator name="SAVESLOTS">.*?</emulator>[ \t]*\r?\n?""")
        private const val BACKUP_SUFFIX = ".before-saveslots"
        private val WRITTEN_PROFILE = Regex("""%EXTRA_$EXTRA_PROFILE%=([^\s<]+)""")
        private val COMMAND = Regex("""<command[^>]*>(.*?)</command>""", RegexOption.DOT_MATCHES_ALL)
        private val OUR_EXTRA = Regex("""%EXTRA_($EXTRA_PROFILE|$EXTRA_ROM_PATH|$EXTRA_LAUNCHER)%=\S+""")
        private val LABELED_COMMAND = Regex("""<command\s+label="([^"]*)"[^>]*>(.*?)</command>""", RegexOption.DOT_MATCHES_ALL)

        /** The name ES-DE shows for a launch option: ES-DE's own name for the emulator, marked as ours. */
        fun label(sourceLabel: String) = "SaveSlots: $sourceLabel"

        /**
         * Each profile's label ([label] of its source), unique within its system (ES-DE tells
         * alternative emulators apart by label; a clash gets " 2", " 3"…).
         */
        fun labels(profiles: List<LauncherProfileEntity>): Map<String, String> = buildMap {
            for ((_, ps) in profiles.groupBy { it.platform }) {
                val used = mutableSetOf<String>()
                for (p in ps.sortedBy { it.id }) {
                    val base = label(p.sourceLabel.ifBlank { p.id.substringAfter('/') })
                    var l = base
                    var n = 2
                    while (!used.add(l)) l = "$base ${n++}"
                    put(p.id, l)
                }
            }
        }
    }

    /** [relabeled]: games / systems in ES-DE's gamelists whose chosen emulator was renamed along. */
    data class Result(val systemsFile: File, val systems: Int, val commands: Int, val backups: List<File>, val relabeled: Int)

    /** Whether [esdeDir] has our commands (false e.g. after pointing setup at another ES-DE folder). */
    fun isWritten(esdeDir: File): Boolean = runCatching {
        File(esdeDir, "custom_systems/es_systems.xml").readText().contains("%EMULATOR_SAVESLOTS%")
    }.getOrDefault(false)

    /**
     * Whether our commands are in the current form (an older SaveSlots wrote them without the
     * launcher id, or named them "saveslots_…").
     */
    fun isCurrent(esdeDir: File): Boolean = runCatching {
        val text = File(esdeDir, "custom_systems/es_systems.xml").readText()
        text.contains("%EXTRA_$EXTRA_LAUNCHER%") && !text.contains("label=\"saveslots_")
    }.getOrDefault(false)

    /**
     * The launch option ids SaveSlots' commands in [esdeDir]'s config name (e.g. "gbc/gambatte"),
     * each with its command as written (XML unescaped).
     */
    fun writtenCommands(esdeDir: File): Map<String, String> = runCatching {
        COMMAND.findAll(File(esdeDir, "custom_systems/es_systems.xml").readText()).mapNotNull { m ->
            val cmd = unescape(m.groupValues[1])
            WRITTEN_PROFILE.find(cmd)?.let { it.groupValues[1] to cmd }
        }.toMap()
    }.getOrDefault(emptyMap())

    /**
     * Whether [written] (from [writtenCommands]) launches what [p] would. An id alone isn't
     * enough: ids come from ES-DE's labels, so other installed apps or another ES-DE version can
     * give the same id to a different emulator (e.g. a standalone app's id going to a RetroArch
     * core). The same command once SaveSlots' own extras are left out (older writes had fewer of
     * them), or else the same libretro core, none for both being a standalone app (a system the
     * user customized keeps their own paths, so its command differs from ES-DE's bundled one).
     */
    fun sameLaunch(written: String, p: LauncherProfileEntity): Boolean {
        fun norm(c: String) = c.replace(OUR_EXTRA, " ").trim().split(Regex("""\s+""")).joinToString(" ")
        if (norm(written) == norm(esdeCommand(p))) return true
        return EmulatorDefinition.coreId(written) == EmulatorDefinition.coreId(p.command)
    }

    private fun unescape(s: String) =
        s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")

    fun write(esdeDir: File, catalog: EsDeCatalog, profiles: List<LauncherProfileEntity>): Result {
        val dir = File(esdeDir, "custom_systems").apply { mkdirs() }
        val backups = mutableListOf<File>()
        val bySystem = profiles.groupBy { it.platform }

        // --- es_systems.xml
        val systemsFile = File(dir, "es_systems.xml")
        val existing = if (systemsFile.exists()) systemsFile.readText() else ""
        backupOnce(systemsFile, "%EXTRA_$EXTRA_PROFILE%")?.let(backups::add)
        val oldLabels = writtenLabels(existing)

        val out = StringBuilder("<?xml version=\"1.0\"?>\n<systemList>\n")
        val written = mutableSetOf<String>()
        for (match in SYSTEM_BLOCK.findAll(existing)) {
            val block = match.value
            if (MARKER in block) continue                     // ours: regenerated below
            val name = SYSTEM_NAME.find(block)?.groupValues?.get(1) ?: continue
            val cleaned = block.replace(OUR_COMMAND, "")
            val ours = bySystem[name].orEmpty().map(::commandXml)
            out.append(insertBeforePlatform(cleaned, ours.joinToString("")))
            if (!cleaned.endsWith("\n")) out.append('\n')
            written += name
        }
        for ((system, ps) in bySystem) {
            if (system in written) continue
            val sys = catalog.system(system) ?: continue
            out.append(managedBlock(sys, ps))
            written += system
        }
        out.append("</systemList>\n")
        systemsFile.writeText(out.toString())

        // --- es_find_rules.xml
        val rulesFile = File(dir, "es_find_rules.xml")
        backupOnce(rulesFile, "name=\"SAVESLOTS\"")?.let(backups::add)
        val ourRule = """    <emulator name="SAVESLOTS">
        <rule type="androidpackage">
            <entry>com.saveslots/.MainActivity</entry>
        </rule>
    </emulator>
"""
        val rules = if (rulesFile.exists()) rulesFile.readText().replace(OUR_RULE, "") else ""
        rulesFile.writeText(
            if ("</ruleList>" in rules) rules.replace("</ruleList>", "$ourRule</ruleList>")
            else "<?xml version=\"1.0\"?>\n<ruleList>\n$ourRule</ruleList>\n"
        )

        // ES-DE remembers a chosen alternative emulator by its label: carry renamed ones along.
        // Old names: what this file had, and the "saveslots_<slug>" form older versions wrote
        // (checked on every write: ES-DE open meanwhile can save its gamelists with old names).
        var relabeled = 0
        for ((system, ps) in bySystem) {
            val renames = ps.flatMap { p ->
                setOfNotNull(oldLabels[p.id], "saveslots_" + p.id.substringAfter('/'))
                    .filter { it != p.label }.map { it to p.label }
            }
            if (renames.isNotEmpty()) relabeled += relabelGamelist(File(esdeDir, "gamelists/$system/gamelist.xml"), renames, backups)
        }

        return Result(systemsFile, bySystem.keys.count { it in written }, profiles.size, backups, relabeled)
    }

    /** Launch option id → the label its command has in [systemsXml] (as SaveSlots last wrote it). */
    internal fun writtenLabels(systemsXml: String): Map<String, String> =
        LABELED_COMMAND.findAll(systemsXml).mapNotNull { m ->
            WRITTEN_PROFILE.find(unescape(m.groupValues[2]))?.let { it.groupValues[1] to unescape(m.groupValues[1]) }
        }.toMap()

    /**
     * Renames chosen alternative emulators in one system's gamelist: per game `<altemulator>`,
     * for the whole system `<alternativeEmulator><label>`. The file is backed up the first time.
     * Returns how many references changed.
     */
    internal fun relabelGamelist(file: File, renames: List<Pair<String, String>>, backups: MutableList<File>): Int {
        if (!file.isFile) return 0
        val text = file.readText()
        var out = text
        var count = 0
        for ((old, new) in renames) {
            for (tag in listOf("altemulator", "label")) {
                val pattern = Regex("""(<$tag>\s*)${Regex.escape(escape(old))}(\s*</$tag>)""")
                count += pattern.findAll(out).count()
                out = pattern.replace(out) { m -> m.groupValues[1] + escape(new) + m.groupValues[2] }
            }
        }
        if (count == 0) return 0
        val backup = File(file.path + BACKUP_SUFFIX)
        if (!backup.exists()) backups += file.copyTo(backup)
        file.writeText(out)
        return count
    }

    /** The command ES-DE runs: the emulator's own command, retargeted at SaveSlots. */
    fun esdeCommand(p: LauncherProfileEntity): String {
        val pkg = ComponentName.unflattenFromString(p.targetComponent)?.packageName.orEmpty()
        return EsDeCommand.EMULATOR_TOKEN.replace(p.command, "%EMULATOR_SAVESLOTS%")
            // %ANDROIDPACKAGE% would otherwise resolve to SaveSlots' package (e.g. RetroArch core paths).
            .replace("%ANDROIDPACKAGE%", pkg) +
            " %EXTRA_$EXTRA_PROFILE%=${p.id} %EXTRA_$EXTRA_ROM_PATH%=%ROM% %EXTRA_$EXTRA_LAUNCHER%=$LAUNCHER_ID"
    }

    private fun commandXml(p: LauncherProfileEntity) =
        "$INDENT<command label=\"${escape(p.label, attr = true)}\">${escape(esdeCommand(p))}</command>\n"

    private fun managedBlock(sys: EsDeSystem, profiles: List<LauncherProfileEntity>): String {
        val lastCommand = sys.elements.indexOfLast { it.tag == "command" }
        val sb = StringBuilder("    <system>\n$INDENT$MARKER\n")
        sys.elements.forEachIndexed { i, e ->
            val attrs = e.attrs.entries.joinToString("") { (k, v) -> " $k=\"${escape(v, attr = true)}\"" }
            sb.append("$INDENT<${e.tag}$attrs>${escape(e.text)}</${e.tag}>\n")
            if (i == lastCommand) profiles.forEach { sb.append(commandXml(it)) }
        }
        return sb.append("    </system>\n").toString()
    }

    private fun insertBeforePlatform(block: String, commands: String): String {
        if (commands.isEmpty()) return block
        val at = Regex("""[ \t]*<platform>""").find(block)?.range?.first
            ?: Regex("""[ \t]*</system>""").find(block)!!.range.first
        return block.substring(0, at) + commands + block.substring(at)
    }

    /** Keep a copy of a user-made file the first time we modify it. */
    private fun backupOnce(file: File, ownMarker: String): File? {
        val backup = File(file.path + BACKUP_SUFFIX)
        if (!file.exists() || backup.exists() || ownMarker in file.readText()) return null
        return file.copyTo(backup)
    }

    private fun escape(s: String, attr: Boolean = false): String {
        val t = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return if (attr) t.replace("\"", "&quot;") else t
    }
}
