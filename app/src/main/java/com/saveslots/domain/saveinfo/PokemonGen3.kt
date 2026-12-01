package com.saveslots.domain.saveinfo

/**
 * Gen 3 (Ruby/Sapphire, Emerald, FireRed/LeafGreen): a 128 KB flash save holding two copies of
 * the game, each 14 sectors of 4 KB. Sectors are stored in rotating order; each ends with a
 * footer: section id (0xFF4), checksum (0xFF6), signature 0x08012025 (0xFF8), save counter (0xFFC).
 * The copy with the higher counter whose sectors all check out is the current one.
 * Section 0 ("small") holds the trainer info and Pokédex; sections 1-4 ("large") the event flags.
 */
object PokemonGen3Reader : SaveInfoReader {
    private const val SECTOR = 0x1000
    private const val SECTOR_DATA = 0xF80
    private const val SECTORS = 14
    private const val SIGNATURE = 0x08012025L

    /** Event flag array (offset in "large") and flag numbers, per game. */
    private class Flags(val array: Int, val firstBadge: Int, val hallOfFame: Int)

    private fun flagsFor(game: GameId): Flags? = when (game.code3) {
        "AXV", "AXP" -> Flags(0x1220, 0x807, 0x804)   // Ruby, Sapphire
        "BPE" -> Flags(0x1270, 0x867, 0x864)          // Emerald
        "BPR", "BPG" -> Flags(0x0EE0, 0x820, 0x82C)   // FireRed, LeafGreen
        else -> null                                  // a hack with its own code: no flags
    }

    /** Any GBA game: only real Gen 3 saves pass the sector checks (signature + checksums). */
    override fun accepts(game: GameId) = game.system == "gba"

    override fun read(game: GameId, save: SaveFiles): SaveInfo? =
        save.withSize(0x20000, 0x10000).firstNotNullOfOrNull { d -> read(game, d) }

    private fun read(game: GameId, d: ByteArray): SaveInfo? {
        val copies = listOf(0, 14 * SECTOR).filter { it + SECTORS * SECTOR <= d.size }
            .mapNotNull { base -> sectionsOf(d, base)?.let { base to it } }
        val (_, sections) = copies.maxByOrNull { (base, _) -> d.u32(base + 0xFFC) } ?: return null
        val small = sections[0]
        val large = (1..4).map { sections[it] }

        val (seen, caught) = SaveInfo.dex(d.countFlags(small + 0x5C, 386), d.countFlags(small + 0x28, 386), 386)
        val flags = flagsFor(game)
        fun flag(n: Int): Boolean {
            val byte = flags!!.array + (n shr 3)
            val sector = large[byte / SECTOR_DATA]
            return (d.u8(sector + byte % SECTOR_DATA) shr (n and 7)) and 1 == 1
        }
        return SaveInfo(
            player = if (game.japanese) null else PokemonText.gen3(d, small, 7),   // other table
            playTime = PlayTime.of(d.u16(small + 0xE), d.u8(small + 0x10), d.u8(small + 0x11)),
            seen = seen, caught = caught,
            badges = flags?.let { f -> SaveInfo.badges((0 until 8).count { flag(f.firstBadge + it) }, 8) },
            badgesMax = flags?.let { 8 },
            champion = flags?.let { if (flag(it.hallOfFame)) true else null }
        )
    }

    /** Offset of each section's data (index = section id) in one copy, or null if it doesn't check out. */
    private fun sectionsOf(d: ByteArray, base: Int): IntArray? {
        val found = IntArray(SECTORS) { -1 }
        for (i in 0 until SECTORS) {
            val s = base + i * SECTOR
            if (d.u32(s + 0xFF8) != SIGNATURE) return null
            val id = d.u16(s + 0xFF4)
            if (id >= SECTORS || found[id] >= 0) return null
            if (d.checksum32(s, SECTOR_DATA) != d.u16(s + 0xFF6)) return null
            found[id] = s
        }
        return found
    }
}
