package com.saveslots.ui

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import com.saveslots.data.model.SlotSort
import com.saveslots.data.model.SortKey
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Dp
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.saveslots.ui.input.*
import com.saveslots.ui.theme.*

/** Rows L / R jump at a time. */
private const val PAGE_ROWS = 5
/** Opening the picker: the progress bar's moves, then the screen's fade-in. */
private const val PROGRESS_STEP_MS = 120
private const val FADE_IN_MS = 150

/** What the game menu (Start) does; see [GameMenu]. */
class GameMenuActions(
    val onOpen: () -> Unit,
    val onToggle: (TrackedItemUi) -> Unit,
    val onRemove: (TrackedItemUi) -> Unit,
    val onAdd: (path: String, isDir: Boolean) -> Unit,
    val onNote: (String) -> Unit,
    val onToggleInfo: (InfoFieldUi) -> Unit,
    /** Re-run the launch wizard (launches without a profile only), else null. */
    val onChangeSetup: (() -> Unit)? = null
)

/** What the "which files are the save?" prompt does; see [NoSavesPrompt]. */
class NoSavesActions(
    val onAdd: (path: String, isDir: Boolean) -> Unit,
    val onNote: (String) -> Unit,
    val onPlayWithout: () -> Unit,
    val onDismiss: () -> Unit
)

/**
 * Cover art + shared Load / Rename / Delete buttons on the left, the slot list on the right.
 * The buttons act on the selected row; the last row ("New slot", index == slots.size) creates one.
 * The list is in the user's chosen order ([SaveSlotUiState.sort], Select to change).
 */
@Composable
fun SaveSlotScreen(
    state: SaveSlotUiState,
    onRequestLoad: (SaveSlotUi) -> Unit,
    onConfirmLoad: () -> Unit,
    onCancelLoad: () -> Unit,
    onDismissEmulatorRunning: () -> Unit,
    onSortChange: (SlotSort) -> Unit,
    onCreateSlot: (String) -> Unit,
    onRenameSlot: (SaveSlotUi, String) -> Unit,
    onDeleteSlot: (SaveSlotUi) -> Unit,
    onNavigateSettings: () -> Unit,
    onDismissError: () -> Unit,
    gameMenu: GameMenuActions,
    noSaves: NoSavesActions
) {
    var showNewSlotDialog by remember { mutableStateOf(false) }
    var showGameMenu by remember { mutableStateOf(false) }
    fun openGameMenu() { gameMenu.onOpen(); showGameMenu = true }
    var slotToRename by remember { mutableStateOf<SaveSlotUi?>(null) }
    var slotToDelete by remember { mutableStateOf<SaveSlotUi?>(null) }
    var showSortDialog by remember { mutableStateOf(false) }

    // Selected row; clamped because a delete can shrink the list under it.
    var selected by remember { mutableIntStateOf(0) }
    val sel = selected.coerceIn(0, state.slots.size)
    val selectedSlot = state.slots.getOrNull(sel)   // null = the "New slot" row

    // The list changes under the selection (slots arrive asynchronously, renames and sort changes
    // reorder it), so follow slots by id: select the active slot on the first load, a newly added
    // slot when one appears, else keep the selected slot wherever it moved. A deleted slot's
    // index is kept (clamped), i.e. the next row.
    var prevSlots by remember { mutableStateOf<List<SaveSlotUi>?>(null) }
    LaunchedEffect(state.isLoading, state.slots) {
        if (state.isLoading) return@LaunchedEffect
        val slots = state.slots
        val prev = prevSlots
        if (prev == null) {
            selected = slots.indexOfFirst { it.isActive }.coerceAtLeast(0)
        } else {
            val prevIds = prev.mapTo(HashSet()) { it.id }
            val added = slots.indexOfFirst { it.id !in prevIds }
            val keptId = prev.getOrNull(selected)?.id
            if (added >= 0) selected = added
            else if (keptId != null) slots.indexOfFirst { it.id == keptId }.takeIf { it >= 0 }?.let { selected = it }
        }
        prevSlots = slots
    }

    // Keep the selected row fully in view: when the selection moves, and again whenever the list's
    // height changes (its first layout, the title or bottom bar settling), which on opening could
    // otherwise leave the active slot below the edge. The first reveal jumps; later ones animate.
    val listState = rememberLazyListState()
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(sel, state.isLoading) {
        if (state.isLoading) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.viewportSize }.collect { size ->
            if (size.height == 0) return@collect
            withFrameNanos { }   // a just-created row has been laid out
            listState.reveal(sel, animate = revealed)
            revealed = true
        }
    }

    // Names are display labels only (files are stored by slot id), but duplicates make it easy to
    // load or delete the wrong slot. Compared trimmed and case-insensitively; [except] is the slot
    // being renamed, so changing only its case is allowed.
    fun clash(name: String, except: SaveSlotUi? = null) =
        state.slots.firstOrNull { it.id != except?.id && it.name.trim().equals(name.trim(), ignoreCase = true) }
    fun duplicateError(name: String, except: SaveSlotUi? = null) =
        clash(name, except)?.let { "A slot named \"${it.name}\" already exists" }

    fun primaryAction(slot: SaveSlotUi?) {
        if (slot == null) showNewSlotDialog = true else onRequestLoad(slot)
    }

    // Controller: selection is driven directly (no focus involved). The overlays below register
    // their own PadHandler later, so they take over input while shown.
    PadHandler { button ->
        if (state.isSwapping) return@PadHandler
        if (state.error != null) {
            if (button == PadButton.A) onDismissError()
            return@PadHandler
        }
        // Read `selected` live, not `sel` / `selectedSlot`: those are from the last recomposition,
        // and several presses can arrive before the next one (e.g. R then A would load the old row).
        val cur = selected.coerceIn(0, state.slots.size)
        val slot = state.slots.getOrNull(cur)
        fun move(to: Int) { selected = to.coerceIn(0, state.slots.size) }
        when (button) {
            PadButton.Up -> move(cur - 1)
            PadButton.Down -> move(cur + 1)
            PadButton.L -> move(cur - PAGE_ROWS)
            PadButton.R -> move(cur + PAGE_ROWS)
            PadButton.A -> primaryAction(slot)
            PadButton.Y -> slot?.let { slotToRename = it }
            PadButton.X -> slot?.let { slotToDelete = it }
            PadButton.Start -> openGameMenu()
            PadButton.Select -> showSortDialog = true
            else -> {}
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(DeepNavy, SlotBlueDark, DeepNavy))
            )
    ) {
        // Only the background and a progress bar until everything is ready (see
        // SaveSlotViewModel.init), then the whole screen fades in at once. The bar glides between
        // the loading steps and is let finish (full) before the screen replaces it.
        val bar = remember { Animatable(0f) }
        val target = if (state.isLoading) state.loadProgress else 1f
        LaunchedEffect(target) { bar.animateTo(target, tween(PROGRESS_STEP_MS)) }
        if (state.isLoading || bar.value < 1f) {
            LoadingBar(progress = { bar.value }, step = state.loadStep)
            return@Box
        }
        val shown = remember { Animatable(0f) }
        // Two frames first: the selection and the scroll to it settle unseen.
        LaunchedEffect(Unit) { withFrameNanos { }; withFrameNanos { }; shown.animateTo(1f, tween(FADE_IN_MS)) }

        Column(modifier = Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }) {

            // Top row: the game's name alone. Shrinks to fit, wraps to two lines on small screens,
            // and scrolls only if even that isn't enough.
            FitTitle(
                text = state.gameInfo?.name ?: "Select Save Slot",
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary,
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )

            // Three blocks, split by rules: title / slots / controls.
            BlockDivider()

            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Left: cover art and the actions for the selected row
                Column(modifier = Modifier.weight(0.4f).fillMaxHeight()) {
                    CoverArtSection(
                        cover = state.cover,
                        modifier = Modifier.fillMaxWidth().weight(1f)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    SlotActions(
                        hasSlot = selectedSlot != null,
                        onPrimary = { primaryAction(selectedSlot) },
                        onRename = { selectedSlot?.let { slotToRename = it } },
                        onDelete = { selectedSlot?.let { slotToDelete = it } }
                    )
                }

                // Right: the slots, then "New slot"
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(0.6f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    itemsIndexed(state.slots, key = { _, s -> s.id }) { i, slot ->
                        SlotRow(slot = slot, isSelected = i == sel, onClick = { selected = i })
                    }
                    item(key = "new") {
                        NewSlotRow(
                            isSelected = sel == state.slots.size,
                            onClick = { selected = state.slots.size; showNewSlotDialog = true }
                        )
                    }
                }
            }

            BlockDivider()

            BottomBar(
                sort = state.sort,
                onSort = { showSortDialog = true },
                onGameMenu = ::openGameMenu,
                modifier = Modifier.navigationBarsPadding().padding(top = 10.dp, bottom = 12.dp)
            )
        }

        // Loading overlay while swapping saves
        AnimatedVisibility(
            visible = state.isSwapping,
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.7f))
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = AccentCyan)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Preparing save slot…", color = TextPrimary)
                }
            }
        }

        // Confirm load dialog
        if (state.pendingSlot != null) {
            PadConfirmDialog(
                title = "Load Save Slot",
                text = "Load \"${state.pendingSlot.name}\"?\n\nThe current save will be backed up first.",
                confirmLabel = "Load",
                onConfirm = onConfirmLoad,
                onDismiss = onCancelLoad
            )
        }

        // Load refused because the emulator still has a game open (nothing was changed).
        if (state.emulatorRunning) {
            val emulator = state.emulatorName ?: "The emulator"
            PadConfirmDialog(
                title = "Close $emulator first",
                text = "$emulator still has a game open in the background. If it stays open, it " +
                    "could later write that game's save over the slot you load.\n\n" +
                    "Quit the game in $emulator (from its menu, not just Home), then load the slot " +
                    "again. Nothing has been changed.",
                confirmLabel = "OK",
                dismissLabel = null,
                onConfirm = onDismissEmulatorRunning,
                onDismiss = onDismissEmulatorRunning
            )
        }

        state.noSaves?.takeIf { !state.isSwapping && !showGameMenu }?.let { p ->
            NoSavesPrompt(p, state.gameInfo?.name, noSaves.onAdd, noSaves.onNote, noSaves.onPlayWithout, noSaves.onDismiss)
        }

        if (showGameMenu) {
            GameMenu(
                gameName = state.gameInfo?.name,
                emulatorName = state.emulatorName,
                items = state.tracked,
                infoFields = state.infoFields,
                note = state.trackingNote,
                onToggle = gameMenu.onToggle,
                onToggleInfo = gameMenu.onToggleInfo,
                onChangeSetup = gameMenu.onChangeSetup?.let { change -> { showGameMenu = false; change() } },
                onRemove = gameMenu.onRemove,
                onAdd = gameMenu.onAdd,
                onNote = gameMenu.onNote,
                onOpenSettings = { showGameMenu = false; onNavigateSettings() },
                onDismiss = { showGameMenu = false }
            )
        }

        if (showSortDialog) {
            SortDialog(
                current = state.sort,
                onPick = { onSortChange(it); showSortDialog = false },
                onDismiss = { showSortDialog = false }
            )
        }

        // New slot dialog
        if (showNewSlotDialog) {
            PadTextInput(
                title = "New Save Slot",
                initial = "",
                validate = { duplicateError(it) },
                onConfirm = { name -> onCreateSlot(name); showNewSlotDialog = false },
                onDismiss = { showNewSlotDialog = false }
            )
        }

        // Rename dialog
        slotToRename?.let { slot ->
            PadTextInput(
                title = "Rename Slot",
                initial = slot.name,
                validate = { duplicateError(it, except = slot) },
                onConfirm = { name -> onRenameSlot(slot, name); slotToRename = null },
                onDismiss = { slotToRename = null }
            )
        }

        // Delete confirm dialog
        slotToDelete?.let { slot ->
            PadConfirmDialog(
                title = "Delete Slot",
                text = "Delete \"${slot.name}\"? This cannot be undone.",
                confirmLabel = "Delete",
                confirmColor = DangerRed,
                confirmButton = PadButton.X,
                otherInputCancels = true,
                onConfirm = {
                    // Deleting the last slot: select the one above, not the "New slot" row.
                    val i = state.slots.indexOf(slot)
                    if (i == state.slots.lastIndex) selected = (i - 1).coerceAtLeast(0)
                    onDeleteSlot(slot); slotToDelete = null
                },
                onDismiss = { slotToDelete = null }
            )
        }

        // Error snackbar
        state.error?.let { err ->
            Snackbar(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
                action = {
                    TextButton(onClick = onDismissError) {
                        if (LocalGamepad.current.padActive) { PadGlyph("A"); Spacer(Modifier.width(6.dp)) }
                        Text("OK")
                    }
                },
                containerColor = DangerRed
            ) { Text(err, color = TextPrimary) }
        }
    }
}

/**
 * Opening the picker: a progress bar with what's being done underneath, in faint text sized to
 * the screen (small on low-res handhelds, larger on big screens).
 */
@Composable
private fun LoadingBar(progress: () -> Float, step: String) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val fontSize = (minOf(maxWidth, maxHeight).value / 36f).coerceIn(11f, 18f).sp
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            LinearProgressIndicator(
                progress = progress,
                color = AccentCyan,
                trackColor = CardBorder,
                drawStopIndicator = {},
                gapSize = 0.dp,
                modifier = Modifier.fillMaxWidth(0.4f).height(6.dp).clip(RoundedCornerShape(3.dp))
            )
            Spacer(Modifier.height(10.dp))
            Text(
                step,
                color = TextSecondary.copy(alpha = 0.7f),
                fontSize = fontSize,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun CoverArtSection(cover: ImageBitmap?, modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (cover != null) {
            Image(
                bitmap = cover,
                contentDescription = "Cover art",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(max = 320.dp)
                    .clip(RoundedCornerShape(8.dp))
            )
        } else {
            Icon(
                imageVector = Icons.Default.VideogameAsset,
                contentDescription = null,
                tint = CardBorder,
                modifier = Modifier.size(80.dp)
            )
        }
    }
}

/** Load (or New slot) / Rename / Delete for the selected row. Touch only: the controller uses A/Y/X. */
@Composable
private fun SlotActions(
    hasSlot: Boolean,
    onPrimary: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val pad = LocalGamepad.current.padActive
    val noFocus = Modifier.focusProperties { canFocus = false }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = onPrimary,
            modifier = noFocus.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = DeepNavy)
        ) {
            if (pad) { PadGlyph("A"); Spacer(Modifier.width(8.dp)) }
            FitText(if (hasSlot) "Load" else "New slot", Modifier.weight(1f, fill = false))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onRename,
                enabled = hasSlot,
                modifier = noFocus.weight(1f),
                border = BorderStroke(1.dp, CardBorder),
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) {
                if (pad) { PadGlyph("Y"); Spacer(Modifier.width(6.dp)) }
                FitText("Rename", Modifier.weight(1f, fill = false), color = if (hasSlot) TextPrimary else TextSecondary)
            }
            OutlinedButton(
                onClick = onDelete,
                enabled = hasSlot,
                modifier = noFocus.weight(1f),
                border = BorderStroke(1.dp, if (hasSlot) DangerRed else CardBorder),
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) {
                if (pad) { PadGlyph("X"); Spacer(Modifier.width(6.dp)) }
                FitText("Delete", Modifier.weight(1f, fill = false), color = if (hasSlot) DangerRed else TextSecondary)
            }
        }
    }
}

/** A rule between the picker's blocks (title, slots, controls), inset like the content. */
@Composable
private fun BlockDivider() = HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = CardBorder)

/**
 * Bottom row: the controller hints (Choose, Page, Back) on the left, the slot order (Select) and
 * the game menu (Start) on the right. Those two are also tap targets, so they show without a
 * controller too. When both groups don't fit on one line, the right group moves to a second line
 * and both lines are centered ([SplitRow]).
 */
@Composable
private fun BottomBar(sort: SlotSort, onSort: () -> Unit, onGameMenu: () -> Unit, modifier: Modifier = Modifier) {
    val pad = LocalGamepad.current.padActive
    SplitRow(
        modifier.fillMaxWidth().padding(horizontal = 16.dp),
        left = {
            if (pad) Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                PadHint("▲▼", "Choose")
                PadHint("L R", "Page")
                PadHint("B", "Back")   // to whichever launcher started the game
            }
        },
        right = {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                // Unfocusable: touch targets only, the controller uses Select / Start.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clip(RowShape).focusProperties { canFocus = false }.clickable(onClick = onSort)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    if (pad) { PadGlyph("SELECT"); Spacer(Modifier.width(4.dp)) }
                    SortIcons(sort)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clip(RowShape).focusProperties { canFocus = false }.clickable(onClick = onGameMenu)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    if (pad) { PadGlyph("START"); Spacer(Modifier.width(4.dp)) }
                    Icon(Icons.Default.Settings, contentDescription = "Game menu", tint = TextSecondary, modifier = Modifier.size(22.dp))
                }
            }
        }
    )
}

/**
 * [left] at the start and [right] at the end of one line; if they don't both fit, two lines:
 * [left], then [right] below it, both centered. (A FlowRow can't do this: it would split the
 * groups' items wherever they happen to wrap.)
 */
@Composable
private fun SplitRow(
    modifier: Modifier = Modifier,
    gap: Dp = 14.dp,
    lineGap: Dp = 4.dp,
    left: @Composable () -> Unit,
    right: @Composable () -> Unit
) {
    Layout(contents = listOf(left, right), modifier = modifier) { (l, r), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val lp = l.map { it.measure(loose) }
        val rp = r.map { it.measure(loose) }
        val lw = lp.maxOfOrNull { it.width } ?: 0
        val lh = lp.maxOfOrNull { it.height } ?: 0
        val rw = rp.maxOfOrNull { it.width } ?: 0
        val rh = rp.maxOfOrNull { it.height } ?: 0
        val width = constraints.maxWidth
        val oneLine = lw == 0 || rw == 0 || lw + gap.roundToPx() + rw <= width
        val height = if (oneLine) maxOf(lh, rh) else lh + lineGap.roundToPx() + rh
        layout(width, height) {
            if (oneLine) {
                val h = maxOf(lh, rh)
                lp.forEach { it.placeRelative(0, (h - it.height) / 2) }
                rp.forEach { it.placeRelative(width - it.width, (h - it.height) / 2) }
            } else {
                lp.forEach { it.placeRelative((width - it.width) / 2, 0) }
                rp.forEach { it.placeRelative((width - it.width) / 2, lh + lineGap.roundToPx()) }
            }
        }
    }
}

/**
 * An order as two icons: what it sorts by (floppy: last saved, plus: created, A-Z: name) and
 * which way (arrow down: newest first / Z to A; up: oldest first / A to Z).
 */
@Composable
private fun SortIcons(sort: SlotSort, tint: Color = TextSecondary) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics(mergeDescendants = true) {
        contentDescription = "Sort: ${sort.label}"
    }) {
        val key = when (sort.key) {
            SortKey.Saved -> Icons.Default.Save
            SortKey.Created -> Icons.Default.AddCircleOutline
            SortKey.Name -> Icons.Default.SortByAlpha
        }
        Icon(key, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Icon(
            if (sort.descending) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
            contentDescription = null, tint = tint, modifier = Modifier.size(18.dp)
        )
    }
}

/** ▲▼ choose an order, A applies it, B cancels. Touch: tap an order. */
@Composable
private fun SortDialog(current: SlotSort, onPick: (SlotSort) -> Unit, onDismiss: () -> Unit) {
    var highlighted by remember { mutableIntStateOf(SlotSort.ALL.indexOf(current).coerceAtLeast(0)) }
    PadOverlay(onDismiss = onDismiss, onButton = { b ->
        // Read `highlighted` live (see the slot list's PadHandler).
        when (b) {
            PadButton.Up -> highlighted = (highlighted - 1).coerceAtLeast(0)
            PadButton.Down -> highlighted = (highlighted + 1).coerceAtMost(SlotSort.ALL.lastIndex)
            PadButton.A -> onPick(SlotSort.ALL[highlighted])
            else -> {}
        }
    }) {
        Text("Sort slots by", color = TextPrimary, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))
        SlotSort.ALL.forEachIndexed { i, option ->
            val isHighlighted = i == highlighted && LocalGamepad.current.padActive
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RowShape)
                    .border(2.dp, if (isHighlighted) AccentCyan else Color.Transparent, RowShape)
                    .focusProperties { canFocus = false }
                    .clickable { onPick(option) }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                SortIcons(option, tint = TextPrimary)
                Spacer(Modifier.width(12.dp))
                Text(option.label, color = TextPrimary, modifier = Modifier.weight(1f))
                if (option == current) Icon(Icons.Default.Check, contentDescription = "Current", tint = AccentCyan)
            }
        }
        Spacer(Modifier.height(8.dp))
        PadHints("▲▼" to "Choose", "A" to "Apply", "B" to "Cancel")
    }
}

private val RowShape = RoundedCornerShape(10.dp)

/**
 * Scrolls the least needed to show row [index] whole (a row taller than the list: its top). A row
 * not composed yet is jumped to first, which puts it at the top.
 */
private suspend fun LazyListState.reveal(index: Int, animate: Boolean) {
    if (layoutInfo.visibleItemsInfo.none { it.index == index }) scrollToItem(index)
    val info = layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    val bottom = info.viewportEndOffset
    val delta = when {
        item.offset < 0 -> item.offset
        item.offset + item.size > bottom -> minOf(item.offset + item.size - bottom, item.offset)
        else -> 0
    }
    if (delta == 0) return
    if (animate) animateScrollBy(delta.toFloat()) else scrollBy(delta.toFloat())
}

/** Selected row: cyan outline, lighter background (the list keeps it in view: [reveal]). */
@Composable
private fun Modifier.slotRow(isSelected: Boolean, onClick: () -> Unit): Modifier {
    return this
        .fillMaxWidth()
        .clip(RowShape)
        .background(if (isSelected) CardSurface else CardSurface.copy(alpha = 0.45f))
        .border(if (isSelected) 2.dp else 1.dp, if (isSelected) AccentCyan else CardBorder, RowShape)
        .focusProperties { canFocus = false }
        .clickable(onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 7.dp)
}

@Composable
private fun SlotRow(slot: SaveSlotUi, isSelected: Boolean, onClick: () -> Unit) {
    Column(modifier = Modifier.slotRow(isSelected, onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = slot.name,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (slot.isActive) {
                Spacer(modifier = Modifier.width(8.dp))
                Badge(containerColor = ActiveGreen) {
                    Text("ACTIVE", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        // What the save itself says (player, play time, Pokédex, badges), when a reader knows the game.
        slot.info?.takeIf { it.isNotEmpty() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = AccentCyan, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
        }
        // Which app stored it: only shown when it isn't the one launching (gold if it can't load it).
        slot.origin?.let {
            Text(it, style = MaterialTheme.typography.bodySmall,
                color = if (slot.incompatible) AccentGold else TextPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        for (line in listOf(
            "Saved: ${if (slot.hasSave) slot.lastModifiedAt else "— (empty)"}",
            "Created: ${slot.createdAt}"
        )) {
            Text(
                text = line,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun NewSlotRow(isSelected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier.slotRow(isSelected, onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Add, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text("New slot", color = AccentCyan, style = MaterialTheme.typography.titleMedium)
    }
}
