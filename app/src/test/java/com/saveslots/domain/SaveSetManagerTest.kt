package com.saveslots.domain

import com.saveslots.data.model.EmulatorDefinition
import com.saveslots.data.model.SaveEntry
import com.saveslots.data.model.SaveLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Save locations and what a capture keeps when a slot changes emulator (JVM, temp folders only). */
class SaveSetManagerTest {

    @get:Rule val tmp = TemporaryFolder()
    private val sets = SaveSetManager()

    private fun strategy(id: String, base: String, vararg entries: SaveEntry): SaveStrategy {
        val layout = SaveLayout("l", "Layout", base, entries.toList())
        return SaveStrategy(EmulatorDefinition(id, id, setOf("nds"), emptyList(), listOf(layout)), layout, base, emptySet())
    }

    private fun file(path: String, optional: String? = null) = SaveEntry(false, path, optional)

    private fun rom(): RomIdentity {
        val f = File(tmp.root, "roms/Game.nds").apply { parentFile!!.mkdirs(); writeText("rom") }
        return RomIdentity(f, "nds")
    }

    private fun drastic() = strategy("drastic", File(tmp.root, "DraStic/backup").path,
        file("{romName}.dsv"), file("{romName}.sav"), file("../savestates/{romName}_*.dss", optional = "Save states"))

    private fun melonds() = strategy("melonds", "{romDir}", file("{romName}.sav"), file("{romName}.ml*", optional = "Save states"))

    @Test
    fun `each emulator's save is its own location`() {
        val r = rom()
        assertNotEquals(sets.location(drastic(), r), sets.location(melonds(), r))
        assertEquals(File(r.romFile.parentFile, "Game.sav").path, sets.location(melonds(), r))
    }

    @Test
    fun `optional entries don't change the location, the base folder does`() {
        val r = rom()
        val noStates = strategy("drastic", File(tmp.root, "DraStic/backup").path, file("{romName}.dsv"), file("{romName}.sav"))
        assertEquals(sets.location(noStates, r), sets.location(drastic(), r))
        val moved = strategy("drastic", File(tmp.root, "elsewhere").path, file("{romName}.dsv"), file("{romName}.sav"))
        assertNotEquals(sets.location(moved, r), sets.location(drastic(), r))
    }

    @Test
    fun `no strategy is one location per game`() = assertEquals("", sets.location(null, rom()))

    @Test
    fun `capture drops another format's entries but keeps the user's own files`() {
        val r = rom()
        val slot = File(tmp.root, "slot/save")
        // A melonDS slot: its .sav as entry 0, states as entry 1, plus a file the user added.
        File(r.romFile.parentFile, "Game.sav").writeText("melon")
        File(r.romFile.parentFile, "Game.ml1").writeText("state")
        val extra = File(tmp.root, "extra/notes.txt").apply { parentFile!!.mkdirs(); writeText("mine") }
        val custom = LiveEntry("cabc", false, extra)
        val melon = sets.resolve(melonds(), r).let { all -> all + custom }
        sets.capture(melon + sets.trackable(melonds(), r, com.saveslots.data.model.GameTracking())
            .filter { !it.tracked }.map { it.entry }, slot)
        assertEquals(setOf("0", "1", "cabc"), sets.storedKeys(slot))

        // Captured again with DraStic's entries, keeping only non-definition keys: melonDS's
        // entry 1 (states) must not survive as DraStic's entry 1 (its .sav).
        val dsBackup = File(tmp.root, "DraStic/backup").apply { mkdirs() }
        File(dsBackup, "Game.dsv").writeText("drastic")
        val ds = sets.resolve(drastic(), r).filter { it.key == "0" }   // only the .dsv tracked
        sets.capture(ds, slot, keep = { !SaveSetManager.isDefinitionKey(it) })
        assertEquals(setOf("0", "cabc"), sets.storedKeys(slot))
        assertEquals("drastic", File(slot, "0/Game.dsv").readText())
        assertEquals("mine", File(slot, "cabc/notes.txt").readText())
    }

    @Test
    fun `capture keeps untracked entries of the same format by default`() {
        val r = rom()
        val slot = File(tmp.root, "slot/save")
        File(r.romFile.parentFile, "Game.sav").writeText("v1")
        File(r.romFile.parentFile, "Game.ml1").writeText("state")
        val all = sets.trackable(melonds(), r, com.saveslots.data.model.GameTracking()).map { it.entry }
        sets.capture(all, slot)
        File(r.romFile.parentFile, "Game.sav").writeText("v2")
        sets.capture(all.filter { it.key == "0" }, slot)
        assertEquals(setOf("0", "1"), sets.storedKeys(slot))
        assertEquals("state", File(slot, "1/Game.ml1").readText())
    }

    @Test
    fun `hashHeld matches the capture's hash when everything held was tracked`() {
        val r = rom()
        val slot = File(tmp.root, "slot/save")
        File(r.romFile.parentFile, "Game.sav").writeText("data")
        val entries = sets.resolve(melonds(), r)
        val captured = sets.capture(entries, slot)
        assertEquals(captured, sets.hashHeld(slot))
        assertTrue(captured != null)
        assertFalse(sets.storedKeys(slot).isEmpty())
    }
}
