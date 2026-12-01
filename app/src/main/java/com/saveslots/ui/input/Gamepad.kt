package com.saveslots.ui.input

import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*

/** Logical buttons, named by the label the user presses (A = confirm, B = back), not by keycode. */
enum class PadButton {
    A, B, X, Y, Up, Down, Left, Right, L, R, Start, Select,
    /** Any other gamepad button (L2/R2, stick clicks, …): delivered to handlers only, e.g. to cancel. */
    Other
}

/**
 * Which keycode the user's A/B/X/Y buttons send. Defaults are Android's standard gamepad codes;
 * the setup wizard overrides them for controllers with a swapped (Nintendo-style) or odd layout.
 */
data class ButtonMapping(val a: Int, val b: Int, val x: Int, val y: Int) {

    fun resolve(keyCode: Int): PadButton? = when (keyCode) {
        a -> PadButton.A
        b -> PadButton.B
        x -> PadButton.X
        y -> PadButton.Y
        KeyEvent.KEYCODE_DPAD_UP -> PadButton.Up
        KeyEvent.KEYCODE_DPAD_DOWN -> PadButton.Down
        KeyEvent.KEYCODE_DPAD_LEFT -> PadButton.Left
        KeyEvent.KEYCODE_DPAD_RIGHT -> PadButton.Right
        KeyEvent.KEYCODE_BUTTON_L1 -> PadButton.L
        KeyEvent.KEYCODE_BUTTON_R1 -> PadButton.R
        KeyEvent.KEYCODE_BUTTON_START -> PadButton.Start
        KeyEvent.KEYCODE_BUTTON_SELECT -> PadButton.Select
        // Keyboards and TV remotes
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> PadButton.A
        KeyEvent.KEYCODE_ESCAPE -> PadButton.B
        else -> null
    }

    fun serialize() = "$a,$b,$x,$y"

    companion object {
        val DEFAULT = ButtonMapping(
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y
        )

        fun parse(s: String?): ButtonMapping =
            s?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 4 }
                ?.let { (a, b, x, y) -> ButtonMapping(a, b, x, y) } ?: DEFAULT

        fun keyName(code: Int) = KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")
    }
}

/**
 * Routes key events from [com.saveslots.MainActivity.dispatchKeyEvent] — which sees every key before
 * any view does — to the UI.
 *
 * - A screen that draws its own controller UI registers a [PadHandler]. The most recently registered
 *   handler (the topmost overlay) gets every mapped button; nothing reaches the views below.
 * - With no handler, the screen relies on Compose focus navigation (D-pad moves focus). Only A and B
 *   are translated, into DPAD_CENTER (click the focused item) and system back, so remapping applies.
 * - B always means system back, so overlays close themselves via [BackHandler].
 */
class GamepadDispatcher(private val onBack: () -> Unit) {

    var mapping by mutableStateOf(ButtonMapping.DEFAULT)

    /** True once a controller is known to be in use; screens show button hints only then. */
    var padActive by mutableStateOf(hasGamepad())
        private set

    private val handlers = mutableListOf<(PadButton) -> Unit>()
    private var capture: ((Int) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())

    /** Directions whose DOWN we received (see the touch-mode note in [dispatch]). */
    private val directionsDown = mutableSetOf<Int>()

    /** Identifies one key event (KeyEvent objects are pooled, so identity can't). */
    private data class EventStamp(
        val code: Int, val action: Int, val repeat: Int,
        val downTime: Long, val eventTime: Long, val deviceId: Int
    ) {
        constructor(e: KeyEvent) : this(e.keyCode, e.action, e.repeatCount, e.downTime, e.eventTime, e.deviceId)
    }

    /** The event most recently passed to [dispatch]; see the first lines there. */
    private var lastEvent: EventStamp? = null

    /** Uptime when our window last gained focus; key presses that began earlier belong to another app. */
    var focusedSince = 0L

    internal fun register(handler: (PadButton) -> Unit) = handlers.add(handler)
    internal fun unregister(handler: (PadButton) -> Unit) = handlers.remove(handler)

    /** While set, the next button press is reported raw (keycode) instead of being dispatched. */
    internal fun setCapture(onKey: ((Int) -> Unit)?) { capture = onKey }

    /**
     * Returns true if the event was consumed. [redispatch] sends a translated event down the
     * normal view path (the Activity's super.dispatchKeyEvent).
     */
    fun dispatch(event: KeyEvent, redispatch: (KeyEvent) -> Boolean): Boolean {
        // An event we didn't consume in the pre-IME stage arrives again at Activity.dispatchKeyEvent.
        // Handle it once only, otherwise its UP looks like an orphan and is replayed. Compare by
        // content, not identity: Android recycles KeyEvent objects, so the next press is often the
        // very same object.
        val stamp = EventStamp(event)
        if (stamp == lastEvent) return false
        lastEvent = stamp
        val code = event.keyCode
        if (code in SYSTEM_KEYS) return false
        val down = event.action == KeyEvent.ACTION_DOWN

        capture?.let { onKey ->
            if (down && event.repeatCount == 0 && code !in DIRECTION_KEYS) onKey(code)
            return true
        }

        val button = mapping.resolve(code)
            ?: if (KeyEvent.isGamepadButton(code)) PadButton.Other else return false
        if (KeyEvent.isGamepadButton(code) || event.isFromSource(InputDevice.SOURCE_GAMEPAD)) padActive = true
        val isDirection = button in DIRECTIONS
        var press = down && (event.repeatCount == 0 || isDirection)   // holding a direction repeats
        // Android consumes the first D-pad DOWN after a touch to leave "touch mode"; the app never
        // sees it, only the UP. Treat such an orphaned UP as the press, unless it began before our
        // window had focus (e.g. a key still held from ES-DE).
        var orphanUp = false
        if (isDirection) {
            if (down) directionsDown += code
            else if (!directionsDown.remove(code) && event.downTime >= focusedSince) { press = true; orphanUp = true }
        }

        if (button == PadButton.B) {
            if (press) onBack()
            return true
        }
        handlers.lastOrNull()?.let { top ->
            if (press) top(button)
            return true
        }
        // No handler: Compose focus navigation handles directions; A clicks the focused item.
        if (orphanUp) redispatch(KeyEvent.changeAction(event, KeyEvent.ACTION_DOWN))   // replay the lost DOWN
        // L / R page through long lists: five focus steps up / down.
        if (button == PadButton.L || button == PadButton.R) {
            if (press) {
                val dir = if (button == PadButton.L) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN
                // One step per frame or so: a lazy list only creates the next rows during layout,
                // and focus search can't reach rows that don't exist yet.
                repeat(PAGE_STEPS) { i ->
                    main.postDelayed({
                        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                            redispatch(KeyEvent(event.downTime, event.eventTime, action, dir, 0,
                                event.metaState, event.deviceId, 0, event.flags, event.source))
                        }
                    }, i * PAGE_STEP_MS)
                }
            }
            return true
        }
        if (button == PadButton.A && code != KeyEvent.KEYCODE_DPAD_CENTER) {
            return redispatch(
                KeyEvent(event.downTime, event.eventTime, event.action, KeyEvent.KEYCODE_DPAD_CENTER,
                    event.repeatCount, event.metaState, event.deviceId, event.scanCode, event.flags, event.source)
            )
        }
        return false
    }

    private companion object {
        const val PAGE_STEPS = 5
        const val PAGE_STEP_MS = 40L
        val DIRECTIONS = setOf(PadButton.Up, PadButton.Down, PadButton.Left, PadButton.Right)
        val DIRECTION_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT
        )
        val SYSTEM_KEYS = setOf(
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_APP_SWITCH,
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_POWER
        )

        fun hasGamepad() = InputDevice.getDeviceIds().any { id ->
            InputDevice.getDevice(id)?.let { !it.isVirtual && it.supportsSource(InputDevice.SOURCE_GAMEPAD) } == true
        }
    }
}

val LocalGamepad = staticCompositionLocalOf<GamepadDispatcher> { error("No GamepadDispatcher provided") }

/**
 * Takes controller input while in composition (B excepted: that is system back, use [BackHandler]).
 * Handlers registered later win, so an overlay composed on top of a screen takes over its input.
 */
@Composable
fun PadHandler(onButton: (PadButton) -> Unit) {
    val pad = LocalGamepad.current
    val current by rememberUpdatedState(onButton)
    DisposableEffect(pad) {
        val handler: (PadButton) -> Unit = { current(it) }
        pad.register(handler)
        onDispose { pad.unregister(handler) }
    }
}

/** While in composition, every button press is delivered raw to [onKey] (for the remap wizard). */
@Composable
fun PadCapture(onKey: (Int) -> Unit) {
    val pad = LocalGamepad.current
    val current by rememberUpdatedState(onKey)
    DisposableEffect(pad) {
        pad.setCapture { current(it) }
        onDispose { pad.setCapture(null) }
    }
}
