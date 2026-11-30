package com.saveslots.ui

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import coil.compose.AsyncImage
import com.saveslots.ui.input.*
import com.saveslots.ui.theme.*
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SaveSlotScreen(
    state: SaveSlotUiState,
    onRequestLoad: (SaveSlotUi) -> Unit,
    onConfirmLoad: () -> Unit,
    onCancelLoad: () -> Unit,
    onCreateSlot: (String) -> Unit,
    onRenameSlot: (SaveSlotUi, String) -> Unit,
    onDeleteSlot: (SaveSlotUi) -> Unit,
    onNavigateSettings: () -> Unit,
    onDismissError: () -> Unit
) {
    var showNewSlotDialog by remember { mutableStateOf(false) }
    var slotToRename by remember { mutableStateOf<SaveSlotUi?>(null) }
    var slotToDelete by remember { mutableStateOf<SaveSlotUi?>(null) }

    val allItems = state.slots + listOf(null) // null = "New Slot" card
    val pagerState = rememberPagerState(pageCount = { allItems.size })
    val scope = rememberCoroutineScope()

    // Slots arrive asynchronously, so start on the active slot once they first show up.
    var positioned by remember { mutableStateOf(false) }
    LaunchedEffect(state.slots) {
        if (!positioned && state.slots.isNotEmpty()) {
            positioned = true
            pagerState.scrollToPage(state.slots.indexOfFirst { it.isActive }.coerceAtLeast(0))
        }
    }

    // Controller: the carousel is driven directly (no focus involved). The overlays below register
    // their own PadHandler later, so they take over input while shown.
    PadHandler { button ->
        if (state.isSwapping) return@PadHandler
        if (state.error != null) {
            if (button == PadButton.A) onDismissError()
            return@PadHandler
        }
        val page = pagerState.targetPage   // not currentPage: rapid presses keep stepping
        val current = allItems.getOrNull(page)
        fun go(to: Int) = scope.launch { pagerState.animateScrollToPage(to.coerceIn(0, allItems.lastIndex)) }
        when (button) {
            PadButton.Left, PadButton.L -> go(page - 1)
            PadButton.Right, PadButton.R -> go(page + 1)
            PadButton.A -> if (current == null) showNewSlotDialog = true else onRequestLoad(current)
            PadButton.Y -> current?.let { slotToRename = it }
            PadButton.X -> current?.let { slotToDelete = it }
            PadButton.Start, PadButton.Select -> onNavigateSettings()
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
        Column(modifier = Modifier.fillMaxSize()) {

            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = state.gameInfo?.name ?: "Select Save Slot",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (LocalGamepad.current.padActive) PadGlyph("START")
                // Touch only (Start opens settings); unfocusable so it never shows a focus highlight.
                IconButton(onClick = onNavigateSettings, modifier = Modifier.focusProperties { canFocus = false }) {
                    Icon(Icons.Default.Settings, contentDescription = "Settings", tint = TextSecondary)
                }
            }

            // Cover art: takes whatever height is left, so the carousel and hints fit short screens.
            CoverArtSection(
                coverPath = state.gameInfo?.coverArtPath,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Slot carousel
            HorizontalPager(
                state = pagerState,
                contentPadding = PaddingValues(horizontal = 72.dp),
                pageSpacing = 12.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
            ) { page ->
                val offset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                val scale = lerp(0.80f, 1f, 1f - offset.absoluteValue.coerceIn(0f, 1f))
                val alpha = lerp(0.45f, 1f, 1f - offset.absoluteValue.coerceIn(0f, 1f))

                val item = allItems[page]
                if (item == null) {
                    NewSlotCard(
                        isCenter = page == pagerState.currentPage,
                        onClick = { showNewSlotDialog = true },
                        modifier = Modifier
                            .graphicsLayer { scaleX = scale; scaleY = scale }
                            .alpha(alpha)
                            .fillMaxHeight()
                    )
                } else {
                    SlotCard(
                        slot = item,
                        isCenter = page == pagerState.currentPage,
                        onLoad = { onRequestLoad(item) },
                        onRename = { slotToRename = item },
                        onDelete = { slotToDelete = item },
                        modifier = Modifier
                            .graphicsLayer { scaleX = scale; scaleY = scale }
                            .alpha(alpha)
                            .fillMaxHeight()
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Pager dots
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                repeat(allItems.size) { i ->
                    val selected = i == pagerState.currentPage
                    Box(
                        modifier = Modifier
                            .padding(2.dp)
                            .size(if (selected) 8.dp else 5.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) AccentCyan else CardBorder)
                    )
                }
            }

            val onSlot = allItems.getOrNull(pagerState.currentPage) != null
            PadHints(
                *listOfNotNull(
                    "◀▶" to "Choose",
                    "A" to if (onSlot) "Load" else "New slot",
                    if (onSlot) "Y" to "Rename" else null,
                    if (onSlot) "X" to "Delete" else null,
                    "B" to "Back to ES-DE"
                ).toTypedArray(),
                modifier = Modifier.navigationBarsPadding().padding(top = 8.dp, bottom = 12.dp)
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

        // New slot dialog
        if (showNewSlotDialog) {
            PadTextInput(
                title = "New Save Slot",
                initial = "Slot ${state.slots.size + 1}",
                onConfirm = { name -> onCreateSlot(name); showNewSlotDialog = false },
                onDismiss = { showNewSlotDialog = false }
            )
        }

        // Rename dialog
        slotToRename?.let { slot ->
            PadTextInput(
                title = "Rename Slot",
                initial = slot.name,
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
                onConfirm = { onDeleteSlot(slot); slotToDelete = null },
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

@Composable
private fun CoverArtSection(coverPath: String?, modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (coverPath != null) {
            AsyncImage(
                model = coverPath,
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

@Composable
private fun SlotCard(
    slot: SaveSlotUi,
    isCenter: Boolean,
    onLoad: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = when {
        slot.isActive -> ActiveGreen
        isCenter -> AccentCyan
        else -> CardBorder
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = if (isCenter) 2.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(12.dp)
            ),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = CardSurface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (slot.hasSave) Icons.Default.Save else Icons.Default.SaveAlt,
                    contentDescription = null,
                    tint = if (slot.isActive) ActiveGreen else AccentCyan,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = slot.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (slot.isActive) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Badge(containerColor = ActiveGreen) {
                        Text("ACTIVE", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            Column {
                if (!slot.hasSave) {
                    Text("Empty — starts the game fresh", style = MaterialTheme.typography.bodySmall, color = AccentGold)
                }
                Text(
                    text = "Saved: ${slot.lastModifiedAt}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Text(
                    text = "Created: ${slot.createdAt}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }

            if (isCenter) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = onLoad,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan),
                        contentPadding = PaddingValues(4.dp)
                    ) {
                        Text("Load", color = DeepNavy, style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                        onClick = onRename,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(4.dp),
                        border = BorderStroke(1.dp, CardBorder)
                    ) {
                        Text("Rename", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = DangerRed, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun NewSlotCard(isCenter: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .border(2.dp, AccentCyan.copy(alpha = if (isCenter) 1f else 0.4f), RoundedCornerShape(12.dp)),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = SlotBlueDark)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Default.Add, contentDescription = "New Slot", tint = AccentCyan, modifier = Modifier.size(32.dp))
            Spacer(modifier = Modifier.height(8.dp))
            Text("New Slot", color = AccentCyan, style = MaterialTheme.typography.titleMedium)
        }
    }
}

