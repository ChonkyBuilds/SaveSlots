package com.saveslots.ui

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.saveslots.ui.theme.*

@Composable
fun SetupScreen(vm: SetupViewModel, onBack: (() -> Unit)?) {
    val state by vm.state.collectAsState()

    // System folder picker. We hold All Files Access, so we only need the path it points at.
    var onFolderPicked by remember { mutableStateOf<(String) -> Unit>({}) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(::treeUriToPath)?.let { onFolderPicked(it) }
    }
    fun pickFolder(onPicked: (String) -> Unit) {
        onFolderPicked = onPicked
        folderPicker.launch(null)
    }

    var showAddApp by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(DeepNavy, SlotBlueDark)))
    ) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBack != null) IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            } else Spacer(Modifier.width(16.dp))
            Text("SaveSlots setup", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
        }

        if (state.loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = AccentCyan)
                    Spacer(Modifier.height(8.dp))
                    Text("Reading ES-DE and scanning ROMs…", color = TextSecondary)
                }
            }
            return@Column
        }

        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            state.problem?.let { problem ->
                item { Banner(problem) }
            }
            item {
                Section("1 · Folders") {
                    FolderRow("ES-DE folder", state.esdeDir) { pickFolder(vm::setEsdeDir) }
                    FolderRow("ROMs folder", state.romDir) { pickFolder(vm::setRomDir) }
                }
            }
            item {
                Section("2 · Emulators") {
                    Text(
                        "Tick the emulators you want to launch through SaveSlots. Each becomes a " +
                            "\"saveslots_…\" alternative emulator in ES-DE.",
                        style = MaterialTheme.typography.bodySmall, color = TextSecondary
                    )
                }
            }
            for (system in state.systems) {
                item(key = "sys-${system.name}") {
                    Text(
                        "${system.fullName}  ·  ${system.romCount} games",
                        style = MaterialTheme.typography.titleMedium, color = AccentCyan,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                items(system.options, key = { it.profileId }) { option ->
                    OptionCard(option, vm, ::pickFolder)
                }
            }
            item {
                OutlinedButton(onClick = { showAddApp = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Add another app (e.g. a custom emulator build)…", color = AccentCyan)
                }
            }
            item {
                Section("3 · Behaviour") {
                    var delay by remember(state.launchDelayMs) { mutableStateOf(state.launchDelayMs.toString()) }
                    OutlinedTextField(
                        value = delay, onValueChange = { delay = it }, singleLine = true,
                        label = { Text("Delay before launching the emulator (ms)") },
                        colors = fieldColors(), modifier = Modifier.fillMaxWidth(),
                        trailingIcon = {
                            if (delay != state.launchDelayMs.toString()) TextButton(onClick = {
                                delay.toIntOrNull()?.let(vm::setLaunchDelay)
                            }) { Text("Save", color = AccentCyan) }
                        }
                    )
                }
            }
        }

        Button(
            onClick = vm::writeConfig,
            enabled = state.problem == null,
            colors = ButtonDefaults.buttonColors(containerColor = if (state.needsWrite) AccentGold else AccentCyan),
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)
        ) {
            Text(
                if (state.needsWrite) "Write ES-DE configuration (changes pending)" else "Write ES-DE configuration",
                color = DeepNavy
            )
        }
    }

    if (showAddApp) {
        AddAppDialog(state, onAdd = { system, pkg -> vm.addApp(system, pkg); showAddApp = false },
            onDismiss = { showAddApp = false })
    }

    state.message?.let { msg ->
        AlertDialog(
            onDismissRequest = vm::clearMessage,
            containerColor = CardSurface,
            text = { Text(msg, color = TextPrimary) },
            confirmButton = { TextButton(onClick = vm::clearMessage) { Text("OK", color = AccentCyan) } }
        )
    }
}

@Composable
private fun OptionCard(o: OptionUi, vm: SetupViewModel, pickFolder: ((String) -> Unit) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.dp, if (o.enabled) ActiveGreen else CardBorder, RoundedCornerShape(10.dp))
            .background(CardSurface, RoundedCornerShape(10.dp))
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = o.enabled,
                onCheckedChange = { vm.setEnabled(o.profileId, it) },
                enabled = o.enabled || o.definitionName != null,
                colors = CheckboxDefaults.colors(checkedColor = ActiveGreen)
            )
            Column(Modifier.weight(1f)) {
                Text(o.title, color = TextPrimary, style = MaterialTheme.typography.bodyLarge)
                Text(
                    "${o.appLabel}  →  ES-DE: ${o.esdeLabel}",
                    color = TextSecondary, style = MaterialTheme.typography.bodySmall
                )
                o.note?.let { Text(it, color = AccentGold, style = MaterialTheme.typography.bodySmall) }
                if (o.definitionName == null) {
                    Text("No save definition for this emulator yet", color = TextSecondary,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (!o.enabled) return@Column

        if (o.definitionChoices.size > 1) {
            Label("Save format like")
            o.definitionChoices.forEach { (id, name) ->
                RadioRow(name, selected = name == o.definitionName) { vm.setDefinition(o.profileId, id) }
            }
        }
        if (o.layouts.size > 1) {
            Label("Where are saves stored?")
            o.layouts.forEach { (id, label) ->
                RadioRow(label, selected = id == o.layoutId) { vm.setLayout(o.profileId, id) }
            }
        }
        o.baseDir?.let { dir ->
            FolderRow("Save folder", dir) { pickFolder { vm.setBaseDir(o.profileId, it) } }
        }
        o.optionals.forEach { opt ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = opt.enabled, onCheckedChange = { vm.setOptional(o.profileId, opt.index, it) })
                Text("Include ${opt.label.lowercase()}", color = TextPrimary)
            }
        }
        o.detected?.let { Text(it, color = AccentCyan, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun AddAppDialog(state: SetupUiState, onAdd: (String, String) -> Unit, onDismiss: () -> Unit) {
    var system by remember { mutableStateOf(state.systems.firstOrNull()?.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardSurface,
        title = { Text("Add an app", color = TextPrimary) },
        text = {
            Column {
                Label("Platform")
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.systems.forEach { s ->
                        FilterChip(selected = s.name == system, onClick = { system = s.name }, label = { Text(s.name) })
                    }
                }
                Label("App")
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(state.apps, key = { it.packageName }) { app ->
                        Column(
                            Modifier.fillMaxWidth()
                                .clickable(enabled = system != null) { onAdd(system!!, app.packageName) }
                                .padding(vertical = 6.dp)
                        ) {
                            Text(app.label, color = TextPrimary)
                            Text(app.packageName, color = TextSecondary, style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) } }
    )
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = AccentCyan)
        HorizontalDivider(color = CardBorder)
        content()
    }
}

@Composable
private fun FolderRow(label: String, path: String, onChange: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(label, color = TextPrimary)
            Text(path, color = TextSecondary, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
        TextButton(onClick = onChange) { Text("Change", color = AccentCyan) }
    }
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, color = TextPrimary)
    }
}

@Composable
private fun Label(text: String) =
    Text(text, color = TextSecondary, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))

@Composable
private fun Banner(text: String) {
    Text(
        text, color = TextPrimary,
        modifier = Modifier.fillMaxWidth().background(DangerRed.copy(alpha = 0.3f), RoundedCornerShape(8.dp)).padding(12.dp)
    )
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = AccentCyan, unfocusedBorderColor = CardBorder,
    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
    focusedLabelColor = AccentCyan, unfocusedLabelColor = TextSecondary
)

/** content://…/tree/primary%3ADraStic%2Fbackup → /storage/emulated/0/DraStic/backup */
private fun treeUriToPath(uri: Uri): String? {
    val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
    val volume = docId.substringBefore(':')
    val rel = docId.substringAfter(':', "")
    val root = if (volume == "primary") "/storage/emulated/0" else "/storage/$volume"
    return if (rel.isEmpty()) root else "$root/$rel"
}
