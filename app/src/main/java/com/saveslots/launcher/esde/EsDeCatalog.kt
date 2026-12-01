package com.saveslots.launcher.esde

import android.content.ComponentName
import android.content.Context
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.util.zip.ZipFile

/** One child element of an ES-DE `<system>`, kept in order so the system can be re-serialized. */
data class EsDeElement(val tag: String, val attrs: Map<String, String>, val text: String)

data class EsDeCommand(val label: String?, val command: String) {
    /** ES-DE emulator name the command launches, e.g. "DRASTIC" from `%EMULATOR_DRASTIC%`. */
    val emulatorName: String? = EMULATOR_TOKEN.find(command)?.groupValues?.get(1)

    companion object {
        val EMULATOR_TOKEN = Regex("%EMULATOR_([A-Za-z0-9_-]+)%")
    }
}

data class EsDeSystem(val elements: List<EsDeElement>) {
    private fun value(tag: String) = elements.firstOrNull { it.tag == tag }?.text.orEmpty()
    val name get() = value("name")
    val fullName get() = value("fullname")
    val path get() = value("path")                      // e.g. %ROMPATH%/nds
    val extensions get() = value("extension").split(' ').filter { it.isNotBlank() }.map { it.lowercase() }.toSet()
    val commands get() = elements.filter { it.tag == "command" }.map { EsDeCommand(it.attrs["label"], it.text) }
}

/**
 * ES-DE's bundled emulator knowledge, read directly from the installed ES-DE APK
 * (`assets/systems/android/es_systems.xml` + `es_find_rules.xml`), so it stays current when
 * ES-DE updates. Any app can read another app's APK file.
 */
class EsDeCatalog(
    val systems: List<EsDeSystem>,
    /** Find-rule emulator name -> activities ES-DE tries, in order. */
    val findRules: Map<String, List<ComponentName>>
) {
    fun system(name: String) = systems.firstOrNull { it.name == name }

    companion object {
        const val ESDE_PACKAGE = "org.es_de.frontend"
        private const val ASSET_DIR = "assets/systems/android"

        fun load(context: Context): EsDeCatalog {
            val apk = context.packageManager.getApplicationInfo(ESDE_PACKAGE, 0).sourceDir
            return ZipFile(apk).use { zip ->
                fun open(name: String) = zip.getInputStream(
                    zip.getEntry("$ASSET_DIR/$name") ?: error("$name not found in ES-DE")
                )
                EsDeCatalog(
                    systems = open("es_systems.xml").use(::parseSystems),
                    findRules = open("es_find_rules.xml").use(::parseFindRules)
                )
            }
        }

        private fun parser(stream: InputStream) = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            setInput(stream, null)
        }

        private fun parseSystems(stream: InputStream): List<EsDeSystem> {
            val p = parser(stream)
            val systems = mutableListOf<EsDeSystem>()
            var elements: MutableList<EsDeElement>? = null
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType != XmlPullParser.START_TAG) {
                    if (p.eventType == XmlPullParser.END_TAG && p.name == "system") {
                        elements?.let { systems += EsDeSystem(it) }
                        elements = null
                    }
                    continue
                }
                if (p.name == "system") {
                    elements = mutableListOf()
                } else if (elements != null) {
                    val attrs = (0 until p.attributeCount).associate { p.getAttributeName(it) to p.getAttributeValue(it) }
                    elements += EsDeElement(p.name, attrs, p.nextText().trim())
                }
            }
            return systems
        }

        private fun parseFindRules(stream: InputStream): Map<String, List<ComponentName>> {
            val p = parser(stream)
            val rules = linkedMapOf<String, MutableList<ComponentName>>()
            var emulator: String? = null
            var ruleType: String? = null
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType != XmlPullParser.START_TAG) continue
                when (p.name) {
                    "emulator" -> emulator = p.getAttributeValue(null, "name")
                    "rule" -> ruleType = p.getAttributeValue(null, "type")
                    "entry" -> {
                        val text = p.nextText().trim()
                        if (emulator != null && ruleType == "androidpackage") {
                            ComponentName.unflattenFromString(text)?.let {
                                rules.getOrPut(emulator) { mutableListOf() } += it
                            }
                        }
                    }
                }
            }
            return rules
        }
    }
}
