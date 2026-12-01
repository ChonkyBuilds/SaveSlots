package com.saveslots.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.saveslots.SaveSlotsApp
import com.saveslots.data.db.ProfileEntity
import com.saveslots.data.db.SaveSlotEntity
import com.saveslots.data.model.EmulatorDefinition
import com.saveslots.data.model.GameInfo
import com.saveslots.data.model.LaunchRequest
import com.saveslots.data.model.SlotSort
import com.saveslots.data.model.SortKey
import com.saveslots.domain.CaptureMismatchException
import com.saveslots.domain.LiveEntry
import com.saveslots.domain.RomIdentity
import kotlinx.coroutines.Dispatchers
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
    val gameInfo: GameInfo? = null,
    val emulatorName: String? = null,
    val slots: List<SaveSlotUi> = emptyList(),   // in [sort] order
    val sort: SlotSort = SlotSort.DEFAULT,
    val pendingSlot: SaveSlotUi? = null,   // slot awaiting load confirmation
    val error: String? = null,
    val emulatorRunning: Boolean = false,  // load refused: the emulator still has a game open
    val isSwapping: Boolean = false        // true while capture/restore is in progress
)

data class SaveSlotUi(
    val id: Long,
    val name: String,
    val createdAt: String,
    val lastModifiedAt: String,
    val isActive: Boolean,
    val hasSave: Boolean,            // false for new/empty slots
    val createdAtMs: Long,
    val savedAtMs: Long              // meaningful only if hasSave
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
    private var profile: ProfileEntity? = null
    private var definition: EmulatorDefinition? = null
    private var rom: RomIdentity? = null

    /** Serializes slot file work: the backup on open must not overlap a load, a delete, or setup moving the folder. */
    private val syncLock = repo.lock

    fun init(request: LaunchRequest) {
        if (rom != null) return
        viewModelScope.launch {
            val p = container.profiles.get(request.profileId)
            val def = p?.let { container.definitions.get(it.definitionId) }
            if (p == null || def == null) {
                _state.update {
                    it.copy(isLoading = false, error = "Unknown emulator '${request.profileId}'. " +
                        "Open SaveSlots from the app drawer and write the ES-DE configuration again.")
                }
                return@launch
            }
            val r = RomIdentity(File(request.romPath), p.system)
            profile = p; definition = def; rom = r

            val gameInfo = runCatching { container.metadataReader.getGameInfo(request.romPath, p.system) }.getOrNull()
            _state.update { it.copy(gameInfo = gameInfo, emulatorName = p.sourceLabel) }

            // The slot folder is the source of truth: update the database from it before showing anything.
            val synced = syncFromFolder()

            combine(repo.slotsForGame(r.gameKey), repo.gameFlow(r.gameKey), container.prefs.slotSort) { slots, game, sort ->
                sort to sorted(slots.map { it.toUi(isActive = it.id == game?.activeSlotId) }, sort)
            }.onEach { (sort, slotUis) ->
                _state.update { it.copy(isLoading = false, slots = slotUis, sort = sort) }
            }.launchIn(viewModelScope)

            if (synced) backUpOnOpen()

            // Setup (reachable from here) can switch to another slot folder: rebuild from that one.
            container.prefs.slotsDir.distinctUntilChanged().drop(1)
                .onEach { if (syncFromFolder()) backUpOnOpen() }
                .launchIn(viewModelScope)
        }
    }

    /**
     * Move old private data into the slot folder (once), then update the database from this
     * game's folder. False (error shown) if the folder can't be used.
     */
    private suspend fun syncFromFolder(): Boolean {
        val (p, def, r) = Triple(profile!!, definition!!, rom!!)
        return runCatching {
            withContext(Dispatchers.IO) {
                syncLock.withLock {
                    repo.migrateFrom(File(getApplication<Application>().filesDir, "games"))
                    repo.sync(r.gameKey) { saveDir -> saveSets.hashStored(saveSets.resolve(p, def, r), saveDir) }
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
                syncLock.withLock { captureIfChanged(saveSets.resolve(profile!!, definition!!, rom!!)) }
            }
        }.onFailure { e ->
            Log.e(TAG, "Backup on open failed", e)
            _state.update { it.copy(error = e.message ?: e.toString()) }
        }
    }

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
                if (emulatorRunning()) _state.update { it.copy(emulatorRunning = true) }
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
        val p = profile ?: return false
        return withContext(Dispatchers.IO) {
            container.emulatorLauncher.isRunning(getApplication(), p.targetComponent)
        } == true
    }

    fun confirmLoadSlot() {
        val target = _state.value.pendingSlot ?: return
        val p = profile ?: return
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
                _events.emit(SaveSlotEvent.LaunchEmulator(p.targetComponent))
            } catch (e: Exception) {
                Log.e(TAG, "Slot swap failed", e)
                _state.update { it.copy(isSwapping = false, error = e.message ?: e.toString()) }
            }
        }
    }

    /**
     * If the live save differs from what the active slot holds, the game was played since: store
     * it in the active slot, so a live save is never overwritten without being stored somewhere.
     * With no active slot, a slot with identical content becomes active; otherwise the save goes
     * into a new slot that becomes active: "Imported save" for a game with no slots yet, else
     * "Recovered …". Returns the slot now holding the live save
     * (null if there is no live save) and the live hash.
     */
    private suspend fun captureIfChanged(entries: List<LiveEntry>): Pair<Long?, String?> {
        val key = rom!!.gameKey
        val live = saveSets.hashLive(entries) ?: return null to null
        val active = repo.activeSlotId(key)?.let { repo.slot(it) }
        if (active != null && active.contentHash == live) return active.id to live
        if (active == null) {
            // No active slot (e.g. after switching the slot folder): a slot already holding exactly
            // this save owns it, rather than storing a duplicate.
            repo.slotsNow(key).firstOrNull { it.contentHash == live }?.let { same ->
                repo.setActiveSlot(key, same.id)
                return same.id to live
            }
        }

        val ownerId = active?.id ?: repo.createSlot(key,
            if (repo.slotsNow(key).isEmpty()) "Imported save" else "Recovered ${fmt.format(Date())}")
        val (hash, savedAt) = captureVerified(entries, key, ownerId)
        repo.setSlotContent(ownerId, hash, savedAt)
        if (active == null) repo.setActiveSlot(key, ownerId)
        Log.e(TAG, "Captured live save of $key into slot $ownerId")
        return ownerId to hash
    }

    /**
     * 1. Capture the live save if it changed ([captureIfChanged]).
     * 2. Swap: write the target slot to the live location (an empty slot clears it).
     * Both steps are verified by hash and throw (so nothing is launched) if the copy doesn't match.
     */
    private suspend fun syncAndSwap(targetId: Long) {
        val (p, def, r) = Triple(profile!!, definition!!, rom!!)
        val key = r.gameKey
        val entries = saveSets.resolve(p, def, r)
        val (liveOwner, live) = captureIfChanged(entries)

        val target = repo.slot(targetId) ?: error("Slot no longer exists")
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
        repo.setActiveSlot(key, target.id)
    }

    /**
     * Capture, checking the copy matches the live save as it was just before (the slot is only
     * replaced if it does). A mismatch means something wrote to the save meanwhile (an emulator
     * still running); try once more, then give up.
     */
    private suspend fun captureVerified(entries: List<LiveEntry>, key: String, slotId: Long): Pair<String?, Long?> {
        repeat(ATTEMPTS) { attempt ->
            val before = saveSets.hashLive(entries)
            val savedAt = saveSets.liveModifiedAt(entries)
            try {
                return saveSets.capture(entries, repo.saveDir(key, slotId), accept = { it == before }) to savedAt
            } catch (e: CaptureMismatchException) {
                Log.e(TAG, "Capture of $key into slot $slotId didn't match the live save (attempt ${attempt + 1})")
            }
        }
        throw IllegalStateException("The save files kept changing while being backed up. " +
            "Is ${profile?.sourceLabel ?: "the emulator"} still running? Quit it and try again.")
    }

    /** Restore, then check the live save now hashes the same as the slot's stored copy. */
    private suspend fun restoreVerified(entries: List<LiveEntry>, key: String, slotId: Long) {
        val stored = repo.saveDir(key, slotId)
        val expected = saveSets.hashStored(entries, stored)
        repeat(ATTEMPTS) { attempt ->
            saveSets.restore(entries, stored)
            if (saveSets.hashLive(entries) == expected) return
            Log.e(TAG, "Restore of slot $slotId of $key didn't verify (attempt ${attempt + 1})")
        }
        throw IllegalStateException("Couldn't write the slot's save files correctly, so the game " +
            "wasn't started. Is ${profile?.sourceLabel ?: "the emulator"} still running? Quit it and try again.")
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
        savedAtMs = lastModifiedAt
    )

    private companion object {
        const val TAG = "SaveSlots"
        const val ATTEMPTS = 2
    }
}
