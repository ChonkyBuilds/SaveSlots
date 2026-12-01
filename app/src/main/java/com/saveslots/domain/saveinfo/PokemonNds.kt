package com.saveslots.domain.saveinfo

/*
 * Gen 4 and 5 (DS): a 512 KB save. Game codes are the ROM header's (region letter ignored), so
 * randomized ROMs and hacks that keep the code are read like the original.
 */

private const val NDS_SAVE_SIZE = 0x80000

/**
 * Gen 4 (Diamond/Pearl, Platinum, HeartGold/SoulSilver): two partitions of 256 KB, each with a
 * "general" block ending in a footer (save counters, CRC-16). The newer valid copy wins.
 */
object PokemonGen4Reader : SaveInfoReader {
    private class Layout(
        val generalSize: Int, val footerSize: Int, val trainer: Int, val dex: Int, val kantoBadges: Boolean
    )

    private val DP = Layout(0xC100, 0x14, 0x64, 0x12DC, false)
    private val PT = Layout(0xCF2C, 0x14, 0x68, 0x1328, false)
    private val HGSS = Layout(0xF628, 0x10, 0x64, 0x12B8, true)

    private fun layoutFor(game: GameId) = when (game.code3) {
        "ADA", "APA" -> DP          // Diamond, Pearl
        "CPU" -> PT                 // Platinum
        "IPK", "IPG" -> HGSS        // HeartGold, SoulSilver
        else -> null
    }

    override fun accepts(game: GameId) = game.system == "nds" && layoutFor(game) != null

    override fun read(game: GameId, save: SaveFiles): SaveInfo? {
        val l = layoutFor(game) ?: return null
        return save.withSize(NDS_SAVE_SIZE).firstNotNullOfOrNull { d -> read(d, l) }
    }

    private fun read(d: ByteArray, l: Layout): SaveInfo? {
        // Newer first (major, then minor counter in the footer); fall back to the other copy.
        val copies = listOf(0, 0x40000).sortedWith(
            compareByDescending<Int> { d.u32(it + l.generalSize - 0x14) }.thenByDescending { d.u32(it + l.generalSize - 0x10) }
        )
        val g = copies.firstOrNull { base ->
            d.crc16Ccitt(base, l.generalSize - l.footerSize) == d.u16(base + l.generalSize - 2)
        } ?: return null
        val t = g + l.trainer
        val dex = g + l.dex
        val (seen, caught) = SaveInfo.dex(d.countFlags(dex + 0x44, 493), d.countFlags(dex + 4, 493), 493)
        val badges = d.u8(t + 0x1A).bits() + if (l.kantoBadges) d.u8(t + 0x1F).bits() else 0
        val max = if (l.kantoBadges) 16 else 8
        return SaveInfo(
            player = PokemonText.gen4(d, t, 8),
            playTime = PlayTime.of(d.u16(t + 0x22), d.u8(t + 0x24), d.u8(t + 0x25)),
            seen = seen, caught = caught,
            badges = SaveInfo.badges(badges, max), badgesMax = max,
            champion = if (d.u8(t + 0x1D) and 1 == 1) true else null   // "game clear" progress bit
        )
    }
}

/**
 * Gen 5 (Black/White, Black 2/White 2): one copy of each block, each with its own CRC-16 stored
 * right after it. A block that doesn't check out contributes nothing.
 */
object PokemonGen5Reader : SaveInfoReader {
    private class Block(val offset: Int, val length: Int, val checksum: Int)
    private class Layout(val trainer: Block, val misc: Block, val dex: Block)

    private val BW = Layout(Block(0x19400, 0x68, 0x1946A), Block(0x21200, 0xEC, 0x212EE), Block(0x21600, 0x4D4, 0x21AD6))
    private val B2W2 = Layout(Block(0x19400, 0xB0, 0x194B2), Block(0x21100, 0xF0, 0x211F2), Block(0x21400, 0x4DC, 0x218DE))

    private fun layoutFor(game: GameId) = when (game.code3) {
        "IRB", "IRA" -> BW          // Black, White
        "IRE", "IRD" -> B2W2        // Black 2, White 2
        else -> null
    }

    override fun accepts(game: GameId) = game.system == "nds" && layoutFor(game) != null

    override fun read(game: GameId, save: SaveFiles): SaveInfo? {
        val l = layoutFor(game) ?: return null
        return save.withSize(NDS_SAVE_SIZE).firstNotNullOfOrNull { d -> read(d, l) }
    }

    private fun ByteArray.valid(b: Block) = crc16Ccitt(b.offset, b.length) == u16(b.checksum)

    private fun read(d: ByteArray, l: Layout): SaveInfo? {
        if (!d.valid(l.trainer)) return null
        val t = l.trainer.offset
        var info = SaveInfo(
            player = PokemonText.utf16(d, t + 4, 8),
            playTime = PlayTime.of(d.u16(t + 0x24), d.u8(t + 0x26), d.u8(t + 0x27))
        )
        if (d.valid(l.misc)) info = info.copy(badges = SaveInfo.badges(d.u8(l.misc.offset + 4).bits(), 8), badgesMax = 8)
        if (d.valid(l.dex)) {
            val x = l.dex.offset
            val seenRegions = (0 until 4).map { x + 0x5C + it * 0x54 }   // male, female, shiny male, shiny female
            val (seen, caught) = SaveInfo.dex(d.countFlagsAny(seenRegions, 649), d.countFlags(x + 8, 649), 649)
            info = info.copy(seen = seen, caught = caught)
        }
        return info
    }
}
