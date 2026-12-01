package com.saveslots.domain.saveinfo

/* Little helpers for reading save files (all little-endian unless the name says otherwise). */

internal fun ByteArray.u8(o: Int): Int = this[o].toInt() and 0xFF
internal fun ByteArray.u16(o: Int): Int = u8(o) or (u8(o + 1) shl 8)
internal fun ByteArray.u16be(o: Int): Int = (u8(o) shl 8) or u8(o + 1)
internal fun ByteArray.u32(o: Int): Long = u16(o).toLong() or (u16(o + 2).toLong() shl 16)

/** Set bits among the first [bits] flags starting at byte [o] (flag n = byte n/8, bit n%8). */
internal fun ByteArray.countFlags(o: Int, bits: Int): Int =
    (0 until bits).count { n -> (u8(o + (n shr 3)) shr (n and 7)) and 1 == 1 }

/** Flags set in any of several same-sized regions (e.g. seen as male / female / shiny …). */
internal fun ByteArray.countFlagsAny(offsets: List<Int>, bits: Int): Int =
    (0 until bits).count { n -> offsets.any { o -> (u8(o + (n shr 3)) shr (n and 7)) and 1 == 1 } }

internal fun ByteArray.flag(o: Int, n: Int): Boolean = (u8(o + (n shr 3)) shr (n and 7)) and 1 == 1

internal fun Int.bits(): Int = Integer.bitCount(this and 0xFF)

/** CRC-16/CCITT as the DS games and Gen 6 compute it (initial 0xFFFF, no final xor). */
internal fun ByteArray.crc16Ccitt(o: Int, length: Int): Int {
    var top = 0xFF
    var bot = 0xFF
    for (i in o until o + length) {
        var x = (this[i].toInt() and 0xFF) xor top
        x = x xor (x shr 4)
        top = (bot xor (x shr 3) xor (x shl 4)) and 0xFF
        bot = (x xor (x shl 5)) and 0xFF
    }
    return (top shl 8) or bot
}

/** Gen 7's block checksum: reflected CRC-16 (polynomial 0xA001), initial 0xFFFF, inverted. */
internal fun ByteArray.crc16Gen7(o: Int, length: Int): Int {
    var crc = 0xFFFF
    for (i in o until o + length) crc = CRC_A001[(this[i].toInt() xor crc) and 0xFF] xor (crc shr 8)
    return crc.inv() and 0xFFFF
}

private val CRC_A001 = IntArray(256) { n ->
    var c = n
    repeat(8) { c = if (c and 1 != 0) (c shr 1) xor 0xA001 else c shr 1 }
    c
}

/** Gen 3 sector checksum: sum of 32-bit words, folded to 16 bits. */
internal fun ByteArray.checksum32(o: Int, length: Int): Int {
    var sum = 0L
    for (i in o until o + length step 4) sum = (sum + u32(i)) and 0xFFFFFFFFL
    return ((sum + (sum shr 16)) and 0xFFFF).toInt()
}
