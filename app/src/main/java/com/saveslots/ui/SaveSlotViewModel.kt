package com.saveslots.ui

import android.app.Application
import android.graphics.drawable.BitmapDrawable
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import coil.imageLoader
import coil.request.ImageRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.saveslots.SaveSlotsApp
import com.saveslots.data.db.SaveSlotEntity
import com.saveslots.data.model.CustomEntry
import com.saveslots.data.model.GameInfo
import com.saveslots.data.model.GameTracking
import com.saveslots.data.model.LaunchRequest
import com.saveslots.data.model.SlotSort
import com.saveslots.data.model.SortKey
import com.saveslots.domain.CaptureMismatchException
import com.saveslots.domain.LiveEntry
import com.saveslots.domain.RomIdentity
import com.saveslots.domain.SaveSetManager
import com.saveslots.domain.SaveStrategy
import com.saveslots.launcher.LaunchTarget
import com.saveslots.launcher.LaunchTargets
import com.saveslots.domain.saveinfo.GameId
import com.saveslots.domain.saveinfo.InfoField
import com.saveslots.domain.saveinfo.SaveInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

data class SaveSlotUiState(
    val isLoading: Boolean = true,
    val loadProgress: Float = 0f,          // 0..1 while isLoading: how far opening the picker has got
    val loadStep: String = "Reading game info",   // what it's doing, under the progress bar
    val gameInfo: GameInfo? = null,
    val cover: ImageBitmap? = null,        // gameInfo's cover art, decoded (null: none or unreadable)
    val emulatorName: String? = null,
    val slots: List<SaveSlotUi> = emptyList(),   // in [sort] order
    val sort: SlotSort = SlotSort.DEFAULT,
    val pendingSlot: SaveSlotUi? = null,   // slot awaiting load confirmation
    val error: String? = null,
    val emulatorRunning: Boolean = false,  // load refused: the emulator still has a game open
    val isSwapping: Boolean = false,       // true while capture/restore is in progress
    val tracked: List<TrackedItemUi> = emptyList(),   // the game menu's list (see refreshTracked)
    val trackingNote: String? = null,      // result of the last game-menu change (added, refused, …)
    val infoFields: List<InfoFieldUi> = emptyList(),  // game menu: save-info fields to show / hide
    /** The game's slots track no files: ask which (see [NoSavesUi]); null = not shown. */
    val noSaves: NoSavesUi? = null
)

/**
 * Shown when nothing would go into this game's slots: SaveSlots doesn't know where the emulator
 * keeps this platform's saves (game-specific saves), or everything is unticked in the game menu.
 * [onLoad]: the user tried to load a slot (vs. the picker just opened).
 */
data class NoSavesUi(
    val reason: String,
    val suggestions: List<SuggestionUi>,
    val onLoad: Boolean,
    val note: String? = null,
    val busy: Boolean = false
)

/** A file or folder that looks like this game's save: named after the ROM, near it or where other games' saves are. */
data class SuggestionUi(val path: String, val name: String, val folder: String, val isDir: Boolean, val detail: String)

/** A save-info field in the game menu, shown in the slot list or not. */
data class InfoFieldUi(val field: InfoField, val label: String, val shown: Boolean)

/** One file / folder in the game menu: what SaveSlots puts in this game's slots. */
data class TrackedItemUi(
    val key: String,
    val name: String,                      // file name or pattern, or folder name
    val folder: String,                    // where it is
    val label: String?,                    // the definition's name for it, e.g. "Save states"
    val status: String,                    // what's there now, e.g. "1 file · 64 KB"
    val isDir: Boolean,
    val tracked: Boolean,
    val custom: Boolean                    // added by the user (removable) vs the emulator's
)

data class SaveSlotUi(
    val id: Long,
    val name: String,
    val createdAt: String,
    val lastModifiedAt: String,
    val isActive: Boolean,
    val hasSave: Boolean,            // false for new/empty slots
    val createdAtMs: Long,
    val savedAtMs: Long,             // meaningful only if hasSave
    val hash: String? = null,        // content hash: the save info cache key
    val info: String? = null,        // e.g. "RED · 12:34 · 45 caught / 120 seen · 5/8 badges"; "" = none
    /** "Saved with melonDS": only when another app stored it (null otherwise, the usual case). */
    val origin: String? = null,
    /** It holds another emulator's save format: this launch can't load it. */
    val incompatible: Boolean = false
)

sealed class SaveSlotEvent {
    data class LaunchEmulator(val targetComponent: String) : SaveSlotEvent()
}

class SaveSlotViewModel(app: Application) : AndroidViewModel(app) {

    private val container = app as SaveSlotsApp
    private val saveSets = container.saveSets
    private val repo = container.slotStore

    private val _state = MutableStateFlow(SaveSlotUiState())
    val state: StateFlow<SaveSlotUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<SaveSlotEvent>()
    val events: SharedFlow<SaveSlotEvent> = _events.asSharedFlow()

    private val fmt = SimpleDateFormat("MMM dd, yyyy  HH:mm", Locale.getDefault())

    // Set once by init(); a ViewModel outlives recompositions, so init runs only once.
    private var target: LaunchTarget? = null
    /** Where the app keeps this platform's saves; null: SaveSlots doesn't know (the game's picks only). */
    private var strategy: SaveStrategy? = null
    private var rom: RomIdentity? = null
    /** Where this launch's emulator keeps the game's save ([SaveSetManager.location]): whose active slot counts. */
    private var location = ""
    /** The launching app's own name (its label on the device), recorded in the slots it stores. */
    private var launchingApp = ""

    /** Serializes slot file work: the backup on open must not overlap a load, a delete, or setup moving the folder. */
    private val syncLock = repo.lock

    /** [t] is what the launch plays (resolved before); null with [problem]: show why it can't. */
    fun init(request: LaunchRequest, t: LaunchTarget?, problem: String?) {
        if (rom != null || initStarted) return
        initStarted = true
        viewModelScope.launch {
            if (t == null) {
                _state.update { it.copy(isLoading = false, error = problem ?: "Nothing to launch.") }
                return@launch
            }
            val r = RomIdentity(File(request.romPath), t.platform)
            // The app's setup for this platform (made from SaveSlots' guess the first time).
            val st = runCatching {
                withContext(Dispatchers.IO) {
                    val roms = r.romFile.parentFile?.listFiles { f -> f.isFile && f.extension.equals(r.romFile.extension, true) }
                        ?.take(50).orEmpty()
                    val setup = container.emulatorSetups.ensure(t.platform, t.packageName, t.savesLike, roms)
                    container.emulatorSetups.strategy(setup, LaunchTargets.coreOf(request))
                }
            }.getOrElse { e ->
                Log.e(TAG, "Emulator setup failed", e)
                _state.update { it.copy(isLoading = false, error = e.message ?: e.toString()) }
                return@launch
            }
            target = t; strategy = st; rom = r
            location = saveSets.location(st, r)
            launchingApp = container.installedApps.label(t.packageName).takeIf { it != t.packageName } ?: t.appLabel
            game = withContext(Dispatchers.IO) { container.saveInfo.identify(r.romFile, t.platform) { r.titleId } }
            hiddenInfo = repo.tracking(r.gameKey).hiddenInfo
                .mapNotNull { n -> InfoField.entries.firstOrNull { it.name == n } }.toSet()
            _state.update { it.copy(infoFields = infoFieldsUi(), loadProgress = 0.15f, loadStep = "Checking save slots") }

            // Everything the first screen shows is prepared before it appears (isLoading stays
            // true until the first slot list), so nothing pops in afterwards. In parallel:
            // the game's name and cover art from the launcher that called (ES-DE's gamelist /
            // media, …; else the ROM's file name), the cover decoded ready to draw…
            val meta = async {
                val info = container.launchers.metadata(r.romFile, t.platform, request.launcherId)
                info to info?.coverArtPath?.let { loadCover(it) }
            }
            // …and the slots: the slot folder is the source of truth, so update the database
            // from it, back up the live save (which can change the list), and read what each
            // slot's save says.
            val synced = syncFromFolder()
            _state.update { it.copy(loadProgress = 0.45f, loadStep = "Backing up the current save") }
            if (synced) backUpOnOpen()
            _state.update { it.copy(loadProgress = 0.7f, loadStep = "Reading save details") }
            runCatching { readInfo(repo.slotsForGame(r.gameKey).first().mapNotNull { it.contentHash?.let { h -> it.id to h } }) }
                .onFailure { Log.e(TAG, "Save info on open failed", it) }
            _state.update { it.copy(loadProgress = 0.85f, loadStep = "Loading cover art") }
            val (gameInfo, cover) = meta.await()
            _state.update { it.copy(gameInfo = gameInfo, cover = cover, emulatorName = t.appLabel, loadProgress = 1f) }

            runCatching { noSavesPrompt(onLoad = false) }.onFailure { Log.e(TAG, "Save suggestions failed", it) }
                .getOrNull()?.let { p -> _state.update { it.copy(noSaves = p) } }

            combine(repo.slotsForGame(r.gameKey), repo.activeFlow(r.gameKey, location), container.prefs.slotSort) { slots, active, sort ->
                sort to sorted(slots.map { it.toUi(isActive = it.id == active?.slotId) }, sort)
            }.onEach { (sort, slotUis) ->
                _state.update { it.copy(isLoading = false, slots = slotUis, sort = sort) }
                loadInfo(slotUis)
            }.launchIn(viewModelScope)

            // Setup (reachable from here) can switch to another SaveSlots folder: rebuild from that one.
            container.prefs.rootDir.distinctUntilChanged().drop(1)
                .onEach { if (syncFromFolder()) backUpOnOpen() }
                .launchIn(viewModelScope)
        }
    }

    /**
     * Update the database from this game's slot folder. False (error shown) if the folder can't be used.
     */
    private suspend fun syncFromFolder(): Boolean {
        val r = rom!!
        return runCatching {
            withContext(Dispatchers.IO) {
                syncLock.withLock {
                    val entries = saveSets.resolve(strategy, r, repo.tracking(r.gameKey))
                    repo.sync(r.gameKey) { saveDir, definition ->
                        if (incompatible(definition)) saveSets.hashHeld(saveDir) else saveSets.hashStored(entries, saveDir)
                    }
                }
            }
        }.onFailure { e ->
            Log.e(TAG, "Slot folder sync failed", e)
            _state.update { it.copy(error = e.message ?: e.toString()) }
        }.isSuccess
    }

    /**
     * Store the emulator's current save in the active slot as soon as the picker opens, so the
     * list (dates, empty or not) is accurate and the save is kept even if the user backs out.
     * Skipped while the emulator is running (its files may be stale or mid-write; loads are
     * refused then anyway). Loading captures again, which is a no-op if nothing changed.
     */
    private suspend fun backUpOnOpen() {
        if (emulatorRunning()) return
        runCatching {
            withContext(Dispatchers.IO) {
                syncLock.withLock { captureIfChanged(entries()) }
            }
        }.onFailure { e ->
            Log.e(TAG, "Backup on open failed", e)
            _state.update { it.copy(error = e.message ?: e.toString()) }
        }
    }

    private var initStarted = false

    /** True while [requestLoadSlot] checks the emulator, so repeated presses don't stack up. */
    private var checkingEmulator = false

    /**
     * Ask to load [slot]. The running-emulator check comes first, so a load that would be refused
     * never shows the confirmation dialog.
     */
    fun requestLoadSlot(slot: SaveSlotUi) {
        if (checkingEmulator) return
        checkingEmulator = true
        viewModelScope.launch {
            try {
                val noSaves = runCatching { noSavesPrompt(onLoad = true) }.getOrNull()
                val wrongFormat = repo.slot(slot.id)?.let { wrongFormatMessage(it) }
                if (wrongFormat != null) _state.update { it.copy(error = wrongFormat) }
                else if (noSaves != null) _state.update { it.copy(noSaves = noSaves) }
                else if (emulatorRunning()) _state.update { it.copy(emulatorRunning = true) }
                else _state.update { it.copy(pendingSlot = slot) }
            } finally {
                checkingEmulator = false
            }
        }
    }

    fun cancelLoad() = _state.update { it.copy(pendingSlot = null) }

    fun dismissEmulatorRunning() = _state.update { it.copy(emulatorRunning = false) }

    /**
     * Guard against a user mistake: an emulator left open (Home instead of quitting) still holds
     * its save in memory and may write it over the swapped one later. Loads are refused while it
     * is, touching nothing; the user quits the game and loads again. False if we can't tell.
     */
    private suspend fun emulatorRunning(): Boolean {
        val t = target ?: return false
        return withContext(Dispatchers.IO) {
            container.emulatorLauncher.isRunning(getApplication(), t.targetComponent)
        } == true
    }

    fun confirmLoadSlot() {
        val target = _state.value.pendingSlot ?: return
        val t = this.target ?: return
        viewModelScope.launch {
            _state.update { it.copy(isSwapping = true, pendingSlot = null) }
            try {
                // Checked again right before touching files, in case it was started meanwhile.
                if (emulatorRunning()) {
                    _state.update { it.copy(isSwapping = false, emulatorRunning = true) }
                    return@launch
                }
                withContext(Dispatchers.IO) { syncLock.withLock { syncAndSwap(target.id) } }
                delay(container.prefs.launchDelayMs.first().toLong())
                _events.emit(SaveSlotEvent.LaunchEmulator(t.targetComponent))
            } catch (e: Exception) {
                Log.e(TAG, "Slot swap failed", e)
                _state.update { it.copy(isSwapping = false, error = e.message ?: e.toString()) }
            }
        }
    }

    /**
     * Store the emulator's current ("live") save if it isn't stored yet, so it's never overwritten
     * without a copy. Which slot it belongs to is this device's record for this live location
     * ([ActiveSlotEntity]: each emulator keeps its own copy of the save): the active slot, plus
     * what that slot held when this location last stored or loaded it. The slot itself can have
     * changed since: on another device (synced slot folder), or from another emulator here.
     * Comparing the three hashes (live, slot now, slot then):
     * - live == slot now: already stored.
     * - slot unchanged since: played here → store into the active slot. No record of a slot that
     *   has content counts as changed (unknown history: never overwrite it).
     * - slot changed elsewhere, live unchanged: not played here, the other copy is newer
     *   → store nothing (loading the slot brings the newer save here).
     * - both changed: a conflict → store the live save in a new slot "<name> (<app>, <time>)",
     *   which becomes active; the other version stays in the original slot.
     * With no active slot, a slot holding exactly this save (in this emulator's format) becomes
     * active; else the save goes into a new active slot: "Default save" for a game with no slots
     * yet, else "Recovered …".
     * Returns the slot whose stored copy best stands for the live save (null if there is no live
     * save) and the live hash.
     */
    private suspend fun captureIfChanged(entries: List<LiveEntry>): Pair<Long?, String?> {
        val key = rom!!.gameKey
        val live = saveSets.hashLive(entries) ?: return null to null
        val record = repo.active(key, location)
        val active = record?.let { repo.slot(it.slotId) }
        val then = record?.hash

        if (active != null) {
            when {
                active.contentHash == live -> {
                    if (then != live) repo.setActiveSlot(key, location, active.id, live)
                    return active.id to live
                }
                // Unchanged since this device last stored/loaded it. Includes an empty slot loaded
                // here and still empty (both null). A slot with content but no record isn't
                // assumed unchanged: it may hold another device's newer save, so it falls through
                // to the conflict case and nothing is overwritten.
                active.contentHash == then ->
                    return active.id to captureInto(entries, active.id)
                live == then -> {
                    Log.e(TAG, "Slot ${active.id} of $key was updated elsewhere (another device or emulator); nothing to store")
                    return active.id to live
                }
                else -> {
                    val id = repo.createSlot(key, "${active.slotName} ($launchingApp, ${fmt.format(Date())})")
                    Log.e(TAG, "Slot ${active.id} of $key changed here and elsewhere; keeping both")
                    return id to captureInto(entries, id)
                }
            }
        }
        // No active slot (first time here, or after switching slot folders): a slot already
        // holding exactly this save owns it, rather than storing a duplicate.
        repo.slotsNow(key).firstOrNull { it.contentHash == live && !incompatible(it.definitionId) }?.let { same ->
            repo.setActiveSlot(key, location, same.id, live)
            return same.id to live
        }
        val id = repo.createSlot(key,
            if (repo.slotsNow(key).isEmpty()) "Default save" else "Recovered ${fmt.format(Date())}")
        return id to captureInto(entries, id)
    }

    /**
     * Store the live save in [slotId] and make it this location's active slot, recording whose
     * files it now holds (this emulator's definition, if any of its entries are in it). Returns the hash.
     */
    private suspend fun captureInto(entries: List<LiveEntry>, slotId: Long): String? {
        val key = rom!!.gameKey
        val (hash, savedAt) = captureVerified(entries, key, slotId)
        val holdsDefinitionFiles = saveSets.storedKeys(repo.saveDir(key, slotId)).any(SaveSetManager::isDefinitionKey)
        repo.setSlotContent(slotId, hash, savedAt,
            definitionId = strategy?.definition?.id?.takeIf { holdsDefinitionFiles },
            appPackage = target?.packageName, appName = launchingApp)
        repo.setActiveSlot(key, location, slotId, hash)
        Log.e(TAG, "Captured live save of $key into slot $slotId")
        return hash
    }

    /**
     * 1. Capture the live save if it changed ([captureIfChanged]).
     * 2. Swap: write the target slot to the live location (an empty slot clears it).
     * Both steps are verified by hash and throw (so nothing is launched) if the copy doesn't match.
     */
    private suspend fun syncAndSwap(targetId: Long) {
        val key = rom!!.gameKey
        val entries = entries()
        val (liveOwner, live) = captureIfChanged(entries)

        val target = repo.slot(targetId) ?: error("Slot no longer exists")
        wrongFormatMessage(target)?.let { error(it) }
        if (target.contentHash != live) {
            try {
                restoreVerified(entries, key, target.id)
            } catch (e: Exception) {
                // Put the previous save back; otherwise the half-written files would be captured
                // into the active slot at the next launch, replacing its good copy.
                liveOwner?.let { owner -> runCatching { saveSets.restore(entries, repo.saveDir(key, owner)) } }
                throw e
            }
            Log.e(TAG, "Restored slot ${target.id} (${target.slotName}) of $key")
        }
        repo.setActiveSlot(key, location, target.id, target.contentHash)
    }

    /**
     * A slot holding [definitionId]'s files can't be loaded by this launch's emulator: it keeps
     * them elsewhere, under other names, often in another format (DraStic's .dsv vs melonDS's
     * .sav). Null [definitionId] (empty, or only the user's own files) loads anywhere.
     */
    private fun incompatible(definitionId: String?) =
        definitionId != null && definitionId != strategy?.definition?.id

    /** Why [slot] can't be loaded here, or null if it can. */
    private fun wrongFormatMessage(slot: SaveSlotEntity): String? {
        if (!incompatible(slot.definitionId)) return null
        val other = slot.appName ?: slot.appPackage ?: "another emulator"
        return "“${slot.slotName}” holds $other's save files, which $launchingApp can't use. " +
            "Launch the game with $other to load it, or pick another slot."
    }

    /**
     * Capture, checking the copy matches the live save as it was just before (the slot is only
     * replaced if it does). A mismatch means something wrote to the save meanwhile (an emulator
     * still running); try once more, then give up.
     */
    private suspend fun captureVerified(entries: List<LiveEntry>, key: String, slotId: Long): Pair<String?, Long?> {
        // A slot in another definition's format (the app's setup changed since): its definition
        // entries mean nothing now, so only the user's own files are kept from it.
        val keep: (String) -> Boolean =
            if (incompatible(repo.slot(slotId)?.definitionId)) { k -> !SaveSetManager.isDefinitionKey(k) } else { _ -> true }
        repeat(ATTEMPTS) { attempt ->
            val before = saveSets.hashLive(entries)
            val savedAt = saveSets.liveModifiedAt(entries)
            try {
                return saveSets.capture(entries, repo.saveDir(key, slotId), accept = { it == before }, keep = keep) to savedAt
            } catch (e: CaptureMismatchException) {
                Log.e(TAG, "Capture of $key into slot $slotId didn't match the live save (attempt ${attempt + 1})")
            }
        }
        throw IllegalStateException("The save files kept changing while being backed up. " +
            "Is ${target?.appLabel ?: "the emulator"} still running? Quit it and try again.")
    }

    /**
     * Restore, then check the live save now hashes the same as the slot's stored copy. Only the
     * entries the slot holds are written and checked; the others are left alone.
     */
    private suspend fun restoreVerified(entries: List<LiveEntry>, key: String, slotId: Long) {
        val stored = repo.saveDir(key, slotId)
        val held = saveSets.held(entries, stored)
        val expected = saveSets.hashStored(held, stored)
        repeat(ATTEMPTS) { attempt ->
            saveSets.restore(entries, stored)
            if (saveSets.hashLive(held) == expected) return
            Log.e(TAG, "Restore of slot $slotId of $key didn't verify (attempt ${attempt + 1})")
        }
        throw IllegalStateException("Couldn't write the slot's save files correctly, so the game " +
            "wasn't started. Is ${target?.appLabel ?: "the emulator"} still running? Quit it and try again.")
    }

    fun createSlot(name: String) {
        val r = rom ?: return
        slotChange { repo.createSlot(r.gameKey, name.ifBlank { "Slot ${_state.value.slots.size + 1}" }) }
    }

    fun renameSlot(slot: SaveSlotUi, newName: String) {
        if (rom == null) return
        slotChange { repo.renameSlot(slot.id, newName) }
    }

    fun deleteSlot(slot: SaveSlotUi) {
        if (rom == null) return
        slotChange { repo.deleteSlot(slot.id) }
    }

    /** Slot changes write files in the slot folder: off the main thread, one at a time, errors shown. */
    private fun slotChange(change: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { syncLock.withLock { change() } } }
                .onFailure { e ->
                    Log.e(TAG, "Slot change failed", e)
                    _state.update { it.copy(error = e.message ?: e.toString()) }
                }
        }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    // ---- game menu: what this game's slots track -----------------------------------------------

    /** The entries loads and saves work on: the emulator's, adjusted by this game's tracking. */
    private suspend fun entries(): List<LiveEntry> =
        saveSets.resolve(strategy, rom!!, repo.tracking(rom!!.gameKey))

    /** Rebuild the game menu's list from the tracking settings and what's on disk now. */
    fun refreshTracked() {
        val r = rom ?: return
        val st = strategy
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    saveSets.trackable(st, r, repo.tracking(r.gameKey)).map { t ->
                        val e = t.entry
                        TrackedItemUi(
                            key = e.key, name = e.file.name, folder = e.file.parent.orEmpty(), label = t.label,
                            status = describeLive(e), isDir = e.isDir, tracked = t.tracked, custom = t.custom != null
                        )
                    }
                }
            }.onSuccess { list -> _state.update { it.copy(tracked = list) } }
                .onFailure { e -> _state.update { it.copy(tracked = emptyList(), trackingNote = e.message ?: e.toString()) } }
        }
    }

    private fun describeLive(e: LiveEntry): String {
        val files = e.liveFiles()
        if (files.isEmpty()) return when {
            e.isDir -> "Empty or not there yet"
            '*' in e.file.name -> "No matching files yet"
            else -> "Not there yet"
        }
        val bytes = files.values.sumOf { it.length() }
        val size = when {
            bytes >= 1 shl 20 -> "%.1f MB".format(bytes / 1048576.0)
            bytes >= 1024 -> "${bytes / 1024} KB"
            else -> "$bytes bytes"
        }
        return "${files.size} file${if (files.size == 1) "" else "s"} · $size"
    }

    fun showTrackingNote(text: String?) = _state.update { it.copy(trackingNote = text) }

    /** The game menu opens: fresh list, no leftover message. */
    fun openGameMenu() { showTrackingNote(null); refreshTracked() }

    /** Switch one of the emulator's entries on or off for this game. */
    fun setTracked(key: String, on: Boolean) {
        val st = strategy ?: return
        val index = key.toIntOrNull() ?: return
        val entry = st.layout.entries.getOrNull(index) ?: return
        val default = entry.optionalLabel == null || index in st.enabledOptional
        val k = GameTracking.overrideKey(st.definition.id, index)
        changeTracking(null) { t -> t.copy(overrides = if (on == default) t.overrides - k else t.overrides + (k to on)) }
    }

    fun removeCustom(key: String) =
        changeTracking("Stopped tracking it. Slots keep the copies they already have.") { t ->
            t.copy(custom = t.custom.filterNot { it.key == key })
        }

    /** Track a file or folder picked by the user, unless it would clash with something. */
    fun addCustom(path: String, isDir: Boolean) {
        viewModelScope.launch {
            val problem = customProblem(path, isDir) ?: return@launch
            _state.update { it.copy(trackingNote = problem) }
        }
    }

    /** Adds [path] to this game's tracking; returns why not, or null when added. */
    private suspend fun customProblem(path: String, isDir: Boolean): String? {
        val r = rom ?: return "Nothing to track for."
        val st = strategy
        val problem = withContext(Dispatchers.IO) {
            val f = File(path).normalize()
            val tracking = repo.tracking(r.gameKey)
            val others = runCatching { saveSets.trackable(st, r, tracking) }.getOrDefault(emptyList())
            val root = repo.root().normalize().path
            when {
                !f.exists() -> "$path doesn't exist."
                f.isDirectory != isDir -> "$path isn't a ${if (isDir) "folder" else "file"}."
                overlaps(f.path, root) -> "That's inside SaveSlots' own slot folder."
                f.path == r.romFile.path || r.romFile.path.startsWith(f.path + "/") ->
                    "That's the game itself (or a folder containing it): a load would replace the ROM."
                else -> others.firstOrNull { overlaps(f.path, it.entry.file.path) || matchesPattern(f, it.entry) }
                    ?.let { "It overlaps ${it.entry.file.path}, which this game already has." }
            }
        }
        if (problem != null) return problem
        withContext(Dispatchers.IO) {
            syncLock.withLock {
                repo.setTracking(r.gameKey, repo.tracking(r.gameKey).let { t ->
                    t.copy(custom = t.custom + CustomEntry(File(path).normalize().path, isDir))
                })
            }
        }
        _state.update { it.copy(trackingNote = "Now tracking $path. It's saved into the slot you're using the next time it's backed up.") }
        refreshTracked()
        return null
    }

    // ---- nothing tracked: ask which files are the save -------------------------------------------

    /** The prompt to show if this game's slots would hold nothing, else null. Does file IO. */
    private suspend fun noSavesPrompt(onLoad: Boolean): NoSavesUi? {
        val r = rom ?: return null
        val t = target ?: return null
        if (entries().isNotEmpty()) return null
        val reason = if (strategy == null)
            "SaveSlots doesn't know where ${t.appLabel} keeps ${container.platforms.displayName(t.platform)} saves, so each game's save files are " +
                "picked once, here. Pick the file or folder the game saves to (it appears after the game first saves)."
        else "Nothing is ticked in this game's menu, so slots would hold no files. Pick the file or folder the game saves to."
        return NoSavesUi(reason, withContext(Dispatchers.IO) { suggestions(r) }, onLoad)
    }

    /**
     * Files and folders named after the ROM (not the ROM, nor others like its disc tracks) in the
     * ROM's folder and in the folders this platform's other games track files in, newest first.
     */
    private suspend fun suggestions(r: RomIdentity): List<SuggestionUi> {
        val base = r.romFile.nameWithoutExtension
        val learned = repo.allTracking().filterKeys { it.startsWith("${r.system}/") && it != r.gameKey }
            .values.flatMap { it.custom }.mapNotNull { File(it.path).parentFile }
        val folders = (listOfNotNull(r.romFile.parentFile) + learned).map { it.normalize() }.distinctBy { it.path }
        val root = repo.root().normalize().path
        return folders.flatMap { dir ->
            dir.listFiles { f ->
                f.name.startsWith(base) && f.path != r.romFile.path && !f.path.startsWith(root) &&
                    (f.isDirectory || f.extension.lowercase() !in NOT_SAVES && !f.extension.equals(r.romFile.extension, true))
            }.orEmpty().toList()
        }.distinctBy { it.path }.sortedByDescending { it.lastModified() }.take(8).map { f ->
            val detail = if (f.isDirectory) "Folder" else describeSize(f.length())
            SuggestionUi(f.path, f.name, f.parent.orEmpty(), f.isDirectory,
                "$detail · changed ${fmt.format(Date(f.lastModified()))}")
        }
    }

    private fun describeSize(bytes: Long) = when {
        bytes >= 1 shl 20 -> "%.1f MB".format(bytes / 1048576.0)
        bytes >= 1024 -> "${bytes / 1024} KB"
        else -> "$bytes bytes"
    }

    /** A pick from the prompt: track it, store the current save into a slot, close the prompt. */
    fun addFromPrompt(path: String, isDir: Boolean) {
        val p = _state.value.noSaves ?: return
        _state.update { it.copy(noSaves = p.copy(busy = true, note = null)) }
        viewModelScope.launch {
            val problem = customProblem(path, isDir)
            if (problem != null) {
                _state.update { s -> s.copy(noSaves = s.noSaves?.copy(busy = false, note = problem)) }
                return@launch
            }
            backUpOnOpen()
            _state.update { it.copy(noSaves = null, trackingNote = null) }
        }
    }

    fun promptNote(text: String) = _state.update { s -> s.copy(noSaves = s.noSaves?.copy(note = text)) }

    fun dismissNoSaves() = _state.update { it.copy(noSaves = null) }

    /** Start the game with its files as they are: no slot is loaded or stored. */
    fun playWithoutSlots() {
        val t = target ?: return
        _state.update { it.copy(noSaves = null) }
        viewModelScope.launch { _events.emit(SaveSlotEvent.LaunchEmulator(t.targetComponent)) }
    }

    private fun overlaps(a: String, b: String) = a == b || a.startsWith("$b/") || b.startsWith("$a/")

    /** [f] is one of the files a definition pattern (`Game_*.dss`) stands for. */
    private fun matchesPattern(f: File, e: LiveEntry) =
        !e.isDir && '*' in e.file.name && f.parent == e.file.parent &&
            e.file.name.split('*').joinToString(".*") { Regex.escape(it) }.toRegex().matches(f.name)

    private fun changeTracking(note: String?, change: (GameTracking) -> GameTracking) {
        val key = rom?.gameKey ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { syncLock.withLock { repo.setTracking(key, change(repo.tracking(key))) } }
            _state.update { it.copy(trackingNote = note) }
            refreshTracked()
        }
    }

    fun setSort(sort: SlotSort) {
        viewModelScope.launch { container.prefs.setSlotSort(sort) }
    }

    /**
     * Empty slots have no save time, so "Last saved" puts them last in either direction.
     * Ties (and the name order's case-insensitive ties) fall back to creation order.
     */
    private fun sorted(slots: List<SaveSlotUi>, sort: SlotSort): List<SaveSlotUi> {
        val byKey: Comparator<SaveSlotUi> = when (sort.key) {
            SortKey.Saved -> compareBy { it.savedAtMs }
            SortKey.Created -> compareBy { it.createdAtMs }
            SortKey.Name -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }
        val ordered = (if (sort.descending) byKey.reversed() else byKey).thenBy { it.createdAtMs }
        return if (sort.key == SortKey.Saved) compareBy<SaveSlotUi> { !it.hasSave }.then(ordered).let(slots::sortedWith)
        else slots.sortedWith(ordered)
    }

    fun onLaunchFailed(message: String) =
        _state.update { it.copy(isSwapping = false, error = message) }

    private fun SaveSlotEntity.toUi(isActive: Boolean) = SaveSlotUi(
        id = id,
        name = slotName,
        createdAt = fmt.format(Date(createdAt)),
        lastModifiedAt = fmt.format(Date(lastModifiedAt)),
        isActive = isActive,
        hasSave = contentHash != null,
        createdAtMs = createdAt,
        savedAtMs = lastModifiedAt,
        hash = contentHash,
        info = infoText(contentHash),
        origin = originText(),
        incompatible = incompatible(definitionId)
    )

    /**
     * "Saved with <app>", only when that isn't the app launching now (or the slot is in another
     * format): most games are always played with one emulator, and their rows stay uncluttered.
     */
    private fun SaveSlotEntity.originText(): String? {
        if (contentHash == null) return null
        val bad = incompatible(definitionId)
        if (!bad && (appPackage == null || appPackage == target?.packageName)) return null
        val who = appName ?: appPackage ?: "another emulator"
        return if (bad) "Saved with $who · $launchingApp can't load it" else "Saved with $who"
    }

    // ---- save info (player, play time, Pokédex, badges) ---------------------------------------

    /** The game as its ROM header identifies it; set once in init. */
    private var game: GameId? = null

    /**
     * What each slot's save says, by content hash, so unchanged slots aren't re-read; an empty
     * SaveInfo means nothing readable. Written off the main thread.
     */
    private val infoByHash = java.util.concurrent.ConcurrentHashMap<String, SaveInfo>()

    /** Fields this game's slot list leaves out (game menu; GameTracking.hiddenInfo). */
    @Volatile private var hiddenInfo: Set<InfoField> = emptySet()

    private fun infoText(hash: String?): String? = hash?.let { infoByHash[it] }?.summary(hiddenInfo)

    /** Read the save info of slots not seen yet (by content), then show it. */
    private fun loadInfo(slots: List<SaveSlotUi>) {
        if (slots.none { it.hash != null && !infoByHash.containsKey(it.hash) }) return
        viewModelScope.launch {
            readInfo(slots.mapNotNull { s -> s.hash?.let { s.id to it } })
            showInfo()
        }
    }

    /** Read the save info of the (slot id, hash) pairs not cached yet. */
    private suspend fun readInfo(slots: List<Pair<Long, String>>) {
        val g = game ?: return
        val key = rom?.gameKey ?: return
        val missing = slots.filter { !infoByHash.containsKey(it.second) }
        if (missing.isEmpty()) return
        withContext(Dispatchers.IO) {
            for ((id, hash) in missing) {
                // Under the slot lock: a capture swaps the slot's folder.
                val info = runCatching {
                    syncLock.withLock { container.saveInfo.read(g, repo.saveDir(key, id)) }
                }.getOrNull()
                infoByHash[hash] = info ?: SaveInfo()
            }
        }
    }

    /**
     * The cover art decoded off the main thread, at most [COVER_PX] on its long side, so the
     * picker shows it in its first frame (an AsyncImage would fade it in afterwards).
     */
    private suspend fun loadCover(path: String): ImageBitmap? = runCatching {
        val app = getApplication<Application>()
        val result = app.imageLoader.execute(
            ImageRequest.Builder(app).data(File(path)).size(COVER_PX).allowHardware(false).build()
        )
        (result.drawable as? BitmapDrawable)?.bitmap?.asImageBitmap()?.also { it.prepareToDraw() }
    }.onFailure { Log.e(TAG, "Cover art failed: $path", it) }.getOrNull()

    /** Re-render every slot's info line (new info read, or fields shown / hidden). */
    private fun showInfo() = _state.update { s ->
        s.copy(slots = s.slots.map { it.copy(info = infoText(it.hash)) }, infoFields = infoFieldsUi())
    }

    /**
     * The game menu's "shown in the slot list" checkboxes: the fields this game's saves have
     * (from the slots read so far), or every field if none was readable yet. None for a game no
     * reader understands.
     */
    private fun infoFieldsUi(): List<InfoFieldUi> {
        val g = game ?: return emptyList()
        if (!container.saveInfo.supports(g)) return emptyList()
        val present = infoByHash.values.flatMapTo(mutableSetOf()) { it.fields }
        val offered = if (present.isEmpty()) InfoField.entries else InfoField.entries.filter { it in present || it in hiddenInfo }
        return offered.map { InfoFieldUi(it, it.label, it !in hiddenInfo) }
    }

    /** Show or hide one field in this game's slot list. */
    fun setInfoShown(field: InfoField, shown: Boolean) {
        hiddenInfo = if (shown) hiddenInfo - field else hiddenInfo + field
        showInfo()
        changeTracking(null) { t -> t.copy(hiddenInfo = hiddenInfo.mapTo(mutableSetOf()) { it.name }) }
    }

    private companion object {
        /** Not saves, though named after the ROM: ROM, disc and archive files, playlists, media. */
        val NOT_SAVES = setOf(
            "cue", "bin", "iso", "chd", "img", "ccd", "sub", "mds", "mdf", "gdi", "cdi", "m3u", "pbp", "cso",
            "rvz", "gcz", "wbfs", "wia", "ciso", "nkit", "zip", "7z", "rar", "png", "jpg", "jpeg", "txt", "xml"
        )
        const val TAG = "SaveSlots"
        const val ATTEMPTS = 2
        const val COVER_PX = 720
    }
}
