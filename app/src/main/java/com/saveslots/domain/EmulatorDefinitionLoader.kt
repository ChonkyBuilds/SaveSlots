package com.saveslots.domain

import android.content.ComponentName
import android.content.Context
import android.util.Xml
import com.saveslots.data.model.EmulatorDefinition
import com.saveslots.data.model.SaveEntry
import com.saveslots.data.model.SaveLayout
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream

/** Loads save definitions: bundled assets first, then the user dir (same id overrides). */
class EmulatorDefinitionLoader(private val context: Context) {

    companion object {
        const val USER_DIR = "/storage/emulated/0/SaveSlots/emulators"
    }

    @Volatile private var cache: List<EmulatorDefinition>? = null

    fun all(): List<EmulatorDefinition> = cache ?: load().also { cache = it }

    fun get(id: String): EmulatorDefinition? = all().firstOrNull { it.id == id }

    /** Definition covering an ES-DE emulator name (e.g. "DRASTIC") on [system]. */
    fun forEsDeEmulator(esdeName: String, system: String): EmulatorDefinition? =
        all().firstOrNull { it.supportsSystem(system) && esdeName in it.esdeEmulators }

    fun invalidate() { cache = null }

    private fun load(): List<EmulatorDefinition> {
        val byId = linkedMapOf<String, EmulatorDefinition>()
        context.assets.list("emulators")?.filter { it.endsWith(".xml") }?.forEach { name ->
            runCatching { context.assets.open("emulators/$name").use(::parse) }
                .onSuccess { byId[it.id] = it }
        }
        File(USER_DIR).listFiles { f -> f.extension == "xml" }?.forEach { file ->
            runCatching { file.inputStream().use(::parse) }
                .onSuccess { byId[it.id] = it }
        }
        return byId.values.toList()
    }

    private fun parse(stream: InputStream): EmulatorDefinition {
        val p = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            setInput(stream, null)
        }
        var id = ""
        var name = ""
        var systems = emptySet<String>()
        val esde = linkedMapOf<String, String?>()
        val layouts = mutableListOf<SaveLayout>()
        val cores = linkedMapOf<String, String>()
        val apps = mutableListOf<String>()
        var layout: SaveLayout? = null

        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG) {
                fun attr(n: String): String? = p.getAttributeValue(null, n)
                when (p.name) {
                    "emulator" -> {
                        id = attr("id") ?: error("emulator without id")
                        name = attr("name") ?: id
                        systems = attr("systems").orEmpty().split(Regex("\\s+")).filter { it.isNotBlank() }.toSet()
                    }
                    "esde" -> attr("emulator")?.let { esde[it] = attr("base") }
                    "core" -> attr("file")?.let { file -> attr("name")?.let { cores[file] = it } }
                    // "package/.Activity" or "package/full.Activity", stored in full form.
                    "app" -> attr("component")?.let(ComponentName::unflattenFromString)?.let { apps += it.flattenToString() }
                    "layout" -> layout = SaveLayout(
                        id = attr("id") ?: "layout${layouts.size}",
                        label = attr("label") ?: "Default",
                        base = attr("base").orEmpty(),
                        entries = emptyList()
                    )
                    "file", "dir" -> layout = layout?.let {
                        it.copy(entries = it.entries + SaveEntry(
                            isDir = p.name == "dir",
                            path = attr("path") ?: error("${p.name} without path"),
                            optionalLabel = attr("optional")
                        ))
                    }
                }
            } else if (p.eventType == XmlPullParser.END_TAG && p.name == "layout") {
                layout?.let(layouts::add)
                layout = null
            }
        }
        return EmulatorDefinition(id, name, systems, esde, layouts, cores, apps)
    }
}
