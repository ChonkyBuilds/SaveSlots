package com.saveslots.data.model

/**
 * SaveSlots' platforms are ES-DE's system names (slot folders and game keys use them). Display
 * names for when no launcher integration provides one (ES-DE's catalog does).
 */
object Platforms {
    private val NAMES = mapOf(
        "3do" to "3DO Interactive Multiplayer",
        "atari2600" to "Atari 2600", "atari5200" to "Atari 5200", "atari7800" to "Atari 7800 ProSystem",
        "atarijaguar" to "Atari Jaguar", "atarilynx" to "Atari Lynx",
        "colecovision" to "ColecoVision", "dreamcast" to "Sega Dreamcast",
        "famicom" to "Nintendo Family Computer", "fds" to "Nintendo Famicom Disk System",
        "gamegear" to "Sega Game Gear", "gb" to "Nintendo Game Boy", "gba" to "Nintendo Game Boy Advance",
        "gbc" to "Nintendo Game Boy Color", "gc" to "Nintendo GameCube",
        "genesis" to "Sega Genesis", "intellivision" to "Intellivision",
        "mark3" to "Sega Mark III", "mastersystem" to "Sega Master System",
        "megacd" to "Sega Mega-CD", "megacdjp" to "Sega Mega-CD (Japan)",
        "megadrive" to "Sega Mega Drive", "megadrivejp" to "Sega Mega Drive (Japan)",
        "n3ds" to "Nintendo 3DS", "n64" to "Nintendo 64", "n64dd" to "Nintendo 64DD", "nds" to "Nintendo DS",
        "neogeo" to "SNK Neo Geo", "neogeocd" to "SNK Neo Geo CD",
        "nes" to "Nintendo Entertainment System", "ngp" to "Neo Geo Pocket", "ngpc" to "Neo Geo Pocket Color",
        "pcengine" to "NEC PC Engine", "pcenginecd" to "NEC PC Engine CD", "pcfx" to "NEC PC-FX",
        "pokemini" to "Nintendo Pokémon Mini", "ps2" to "Sony PlayStation 2", "psp" to "Sony PlayStation Portable",
        "psvita" to "Sony PlayStation Vita", "psx" to "Sony PlayStation",
        "satellaview" to "Nintendo Satellaview", "saturn" to "Sega Saturn", "saturnjp" to "Sega Saturn (Japan)",
        "sega32x" to "Sega 32X", "sega32xjp" to "Sega Super 32X", "sega32xna" to "Sega Genesis 32X",
        "segacd" to "Sega CD", "sfc" to "Nintendo Super Famicom", "sg-1000" to "Sega SG-1000",
        "sgb" to "Nintendo Super Game Boy", "snes" to "Nintendo SNES", "snesna" to "Nintendo SNES (North America)",
        "sufami" to "Bandai SuFami Turbo", "supergrafx" to "NEC SuperGrafx",
        "tg16" to "NEC TurboGrafx-16", "tg-cd" to "NEC TurboGrafx-CD",
        "virtualboy" to "Nintendo Virtual Boy", "wii" to "Nintendo Wii",
        "wonderswan" to "Bandai WonderSwan", "wonderswancolor" to "Bandai WonderSwan Color",
        "xbox" to "Microsoft Xbox"
    )

    fun displayName(platform: String): String = NAMES[platform] ?: platform

    /** Every platform this table names. */
    val all: Set<String> get() = NAMES.keys
}
