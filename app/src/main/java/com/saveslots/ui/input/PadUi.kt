package com.saveslots.ui.input

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saveslots.ui.theme.*

/** Draws a cyan ring while this element (or a child) has focus. Put it before `clickable`/`focusable`. */
fun Modifier.focusRing(shape: Shape = RoundedCornerShape(8.dp)): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    onFocusChanged { focused = it.hasFocus }
        .border(2.dp, if (focused) AccentCyan else Color.Transparent, shape)
}

/** Shoulder-button outline: the outer top corner rounded like a bumper's, mirrored for R. */
private val BUMPER_L = RoundedCornerShape(topStart = 12.dp, topEnd = 5.dp, bottomEnd = 3.dp, bottomStart = 3.dp)
private val BUMPER_R = RoundedCornerShape(topStart = 5.dp, topEnd = 12.dp, bottomEnd = 3.dp, bottomStart = 3.dp)

/**
 * A dialog's body text. Parts written `**like this**` stand out (bold, gold, larger): for the one
 * thing the user must not miss, e.g. "Quit and reopen ES-DE to apply". Put it in a paragraph of
 * its own so it isn't lost inside a sentence.
 */
@Composable
fun DialogText(text: String) = Text(emphasized(text), color = TextSecondary)

/** [text] with its `**…**` parts styled; see [DialogText]. */
fun emphasized(text: String): AnnotatedString = buildAnnotatedString {
    text.split("**").forEachIndexed { i, part ->
        if (i % 2 == 0) append(part)
        else withStyle(SpanStyle(color = AccentGold, fontWeight = FontWeight.Bold, fontSize = 20.sp)) { append(part) }
    }
}

/** One "(A) Load" hint: the button's glyph(s) and what it does ([PadHints]). */
@Composable
fun PadHint(button: String, action: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        button.split(' ').forEachIndexed { i, b ->
            if (i > 0) Spacer(Modifier.width(3.dp))
            PadGlyph(b)
        }
        Spacer(Modifier.width(4.dp))
        Text(action, color = TextSecondary, style = MaterialTheme.typography.labelMedium)
    }
}

/** The label [PadGlyph] draws for a button. */
fun PadButton.glyph(): String = when (this) {
    PadButton.Up -> "▲"
    PadButton.Down -> "▼"
    PadButton.Left -> "◀"
    PadButton.Right -> "▶"
    else -> name.uppercase()
}

@Composable
fun PadGlyph(label: String) {
    if (label == "L" || label == "R") {
        // Bumper, not a circle: a circled L / R reads as a stick click (L3 / R3).
        Box(
            Modifier
                .padding(vertical = 2.dp)   // same 22dp line height as the round glyphs
                .size(width = 32.dp, height = 18.dp)
                .background(TextSecondary, if (label == "L") BUMPER_L else BUMPER_R),
            contentAlignment = Alignment.Center
        ) {
            Text(label, color = DeepNavy, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        return
    }
    // Circle for single letters, pill for START / SELECT / ◀▶.
    Box(
        Modifier
            .heightIn(min = 22.dp)
            .widthIn(min = 22.dp)
            .background(TextSecondary, CircleShape)
            .padding(horizontal = if (label.length > 1) 6.dp else 0.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = DeepNavy, fontSize = if (label.length > 2) 10.sp else 12.sp, fontWeight = FontWeight.Bold)
    }
}

/**
 * Row of "(A) Load  (B) Back …" hints; shown only when a controller is in use. A button label with
 * spaces ("L R") draws one glyph per button.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PadHints(vararg hints: Pair<String, String>, modifier: Modifier = Modifier) {
    if (!LocalGamepad.current.padActive) return
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        hints.forEach { (button, action) -> PadHint(button, action) }
    }
}

/**
 * A modal drawn inside the Activity window (unlike AlertDialog, which opens a separate window whose
 * keys never reach the Activity). Takes all controller input while shown; B / back dismisses.
 */
@Composable
fun PadOverlay(
    onDismiss: () -> Unit,
    onButton: (PadButton) -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    BackHandler(onBack = onDismiss)
    PadHandler(onButton)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .padding(16.dp)
                .widthIn(max = 520.dp)
                .background(CardSurface, RoundedCornerShape(16.dp))
                // Swallow taps so clicking the card doesn't dismiss it.
                .clickable(remember { MutableInteractionSource() }, indication = null) {}
                .padding(20.dp),
            content = content
        )
    }
}

/**
 * Confirm/cancel dialog: [confirmButton] confirms, B cancels. With [otherInputCancels], every other
 * button cancels too (for destructive actions, so a stray press can't confirm).
 */
@Composable
fun PadConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    confirmColor: Color = AccentCyan,
    dismissLabel: String? = "Cancel",
    confirmButton: PadButton = PadButton.A,
    otherInputCancels: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    PadOverlay(onDismiss = onDismiss, onButton = {
        when {
            it == confirmButton -> onConfirm()
            otherInputCancels -> onDismiss()
        }
    }) {
        Text(title, color = TextPrimary, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))
        DialogText(text)
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (dismissLabel != null) {
                PadTextButton("B", dismissLabel, TextSecondary, onDismiss)
                Spacer(Modifier.width(8.dp))
            }
            PadTextButton(confirmButton.name, confirmLabel, confirmColor, onConfirm)
        }
    }
}

/**
 * A question with several answers: ▲▼ choose, A picks, B cancels; touch: tap an answer.
 * [options] are (label, color) in display order; [onPick] gets the index.
 */
@Composable
fun PadChoiceDialog(
    title: String,
    text: String,
    options: List<Pair<String, Color>>,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var highlighted by remember { mutableIntStateOf(0) }
    PadOverlay(onDismiss = onDismiss, onButton = { b ->
        when (b) {
            PadButton.Up -> highlighted = (highlighted - 1).coerceAtLeast(0)
            PadButton.Down -> highlighted = (highlighted + 1).coerceAtMost(options.lastIndex)
            PadButton.A -> onPick(highlighted)
            else -> {}
        }
    }) {
        Text(title, color = TextPrimary, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))
        DialogText(text)
        Spacer(Modifier.height(16.dp))
        val pad = LocalGamepad.current.padActive
        options.forEachIndexed { i, (label, color) ->
            val shape = RoundedCornerShape(10.dp)
            Text(
                label, color = color,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .border(2.dp, if (pad && i == highlighted) AccentCyan else Color.Transparent, shape)
                    .focusProperties { canFocus = false }
                    .clickable { onPick(i) }
                    .padding(horizontal = 12.dp, vertical = 12.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        PadHints("▲▼" to "Choose", "A" to "Select", "B" to "Cancel")
    }
}

@Composable
private fun PadTextButton(glyph: String, label: String, color: Color, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        if (LocalGamepad.current.padActive) {
            PadGlyph(glyph); Spacer(Modifier.width(6.dp))
        }
        Text(label, color = color)
    }
}

// ---- On-screen keyboard ---------------------------------------------------------------------------

private sealed interface Key {
    val weight: Float
    data class Char(val c: kotlin.Char) : Key { override val weight = 1f }
    data object Shift : Key { override val weight = 2f }
    data object Space : Key { override val weight = 4f }
    data object Backspace : Key { override val weight = 2f }
    data object Done : Key { override val weight = 2f }
}

private val KEY_ROWS: List<List<Key>> = listOf(
    "1234567890", "qwertyuiop", "asdfghjkl-", "zxcvbnm.'!"
).map { row -> row.map { Key.Char(it) } } + listOf(listOf(Key.Shift, Key.Space, Key.Backspace, Key.Done))

/** Index of the key in [to] under the horizontal center of key [col] in [from] (rows have different widths). */
private fun alignColumn(from: List<Key>, col: Int, to: List<Key>): Int {
    val center = from.take(col).sumOf { it.weight.toDouble() } + from[col].weight / 2
    var x = 0.0
    to.forEachIndexed { i, k -> x += k.weight; if (center < x) return i }
    return to.lastIndex
}

/**
 * Text entry that works with a controller, since system keyboards often don't: D-pad picks a key,
 * A types it, X deletes, Y adds a space, Start confirms, B cancels. Touch works too.
 * [validate] returns an error message for an unacceptable (trimmed) name, shown under the field;
 * confirming is blocked while there is one.
 */
@Composable
fun PadTextInput(
    title: String,
    initial: String,
    maxLength: Int = 32,
    validate: (String) -> String? = { null },
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(initial) }
    var shift by remember { mutableStateOf(initial.isEmpty()) }
    var row by remember { mutableIntStateOf(1) }
    var col by remember { mutableIntStateOf(0) }

    val error = validate(text.trim())
    val canConfirm = text.isNotBlank() && error == null
    fun done() { if (canConfirm) onConfirm(text.trim()) }
    fun press(key: Key) {
        when (key) {
            is Key.Char -> if (text.length < maxLength) {
                text += if (shift) key.c.uppercaseChar() else key.c
                shift = false
            }
            Key.Shift -> shift = !shift
            Key.Space -> if (text.length < maxLength && text.isNotEmpty()) text += " "
            Key.Backspace -> { text = text.dropLast(1); if (text.isEmpty()) shift = true }
            Key.Done -> done()
        }
    }

    PadOverlay(onDismiss = onDismiss, onButton = { b ->
        when (b) {
            PadButton.Left -> col = (col - 1).mod(KEY_ROWS[row].size)
            PadButton.Right -> col = (col + 1).mod(KEY_ROWS[row].size)
            PadButton.Up, PadButton.Down -> {
                val next = (row + if (b == PadButton.Up) -1 else 1).mod(KEY_ROWS.size)
                col = alignColumn(KEY_ROWS[row], col, KEY_ROWS[next]); row = next
            }
            PadButton.A -> press(KEY_ROWS[row][col])
            PadButton.X -> press(Key.Backspace)
            PadButton.Y -> press(Key.Space)
            PadButton.L, PadButton.Select -> shift = !shift
            PadButton.Start -> done()
            else -> {}
        }
    }) {
        Text(title, color = TextPrimary, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))
        Text(
            text + "▏",
            color = TextPrimary,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, AccentCyan, RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        )
        if (error != null) {
            Spacer(Modifier.height(6.dp))
            Text(error, color = DangerRed, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(12.dp))
        KEY_ROWS.forEachIndexed { r, keys ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                keys.forEachIndexed { c, key ->
                    val selected = r == row && c == col && LocalGamepad.current.padActive
                    val label = when (key) {
                        is Key.Char -> (if (shift) key.c.uppercaseChar() else key.c).toString()
                        Key.Shift -> if (shift) "ABC" else "abc"
                        Key.Space -> "Space"
                        Key.Backspace -> "⌫"
                        Key.Done -> "OK"
                    }
                    Box(
                        Modifier
                            .weight(key.weight)
                            .height(38.dp)
                            .background(
                                when {
                                    selected -> AccentCyan
                                    key == Key.Done -> AccentCyan.copy(alpha = if (canConfirm) 0.35f else 0.1f)
                                    else -> SlotBlueDark
                                },
                                RoundedCornerShape(6.dp)
                            )
                            .clickable { row = r; col = c; press(key) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            label,
                            color = when {
                                selected -> DeepNavy
                                key == Key.Done && !canConfirm -> TextSecondary
                                else -> TextPrimary
                            },
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        PadHints("A" to "Type", "X" to "Delete", "Y" to "Space", "L" to "Shift", "START" to "Done", "B" to "Cancel")
        if (!LocalGamepad.current.padActive) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) }
            }
        }
    }
}
