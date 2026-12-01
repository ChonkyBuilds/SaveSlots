package com.saveslots.domain.saveinfo

/*
 * Gen 1 (Red/Blue/Yellow) and Gen 2 (Gold/Silver/Crystal), international releases: a 32 KB
 * battery save. Offsets per PKHeX's documentation of the formats.
 */

private const val GB_SAVE_SIZE = 0x8000

/** A Pokémon GB/GBC title, but not a spin-off (Pinball, Trading Card Game, Puzzle …). */
private fun isMainSeriesGb(game: GameId): Boolean {
    val t = game.code ?: return false
    if (!(t.startsWith("POKEMON") || t.startsWith("PM_"))) return false
    return listOf("PINBALL", "PUZZLE", "CARD", "TCG").none { it in t }
}

private fun isGen2Title(t: String) = "GLD" in t || "SLV" in t || "CRYSTAL" in t || "_GOLD" in t || "_SILVER" in t

/**
 * Gen 1. The trainer block (name, Pokédex) and play time are at fixed offsets, but hacks often
 * enlarge the item bag that sits between the Pokédex and the money / rival / badges block (Yellow
 * Legacy: by 0x4E bytes), which moves that block and everything after it up to the Hall of Fame
 * count. So that block is located, not assumed: see [shiftAfterBag].
 */
object PokemonGen1Reader : SaveInfoReader {
    private const val NAME = 0x2598
    private const val DEX_CAUGHT = 0x25A3
    private const val DEX_SEEN = 0x25B6
    // In the original games; a hack's larger bag moves these by the same amount.
    private const val MONEY = 0x25F3              // 3 bytes, binary-coded decimal
    private const val RIVAL = 0x25F6
    private const val BADGES = 0x2602
    private const val TRAINER_ID = 0x2605
    private const val HALL_OF_FAME_COUNT = 0x284E
    private const val MAX_SHIFT = 0x180
    // Fixed (a separate area of the save).
    private const val PLAY_TIME = 0x2CED          // hours, "maxed" flag, minutes, seconds, frames
    private const val PARTY = 0x2F2C              // count, 7-byte species list, then 44-byte Pokémon
    private const val CHECKSUM = 0x3523           // ~(byte sum of NAME until CHECKSUM)

    override fun accepts(game: GameId) =
        !game.japanese && isMainSeriesGb(game) && !isGen2Title(game.code!!)

    override fun read(game: GameId, save: SaveFiles): SaveInfo? =
        save.withSize(GB_SAVE_SIZE).firstNotNullOfOrNull { d ->
            var sum = 0
            for (i in NAME until CHECKSUM) sum += d.u8(i)
            if ((sum.inv() and 0xFF) != d.u8(CHECKSUM)) return@firstNotNullOfOrNull null
            val (seen, caught) = SaveInfo.dex(d.countFlags(DEX_SEEN, 151), d.countFlags(DEX_CAUGHT, 151), 151)
            val s = shiftAfterBag(d)
            SaveInfo(
                player = PokemonText.gen12(d, NAME, 7),
                playTime = PlayTime.of(d.u8(PLAY_TIME), d.u8(PLAY_TIME + 2), d.u8(PLAY_TIME + 3), maxHours = 255),
                seen = seen, caught = caught,
                badges = s?.let { SaveInfo.badges(d.u8(BADGES + it).bits(), 8) }, badgesMax = s?.let { 8 },
                champion = s?.let { if (d.u8(HALL_OF_FAME_COUNT + it) in 1..50) true else null }
            )
        }

    /**
     * How far the money / rival / badges block sits from its original offset (0 in the original
     * games), or null if it can't be found. A candidate must hold the player's trainer ID (equal
     * to the original-trainer ID of the first party Pokémon, which is at a fixed offset), with
     * valid money digits and a rival name that decodes. No party: only the original offset is
     * accepted.
     */
    private fun shiftAfterBag(d: ByteArray): Int? {
        fun plausibleAt(s: Int) =
            (0 until 3).all { d.u8(MONEY + s + it).let { b -> b shr 4 <= 9 && b and 0xF <= 9 } } &&
                PokemonText.gen12(d, RIVAL + s, 7) != null
        val partyCount = d.u8(PARTY)
        if (partyCount !in 1..6) return 0.takeIf { plausibleAt(0) }
        val firstMonOt = d.u16be(PARTY + 8 + 0x0C)
        return (0..MAX_SHIFT).firstOrNull { s -> d.u16be(TRAINER_ID + s) == firstMonOt && plausibleAt(s) }
    }
}

object PokemonGen2Reader : SaveInfoReader {
    private class Layout(
        val playTime: Int, val badges: Int, val party: Int, val dexCaught: Int, val dexSeen: Int,
        val checksumEnd: Int, val checksum: Int
    )

    private val GOLD_SILVER = Layout(0x2053, 0x23E4, 0x288A, 0x2A4C, 0x2A6C, 0x2D68, 0x2D69)
    private val CRYSTAL = Layout(0x2052, 0x23E5, 0x2865, 0x2A27, 0x2A47, 0x2B82, 0x2D0D)
    private const val TRAINER = 0x2009           // checksummed from here; name at +2

    override fun accepts(game: GameId) = !game.japanese && isMainSeriesGb(game) && isGen2Title(game.code!!)

    override fun read(game: GameId, save: SaveFiles): SaveInfo? {
        val t = game.code!!
        // The title picks the layout; a hack with an odd title gets whichever checksum matches.
        val layouts = when {
            "CRYSTAL" in t -> listOf(CRYSTAL, GOLD_SILVER)
            else -> listOf(GOLD_SILVER, CRYSTAL)
        }
        return save.withSize(GB_SAVE_SIZE).firstNotNullOfOrNull { d ->
            layouts.firstOrNull { l ->
                var sum = 0
                for (i in TRAINER..l.checksumEnd) sum += d.u8(i)
                (sum and 0xFFFF) == d.u16(l.checksum)
            }?.let { l -> read(d, l) }
        }
    }

    private fun read(d: ByteArray, l: Layout): SaveInfo {
        // The Pokédex comes after the item pockets, which hacks may enlarge, moving it. The party
        // comes after them too: if its first Pokémon's original-trainer ID isn't the player's,
        // that part has moved and the Pokédex offsets can't be trusted. (Badges come before.)
        val partyCount = d.u8(l.party)
        val laterPartIntact = partyCount !in 1..6 || d.u16be(l.party + 8 + 6) == d.u16be(TRAINER)
        val (seen, caught) = if (!laterPartIntact) null to null
            else SaveInfo.dex(d.countFlags(l.dexSeen, 251), d.countFlags(l.dexCaught, 251), 251)
        val johto = d.u8(l.badges).bits()
        val kanto = d.u8(l.badges + 1).bits()
        return SaveInfo(
            player = PokemonText.gen12(d, TRAINER + 2, 7),
            playTime = PlayTime.of(d.u16be(l.playTime), d.u8(l.playTime + 2), d.u8(l.playTime + 3)),
            seen = seen, caught = caught,
            badges = SaveInfo.badges(johto + kanto, 16), badgesMax = 16,
            // Kanto opens only after the Elite Four, so any Kanto badge means champion.
            champion = if (kanto > 0) true else null
        )
    }
}
