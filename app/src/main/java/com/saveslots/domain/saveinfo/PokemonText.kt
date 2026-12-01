package com.saveslots.domain.saveinfo

/**
 * Trainer names in the games' own text encodings (international releases). Each decoder returns
 * null for an empty name or any character outside its table: a name that doesn't decode cleanly
 * is probably not where we're looking, so it isn't shown.
 */
internal object PokemonText {

    /** Gen 1/2: one byte per character, 0x50 ends. */
    fun gen12(data: ByteArray, o: Int, maxLength: Int): String? {
        val sb = StringBuilder()
        for (i in 0 until maxLength) {
            val b = data.u8(o + i)
            if (b == 0x50) break
            sb.append(GEN12[b] ?: return null)
        }
        return sb.toString().trim().ifEmpty { null }
    }

    /** Gen 3: one byte per character, 0xFF ends. */
    fun gen3(data: ByteArray, o: Int, maxLength: Int): String? {
        val sb = StringBuilder()
        for (i in 0 until maxLength) {
            val b = data.u8(o + i)
            if (b == 0xFF) break
            sb.append(GEN3[b] ?: return null)
        }
        return sb.toString().trim().ifEmpty { null }
    }

    /** Gen 4: 16-bit codes from the games' own table, 0xFFFF ends. */
    fun gen4(data: ByteArray, o: Int, maxLength: Int): String? {
        val sb = StringBuilder()
        for (i in 0 until maxLength) {
            val v = data.u16(o + 2 * i)
            if (v == 0xFFFF || v == 0) break
            val c = if (v == GEN4_SPACE) ' '
                else GEN4_LATIN.getOrNull(v - GEN4_LATIN_START)?.takeIf { it != '\u0000' } ?: return null
            sb.append(c)
        }
        return sb.toString().trim().ifEmpty { null }
    }

    /** Gen 5-7: UTF-16, 0xFFFF or 0 ends; two private-use gender symbols are mapped. */
    fun utf16(data: ByteArray, o: Int, maxLength: Int): String? {
        val sb = StringBuilder()
        for (i in 0 until maxLength) {
            val v = data.u16(o + 2 * i)
            if (v == 0xFFFF || v == 0) break
            val c = when (v) {
                0x246D, 0xE08E -> '♂'
                0x246E, 0xE08F -> '♀'
                else -> v.toChar()
            }
            if (Character.isISOControl(c) || Character.getType(c) == Character.PRIVATE_USE.toInt()) return null
            sb.append(c)
        }
        return sb.toString().trim().ifEmpty { null }
    }

    private val GEN12: Array<Char?> = arrayOfNulls<Char>(256).apply {
        for (i in 0..25) { this[0x80 + i] = 'A' + i; this[0xA0 + i] = 'a' + i }
        for (i in 0..9) this[0xF6 + i] = '0' + i
        "():;[]".forEachIndexed { i, c -> this[0x9A + i] = c }
        "àèéùÀÁÄÖÜäöüÈÉÌÍÑÒÓÙÚáìíñòóú".forEachIndexed { i, c -> this[0xBA + i] = c }
        this[0x7F] = ' '; this[0xE3] = '-'; this[0xE6] = '?'; this[0xE7] = '!'; this[0xE8] = '.'
        this[0xE9] = '&'; this[0xEF] = '♂'; this[0xF5] = '♀'; this[0xF1] = '×'; this[0xF2] = '.'
        this[0xF3] = '/'; this[0xF4] = ','; this[0xE0] = '\''
    }

    private val GEN3: Array<Char?> = arrayOfNulls<Char>(256).apply {
        this[0x00] = ' '
        for (i in 0..9) this[0xA1 + i] = '0' + i
        for (i in 0..25) { this[0xBB + i] = 'A' + i; this[0xD5 + i] = 'a' + i }
        "!?.-".forEachIndexed { i, c -> this[0xAB + i] = c }
        "“”‘'♂♀".forEachIndexed { i, c -> this[0xB1 + i] = c }
        this[0xB8] = ','; this[0xBA] = '/'; this[0xF0] = ':'
        "ÄÖÜäöü".forEachIndexed { i, c -> this[0xF1 + i] = c }
        "ÀÁÂÇÈÉÊËÌ".forEachIndexed { i, c -> this[0x01 + i] = c }
        "ÎÏÒÓÔŒÙÚÛÑßàá".forEachIndexed { i, c -> this[0x0B + i] = c }
        "çèéêëì".forEachIndexed { i, c -> this[0x19 + i] = c }
        "îïòóôœùúûñ".forEachIndexed { i, c -> this[0x20 + i] = c }
    }

    /** Gen 4 codes 0x121.. : digits, letters, accented letters and punctuation. */
    private const val GEN4_LATIN_START = 0x121
    private const val GEN4_SPACE = 0x1DE
    private const val GEN4_LATIN =
        "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyzÀ" +   // 121-15F
        "ÁÂÃÄÅÆÇÈÉÊËÌÍÎÏÐ" +                                                  // 160-16F
        "ÑÒÓÔÕÖ\u0000ØÙÚÛÜÝÞßà" +                                             // 170-17F
        "áâãäåæçèéêëìíîïð" +                                                  // 180-18F
        "ñòóôõö\u0000øùúûüýþÿŒ" +                                             // 190-19F
        "œŞşªº\u0000\u0000\u0000$¡¿!?,.\u0000" +                              // 1A0-1AF
        "･/‘'“”„«»()♂♀+-*" +                                                  // 1B0-1BF
        "#=&~:;"                                                              // 1C0-1C5
}
