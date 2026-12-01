package com.saveslots.domain.saveinfo

/**
 * Gen 6 (X/Y, Omega Ruby/Alpha Sapphire) and Gen 7 (Sun/Moon, Ultra Sun/Ultra Moon) on 3DS: the
 * decrypted "main" file in the title's save folder (Citra / Azahar keep it decrypted). Its exact
 * size identifies the game. A table at size - 0x200 holds each block's checksum
 * (at + 0x14 + id * 8 + 6): CRC-16/CCITT in Gen 6, an inverted reflected CRC-16 in Gen 7.
 * Gen 7 has no gym badges (island trials instead), so it shows none.
 */
object PokemonGen67Reader : SaveInfoReader {
    private class Block(val id: Int, val offset: Int, val length: Int)
    private class Layout(
        val size: Int, val gen7: Boolean,
        val status: Block, val nameAt: Int, val playTime: Block, val misc: Block?, val dex: Block,
        val dexSize: Int
    )

    private val XY = Layout(0x65600, false, Block(17, 0x14000, 0x170), 0x48, Block(6, 0x1800, 8),
        Block(11, 0x4200, 0x140), Block(20, 0x15000, 0x6A0), 721)
    private val ORAS = Layout(0x76000, false, Block(17, 0x14000, 0x170), 0x48, Block(6, 0x1800, 8),
        Block(11, 0x4200, 0x130), Block(20, 0x15000, 0x11CC), 721)
    private val SM = Layout(0x6BE00, true, Block(3, 0x1200, 0xC0), 0x38, Block(16, 0x40C00, 8),
        null, Block(6, 0x2A00, 0xF78), 802)
    private val USUM = Layout(0x6CC00, true, Block(3, 0x1400, 0xC0), 0x38, Block(16, 0x41000, 8),
        null, Block(6, 0x2C00, 0xF78), 807)
    private val ALL = listOf(XY, ORAS, SM, USUM)

    override fun accepts(game: GameId) = game.system == "n3ds"

    override fun read(game: GameId, save: SaveFiles): SaveInfo? =
        save.named("main").firstNotNullOfOrNull { d -> ALL.firstOrNull { it.size == d.size }?.let { read(d, it) } }

    private fun ByteArray.valid(l: Layout, b: Block): Boolean {
        val stored = u16(l.size - 0x200 + 0x14 + b.id * 8 + 6)
        val actual = if (l.gen7) crc16Gen7(b.offset, b.length) else crc16Ccitt(b.offset, b.length)
        return stored == actual
    }

    private fun read(d: ByteArray, l: Layout): SaveInfo? {
        if (!d.valid(l, l.status)) return null
        var info = SaveInfo(player = PokemonText.utf16(d, l.status.offset + l.nameAt, 13))
        if (d.valid(l, l.playTime)) {
            val p = l.playTime.offset
            info = info.copy(playTime = PlayTime.of(d.u16(p), d.u8(p + 2), d.u8(p + 3)))
        }
        l.misc?.takeIf { d.valid(l, it) }?.let { m ->
            info = info.copy(badges = SaveInfo.badges(d.u8(m.offset + 0xC).bits(), 8), badgesMax = 8)
        }
        if (d.valid(l, l.dex)) {
            val x = l.dex.offset
            // Gen 6: caught at 0x8, four seen regions of 0x60. Gen 7: caught at 0x88 (after a misc
            // area), four seen regions of 0x8C.
            val (caughtAt, seenAt, region) = if (l.gen7) Triple(0x88, 0xF0, 0x8C) else Triple(0x8, 0x68, 0x60)
            val seenRegions = (0 until 4).map { x + seenAt + it * region }
            val (seen, caught) = SaveInfo.dex(d.countFlagsAny(seenRegions, l.dexSize), d.countFlags(x + caughtAt, l.dexSize), l.dexSize)
            info = info.copy(seen = seen, caught = caught)
        }
        return info
    }
}
