package com.saveslots.domain

import android.content.Context
import android.util.Log
import android.util.Xml
import com.saveslots.data.model.EmulatorApp
import com.saveslots.data.model.EmulatorDefinition
import com.saveslots.data.model.SaveEntry
import com.saveslots.data.model.SaveLayout
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream

/**
 * Loads save definitions: bundled assets first, then [userDir] (`{SaveSlots folder}/emulators`;
 * same id overrides). A definition that can't be read, or uses a variable no reader provides on
 * one of its platforms, is left out and listed in [problems] (shown in Setup → Emulators).
 */
class EmulatorDefinitionLoader(private val context: Context, private val userDir: () -> File) {

    private class Loaded(val definitions: List<EmulatorDefinition>, val problems: List<String>)

    @Volatile private var cache: Loaded? = null

    private fun loaded(): Loaded = cache ?: load().also { cache = it }

    fun all(): List<EmulatorDefinition> = loaded().definitions

    /** Why definitions were left out, one line each ("drastic.xml: …"). */
    fun problems(): List<String> = loaded().problems

    fun get(id: String): EmulatorDefinition? = all().firstOrNull { it.id == id }

    /** The definition covering the app [packageName] on [system], if any. */
    fun forPackage(packageName: String, system: String): EmulatorDefinition? =
        all().firstOrNull { it.supportsSystem(system) && it.app(packageName) != null }

    /** The definition covering [packageName] on any platform. */
    fun forPackage(packageName: String): EmulatorDefinition? = all().firstOrNull { it.app(packageName) != null }

    fun invalidate() { cache = null }

    private fun load(): Loaded {
        val byId = linkedMapOf<String, EmulatorDefinition>()
        val problems = mutableListOf<String>()
        fun add(name: String, open: () -> InputStream) {
            runCatching { open().use(::parse) }
                .mapCatching { it.also(::validate) }
                .onSuccess { byId[it.id] = it }
                .onFailure {
                    Log.e(TAG, "Save definition $name left out: ${it.message}")
                    problems += "$name: ${it.message}"
                }
        }
        context.assets.list("emulators")?.filter { it.endsWith(".xml") }?.sorted()?.forEach { name ->
            add(name) { context.assets.open("emulators/$name") }
        }
        userDir().listFiles { f -> f.extension == "xml" }?.sortedBy { it.name }?.forEach { file ->
            add(file.name) { file.inputStream() }
        }
        return Loaded(byId.values.toList(), problems)
    }

    /** Every `{variable}` must be provided on every platform the definition claims. */
    private fun validate(def: EmulatorDefinition) {
        val used = def.layouts.flatMap { l -> listOf(l.base) + l.entries.map { it.path } }
            .flatMap { RomIdentity.VARIABLE.findAll(it).map { m -> m.groupValues[1] } }.toSet()
        val platforms = if ("*" in def.systems) listOf("*") else def.systems.toList()
        for (system in platforms) {
            val available = if (system == "*") RomReaders.BUILT_IN + RomReaders.CORE else RomReaders.available(system)
            val unknown = used - available
            require(unknown.isEmpty()) {
                "${unknown.joinToString { "{$it}" }} can't be read for ${if (system == "*") "every platform" else system}"
            }
        }
        require(def.layouts.isNotEmpty()) { "no <layout>" }
    }

    private fun parse(stream: InputStream): EmulatorDefinition {
        val p = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            setInput(stream, null)
        }
        var id = ""
        var name = ""
        var systems = emptySet<String>()
        val layouts = mutableListOf<SaveLayout>()
        val cores = linkedMapOf<String, String>()
        val apps = mutableListOf<EmulatorApp>()
        var layout: SaveLayout? = null

        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG) {
                fun attr(n: String): String? = p.getAttributeValue(null, n)?.takeIf { it.isNotBlank() }
                when (p.name) {
                    "emulator" -> {
                        id = attr("id") ?: error("<emulator> without id")
                        name = attr("name") ?: id
                        systems = attr("systems").orEmpty().split(Regex("\\s+")).filter { it.isNotBlank() }.toSet()
                    }
                    "app" -> apps += EmulatorApp(
                        packageName = attr("package") ?: error("<app> without package"),
                        activity = attr("activity"),
                        base = attr("base")
                    )
                    "core" -> attr("file")?.let { file -> attr("name")?.let { cores[file] = it } }
                    "layout" -> layout = SaveLayout(
                        id = attr("id") ?: "layout${layouts.size}",
                        label = attr("label") ?: "Default",
                        base = attr("base").orEmpty(),
                        entries = emptyList()
                    )
                    "file", "dir" -> layout = layout?.let {
                        it.copy(entries = it.entries + SaveEntry(
                            isDir = p.name == "dir",
                            path = attr("path") ?: error("<${p.name}> without path"),
                            optionalLabel = attr("optional")
                        ))
                    }
                    "esde" -> error("<esde> is no longer supported: name apps by <app package=\"…\"/>")
                }
            } else if (p.eventType == XmlPullParser.END_TAG && p.name == "layout") {
                layout?.let(layouts::add)
                layout = null
            }
        }
        if (id.isEmpty()) error("no <emulator>")
        return EmulatorDefinition(id, name, systems, apps, layouts, cores)
    }

    private companion object {
        const val TAG = "SaveSlots"
    }
}
