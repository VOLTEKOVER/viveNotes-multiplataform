package com.vivenotes.desktop.touch

import androidx.compose.ui.input.pointer.PointerType
import androidx.ink.brush.InputToolType
import com.vivenotes.byteink.compose.InkHoverEvent
import com.vivenotes.byteink.compose.InkInputEvent
import com.vivenotes.byteink.compose.InkPointerSample
import com.vivenotes.desktop.pen.PenPointerIdentity
import com.vivenotes.desktop.pen.WindowsPenWatch
import com.vivenotes.ui.canvas.StylusHover
import java.awt.Window

/**
 * Retains each device's identity and every real historical pressure sample. EDT only.
 *
 * A tool hovering over the window goes to [onHover] at its point in the window, until the last
 * hovering tool leaves ([onHoverEnd]). [stylusHover] tells the UI the pen is what moves the mouse,
 * from its hover until it leaves or the mouse itself is used ([mouseUsed]); a contact keeps it, as
 * the lifted pen hovers on. Only native Wayland reports hover: elsewhere the pen moves the system
 * pointer itself.
 */
internal class NativePointerFrames(
    private val window: Window,
    private val mouse: Boolean,
    private val touch: Boolean,
    private val emit: (TouchFrame) -> Unit,
    private val offset: () -> Pair<Double, Double> = { 0.0 to 0.0 },
    private val inverted: (Long) -> Boolean = { WindowsPenWatch.penIsInverted(it) },
    private val onHover: (Window, Double, Double) -> Unit = { _, _, _ -> },
    private val onHoverEnd: (Window) -> Unit = {},
    private val stylusHover: StylusHover? = null,
) {
    private val active = mutableMapOf<Long, InkPointerSample>()
    private val hovering = mutableSetOf<Long>()

    fun hover(event: InkHoverEvent) {
        when (event) {
            is InkHoverEvent.Move -> {
                hovering += event.pointerId
                // Before the motion, so that the UI already knows the pen is what moves.
                stylusHover?.active = true
                val (dx, dy) = offset()
                onHover(window, event.sample.x + dx, event.sample.y + dy)
            }
            is InkHoverEvent.Exit -> leave(event.pointerId)
        }
    }

    /** Capture stopped, so nothing hovers any longer. */
    fun endHover() {
        if (hovering.isEmpty()) return
        hovering.clear()
        stylusHover?.active = false
        onHoverEnd(window)
    }

    private fun leave(id: Long) {
        if (!hovering.remove(id) || hovering.isNotEmpty()) return
        stylusHover?.active = false
        onHoverEnd(window)
    }

    /** The mouse itself was used over the window: what moves the mouse there is the mouse again. */
    fun mouseUsed() {
        stylusHover?.active = false
    }

    fun accept(event: InkInputEvent) {
        when (event) {
            is InkInputEvent.Begin -> {
                val sample = event.sample
                if (sample.toolType == InputToolType.MOUSE && !mouse || sample.toolType == InputToolType.TOUCH && !touch) return
                // The pen's motor is addressed by the native id, which Compose's injected
                // pointer does not carry. Keep it before the frame hands the pointer on.
                if (sample.toolType == InputToolType.STYLUS) {
                    PenPointerIdentity.note(event.pointerId)
                    WindowsPenWatch.observePenSample(event.pointerId)
                }
                active[event.pointerId] = sample
                send(event.pointerId, TouchPhase.Down, sample)
            }
            is InkInputEvent.Move -> move(event.pointerId, event.sample)
            is InkInputEvent.Batch -> event.samples.forEach { move(event.pointerId, it) }
            is InkInputEvent.Finish -> {
                val previous = active.remove(event.pointerId) ?: return
                val sample = event.sample ?: previous
                // Touch sources historically retain the last move on up (Wayland has no up position).
                // Send the real final position first so Windows touch does not lose that observation.
                send(event.pointerId, TouchPhase.Move, sample)
                send(event.pointerId, TouchPhase.Up, sample)
                if (sample.toolType == InputToolType.STYLUS) WindowsPenWatch.clearPenSample()
            }
            is InkInputEvent.CancelPointer -> {
                if (event.pointerId in active) WindowsPenWatch.clearPenSample()
                if (event.pointerId in active) cancel()
            }
            InkInputEvent.Cancel -> {
                WindowsPenWatch.clearPenSample()
                cancel()
            }
            is InkInputEvent.Predict -> Unit
        }
    }

    fun cancel() {
        if (active.isEmpty()) return
        val time = active.values.maxOf { it.uptimeMillis }
        active.clear()
        emit(TouchFrame(time, emptyList(), cancelled = true, cancelledWindow = window))
    }

    private fun move(id: Long, sample: InkPointerSample) {
        if (id !in active) return
        active[id] = sample
        if (sample.toolType == InputToolType.STYLUS) WindowsPenWatch.observePenSample(id)
        send(id, TouchPhase.Move, sample)
    }

    private fun send(id: Long, phase: TouchPhase, sample: InkPointerSample) {
        val (dx, dy) = offset()
        val type = when (sample.toolType) {
            // ByteInk names every Windows pen sample STYLUS: Windows' own inverted flag is the
            // only way to tell the eraser tip, and flip-to-erase must work without a setting.
            InputToolType.STYLUS -> if (inverted(id)) PointerType.Eraser else PointerType.Stylus
            InputToolType.TOUCH -> PointerType.Touch
            else -> PointerType.Mouse
        }
        emit(TouchFrame(sample.uptimeMillis, listOf(TouchChange(
            id xor Long.MIN_VALUE, phase, window, sample.x + dx, sample.y + dy, type, sample.pressure ?: Float.NaN))))
    }
}
