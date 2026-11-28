package io.github.ninock.pocketlauncher.core.home

/** Home's layers. [ONBOARDING] is the first-run flow, over everything until it is finished or skipped. */
enum class Layer { DRAWER, PANEL, FOLDER, MENU, WIDGET_PICKER, WIDGET_RESIZE, EDIT, SEARCH, ONBOARDING }

data class LayerStack(val layers: List<Layer> = emptyList()) {
    val top: Layer? get() = layers.lastOrNull()

    /** Moves an already-open layer to the top. */
    fun push(layer: Layer): LayerStack = LayerStack(layers.filter { it != layer } + layer)

    fun close(layer: Layer): LayerStack = LayerStack(layers.filter { it != layer })

    /** Closes the top layer; an empty stack stays empty. */
    fun back(): LayerStack = LayerStack(layers.dropLast(1))

    fun home(event: HomeEvent): LayerStack = when (event) {
        HomeEvent.PRESSED_ON_HOME -> back()
        HomeEvent.RETURNED_TO_HOME -> LayerStack()
    }
}
