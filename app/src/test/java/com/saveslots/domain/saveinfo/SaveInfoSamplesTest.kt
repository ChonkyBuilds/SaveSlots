package com.saveslots.domain.saveinfo

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Runs every save-info reader over real save files copied off a device, and prints what each
 * reports. Skipped unless SAVEINFO_SAMPLES names a folder of cases, each:
 *   system.txt   ES-DE system ("gb", "gba", "nds", "n3ds", …)
 *   rom.hdr      the ROM's first 512 bytes (not needed for n3ds)
 *   titleid.txt  3DS title ID in hex (n3ds only)
 *   save/        the save files, as a slot would store them
 *
 *   SAVEINFO_SAMPLES=/path/to/samples ./gradlew testDebugUnitTest --tests '*SaveInfoSamplesTest*' -i
 */
class SaveInfoSamplesTest {

    @Test
    fun printSamples() {
        val root = System.getenv("SAVEINFO_SAMPLES")?.let(::File)
        assumeTrue("SAVEINFO_SAMPLES not set", root?.isDirectory == true)
        for (case in root!!.listFiles { f -> f.isDirectory }!!.sortedBy { it.name }) {
            val system = File(case, "system.txt").readText().trim()
            val titleId = File(case, "titleid.txt").takeIf { it.isFile }?.readText()?.trim()?.toLong(16)
            val game = GameId.of(File(case, "rom.hdr"), system) { titleId }
            val save = SaveFiles(File(case, "save"))
            val result = SaveInfoReaders.ALL.filter { it.accepts(game) }.firstNotNullOfOrNull { reader ->
                reader.read(game, save)?.takeIf { !it.isEmpty }?.let { "${reader::class.simpleName}: ${it.summary()}" }
            }
            println("%-28s %-26s %s".format(case.name, "${game.code}", result ?: "(nothing)"))
        }
    }
}
