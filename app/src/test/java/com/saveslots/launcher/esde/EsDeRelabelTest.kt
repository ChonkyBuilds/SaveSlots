package com.saveslots.launcher.esde

import com.saveslots.data.db.LauncherProfileEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class EsDeRelabelTest {
    private val writer = EsDeConfigWriter()

    private fun profile(id: String, source: String) = LauncherProfileEntity(
        id = id, launcherId = "esde", platform = id.substringBefore('/'), label = "", sourceLabel = source,
        command = "", targetComponent = "a/.B", matchKind = "EXACT", savesLike = "a"
    )

    @Test fun labelsAreUniquePerSystem() {
        val l = EsDeConfigWriter.labels(listOf(
            profile("n3ds/azahar_standalone", "Azahar (Standalone)"),
            profile("n3ds/azahar", "Azahar"),
            profile("nds/x", "Same"), profile("nds/y", "Same"),
            profile("gb/x", "Same")
        ))
        assertEquals("SaveSlots: Azahar (Standalone)", l["n3ds/azahar_standalone"])
        assertEquals("SaveSlots: Azahar", l["n3ds/azahar"])
        assertEquals(setOf("SaveSlots: Same", "SaveSlots: Same 2"), setOf(l["nds/x"], l["nds/y"]))
        assertEquals("SaveSlots: Same", l["gb/x"])
    }

    @Test fun writtenLabelsByProfileId() {
        val xml = """
            <command label="RetroArch (Gambatte)">%EMULATOR_RETROARCH% %DATA%=%ROMSAF%</command>
            <command label="saveslots_gambatte">%EMULATOR_SAVESLOTS% %EXTRA_SS_PROFILE%=gbc/gambatte %EXTRA_ROM_PATH%=%ROM%</command>
            <command label="SaveSlots: A &amp; B">%EMULATOR_SAVESLOTS% %EXTRA_SS_PROFILE%=gbc/a_b</command>
        """
        assertEquals(mapOf("gbc/gambatte" to "saveslots_gambatte", "gbc/a_b" to "SaveSlots: A & B"), writer.writtenLabels(xml))
    }

    @Test fun gamelistReferencesRenamedAndBackedUp() {
        val dir = createTempDirectory().toFile()
        val file = File(dir, "gamelist.xml")
        val original = """<?xml version="1.0"?>
<alternativeEmulator>
	<label>saveslots_gambatte</label>
</alternativeEmulator>
<gameList>
	<game>
		<path>./a.gbc</path>
		<altemulator>saveslots_gambatte</altemulator>
	</game>
	<game>
		<path>./b.gbc</path>
		<altemulator>saveslots_gambatte_2</altemulator>
	</game>
</gameList>
"""
        file.writeText(original)
        val backups = mutableListOf<File>()
        val n = writer.relabelGamelist(file, listOf("saveslots_gambatte" to "SaveSlots: RetroArch (Gambatte) & \$1"), backups)
        assertEquals(2, n)
        val text = file.readText()
        assertTrue(text.contains("<label>SaveSlots: RetroArch (Gambatte) &amp; \$1</label>"))
        assertTrue(text.contains("<altemulator>SaveSlots: RetroArch (Gambatte) &amp; \$1</altemulator>"))
        assertTrue(text.contains("<altemulator>saveslots_gambatte_2</altemulator>"))   // another option: untouched
        assertEquals(original, File(file.path + ".before-saveslots").readText())
        assertEquals(1, backups.size)
        // Nothing left to rename: unchanged, no second backup.
        assertEquals(0, writer.relabelGamelist(file, listOf("saveslots_gambatte" to "x"), backups))
        dir.deleteRecursively()
    }
}
