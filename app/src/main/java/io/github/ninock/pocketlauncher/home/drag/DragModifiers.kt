package io.github.ninock.pocketlauncher.home.drag

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.Modifier.Node
import io.github.ninock.pocketlauncher.core.drag.DropTarget
import kotlinx.coroutines.CancellationException

/**
 * The root input of the drag controller: observes every pointer in the Initial pass (before any child sees it), and
 * consumes the whole stream only while [controller] owns it, that is, from a long press that armed a drag until the
 * finger lifts. Until then nothing is consumed, so taps, the pager, the drawer's scrolling and the swipe gestures work
 * as usual; after, none of them sees the drag. Put it before any other gesture modifier on the root.
 */
fun Modifier.dragInput(controller: DragController): Modifier = pointerInput(controller) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        controller.onDown(down.position)
        var ended = false
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    ended = true
                    if (controller.onUp(change.position)) event.changes.forEach { it.consume() }
                    break
                }
                controller.onMove(change.position)
                if (controller.ownsPointer) event.changes.forEach { it.consume() }
            }
        } catch (e: CancellationException) {
            // The pointer stream was cancelled (the window lost it): a drag in progress springs back.
            controller.onCancel()
            ended = true
            throw e
        } finally {
            if (!ended) controller.onCancel()
        }
    }
}

/**
 * Taps and long presses on a home item, a folder member or a drawer app. [onLongPress] gets the press point in root
 * pixels. Press and release are reported to [interactionSource] for the press animation. A press that the pager, the
 * drawer or a swipe claims first is cancelled, so it neither taps nor long-presses.
 */
fun Modifier.itemGestures(
    interactionSource: MutableInteractionSource?,
    onTap: () -> Unit,
    onLongPress: ((Offset) -> Unit)?,
): Modifier = composed {
    val tap by rememberUpdatedState(onTap)
    val longPress by rememberUpdatedState(onLongPress)
    val holder = remember { arrayOfNulls<LayoutCoordinates>(1) }
    onPlaced { holder[0] = it }.pointerInput(interactionSource, onLongPress != null) {
        detectTapGestures(
            onPress = { at ->
                val press = PressInteraction.Press(at)
                interactionSource?.emit(press)
                val released = tryAwaitRelease()
                interactionSource?.emit(if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press))
            },
            onTap = { tap() },
            onLongPress = if (longPress == null) {
                null
            } else {
                { at: Offset ->
                    val root = holder[0]?.takeIf { it.isAttached }?.localToRoot(at) ?: at
                    longPress?.invoke(root)
                }
            },
        )
    }
}

/** Registers this node as drop [target] [key] of [controller] while it is attached, at its current position. */
fun Modifier.dropTarget(controller: DragController, key: String, target: DropTarget): Modifier =
    this then DropTargetElement(controller, key, target)

/** Tracks this node as the icon of item [id], so a drop can fly to it. */
fun Modifier.dragIcon(controller: DragController, id: String): Modifier = this then DragIconElement(controller, id)

private data class DropTargetElement(val controller: DragController, val key: String, val target: DropTarget) :
    ModifierNodeElement<DropTargetNode>() {
    override fun create() = DropTargetNode(controller, key, target)

    override fun update(node: DropTargetNode) {
        if (node.key != key || node.controller !== controller) node.forget()
        node.controller = controller
        node.key = key
        node.target = target
        node.coordinates?.let { controller.register(key, target, it) }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "dropTarget"
        properties["key"] = key
    }
}

private class DropTargetNode(var controller: DragController, var key: String, var target: DropTarget) :
    Node(), GlobalPositionAwareModifierNode {
    var coordinates: LayoutCoordinates? = null

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (this.coordinates !== coordinates) {
            this.coordinates = coordinates
            controller.register(key, target, coordinates)
        }
    }

    fun forget() {
        coordinates?.let { controller.unregister(key, it) }
        coordinates = null
    }

    override fun onDetach() = forget()
}

private data class DragIconElement(val controller: DragController, val id: String) : ModifierNodeElement<DragIconNode>() {
    override fun create() = DragIconNode(controller, id)

    override fun update(node: DragIconNode) {
        if (node.id != id || node.controller !== controller) node.forget()
        node.controller = controller
        node.id = id
        node.coordinates?.let { controller.trackIcon(id, it) }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "dragIcon"
        properties["id"] = id
    }
}

private class DragIconNode(var controller: DragController, var id: String) : Node(), GlobalPositionAwareModifierNode {
    var coordinates: LayoutCoordinates? = null

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (this.coordinates !== coordinates) {
            this.coordinates = coordinates
            controller.trackIcon(id, coordinates)
        }
    }

    fun forget() {
        coordinates?.let { controller.untrackIcon(id, it) }
        coordinates = null
    }

    override fun onDetach() = forget()
}
