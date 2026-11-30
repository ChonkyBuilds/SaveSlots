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
import com.saveslots.ui.theme.*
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
                IconButton(onClick = onNavigateSettings) {
                    Icon(Icons.Default.Settings, contentDescription = "Settings", tint = TextSecondary)
                }
            }

            // Cover art
            CoverArtSection(
                coverPath = state.gameInfo?.coverArtPath,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Slot carousel
            if (allItems.isNotEmpty()) {
                val pagerState = rememberPagerState(
                    initialPage = state.slots.indexOfFirst { it.isActive }.coerceAtLeast(0),
                    pageCount = { allItems.size }
                )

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

                // Detail panel for selected slot
                Spacer(modifier = Modifier.height(12.dp))
                val selected = allItems.getOrNull(pagerState.currentPage)
                if (selected != null) {
                    SlotDetailPanel(slot = selected, modifier = Modifier.padding(horizontal = 24.dp))
                }
            }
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
            AlertDialog(
                onDismissRequest = onCancelLoad,
                containerColor = CardSurface,
                title = { Text("Load Save Slot", color = TextPrimary) },
                text = {
                    Text(
                        "Load \"${state.pendingSlot.name}\"?\n\nThe current save will be backed up first.",
                        color = TextSecondary
                    )
                },
                confirmButton = {
                    TextButton(onClick = onConfirmLoad) {
                        Text("Load", color = AccentCyan)
                    }
                },
                dismissButton = {
                    TextButton(onClick = onCancelLoad) {
                        Text("Cancel", color = TextSecondary)
                    }
                }
            )
        }

        // New slot dialog
        if (showNewSlotDialog) {
            NameInputDialog(
                title = "New Save Slot",
                placeholder = "Slot name",
                onConfirm = { name -> onCreateSlot(name); showNewSlotDialog = false },
                onDismiss = { showNewSlotDialog = false }
            )
        }

        // Rename dialog
        slotToRename?.let { slot ->
            NameInputDialog(
                title = "Rename Slot",
                placeholder = slot.name,
                onConfirm = { name -> onRenameSlot(slot, name); slotToRename = null },
                onDismiss = { slotToRename = null }
            )
        }

        // Delete confirm dialog
        slotToDelete?.let { slot ->
            AlertDialog(
                onDismissRequest = { slotToDelete = null },
                containerColor = CardSurface,
                title = { Text("Delete Slot", color = TextPrimary) },
                text = { Text("Delete \"${slot.name}\"? This cannot be undone.", color = TextSecondary) },
                confirmButton = {
                    TextButton(onClick = { onDeleteSlot(slot); slotToDelete = null }) {
                        Text("Delete", color = DangerRed)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { slotToDelete = null }) {
                        Text("Cancel", color = TextSecondary)
                    }
                }
            )
        }

        // Error snackbar
        state.error?.let { err ->
            Snackbar(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
                action = {
                    TextButton(onClick = onDismissError) { Text("OK") }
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
private fun NewSlotCard(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .border(2.dp, AccentCyan.copy(alpha = 0.4f), RoundedCornerShape(12.dp)),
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

@Composable
private fun SlotDetailPanel(slot: SaveSlotUi, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        HorizontalDivider(color = CardBorder, thickness = 1.dp)
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = slot.name,
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary
        )
        Text("Last saved: ${slot.lastModifiedAt}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        Text("Created: ${slot.createdAt}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        if (!slot.hasSave) {
            Text("No save file yet", style = MaterialTheme.typography.bodySmall, color = AccentGold)
        }
    }
}

@Composable
private fun NameInputDialog(
    title: String,
    placeholder: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardSurface,
        title = { Text(title, color = TextPrimary) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(placeholder, color = TextSecondary) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentCyan,
                    unfocusedBorderColor = CardBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                )
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(text) },
                enabled = text.isNotBlank()
            ) { Text("OK", color = AccentCyan) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) }
        }
    )
}
