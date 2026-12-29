package com.freeink.app.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// Undo and redo share a budget of 24 edits. Unchanged ink is shared by reference.
// At 400×300, 24 distinct ARGB ink layers take about 11 MiB plus the current page.
internal const val HISTORY_LIMIT = 24

internal class CanvasHistory(initial: CanvasDocument) {
    var current = initial
        private set
    private var past by mutableStateOf(emptyList<CanvasDocument>())
    private var future by mutableStateOf(emptyList<CanvasDocument>())
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun commit(next: CanvasDocument) {
        if (current == next) return
        past = past.takeLast(HISTORY_LIMIT - 1) + current
        current = next
        future = emptyList()
    }

    fun undo() {
        if (!canUndo) return
        future = future + current
        current = past.last()
        past = past.dropLast(1)
    }

    fun redo() {
        if (!canRedo) return
        past = past + current
        current = future.last()
        future = future.dropLast(1)
    }
}
