package com.freeink.app.editor

import android.graphics.Bitmap
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntOffset
import com.freeink.app.BoardType
import com.freeink.app.cards.TextCardTemplate

/** All coordinates, including drag deltas, are visible panel pixels. */
internal class CanvasEditor(initialBoard: BoardType) {
    private val history = CanvasHistory(CanvasDocument(initialBoard))
    var page by mutableStateOf(history.current)
        private set
    val board by derivedStateOf { page.board }
    val paper by derivedStateOf { page.paper }
    var tool by mutableStateOf(Tool.MOVE)
        private set
    var color by mutableStateOf(Ink.BLACK)
        private set
    var weight by mutableIntStateOf(3)
    var grid by mutableIntStateOf(0)
    var selected by mutableIntStateOf(-1)
        private set
    val selection get() = page.elements.getOrNull(selected)
    val canClear by derivedStateOf {
        page.ink != null || page.elements.isNotEmpty() || paper.title.isNotEmpty() || paper.body.isNotEmpty()
    }
    val canUndo get() = history.canUndo
    val canRedo get() = history.canRedo

    var strokeRevision by mutableIntStateOf(0)
        private set
    private var gesture: CanvasGesture? = null
    val hasActiveGesture get() = gesture != null

    fun setBoard(target: BoardType) {
        if (target == page.board) return
        cancelGesture()
        // Always scale the last actual edit, avoiding quality loss when toggling previews.
        page = history.current.fit(target)
        selected = -1
    }

    private fun commit(next: CanvasDocument) {
        page = next
        history.commit(next)
    }

    fun undo() {
        if (!canUndo) return
        cancelGesture()
        history.undo()
        page = history.current.fit(board)
        selected = -1
    }

    fun redo() {
        if (!canRedo) return
        cancelGesture()
        history.redo()
        page = history.current.fit(board)
        selected = -1
    }

    fun changePaper(paper: Paper) {
        cancelGesture()
        selected = -1
        // Start a solid background with visible ink. A deliberate later choice still takes precedence.
        if (paper.background == color && paper.template == TextCardTemplate.SOLID) {
            color = if (color == Ink.BLACK) Ink.WHITE else Ink.BLACK
        }
        commit(page.copy(paper = paper))
    }

    fun clear() {
        cancelGesture()
        if (!canClear) return
        selected = -1
        commit(CanvasDocument(board, paper.cleared()))
    }

    fun use(tool: Tool) {
        cancelGesture()
        selected = -1
        this.tool = tool
    }

    fun choose(ink: Ink) {
        color = ink
        selection?.let { commit(page.replace(selected, it.copy(color = ink))) }
    }

    fun delete() {
        if (selection == null) return
        commit(page.copy(elements = page.elements.filterIndexed { index, _ -> index != selected }))
        selected = -1
    }

    fun nudge(dx: Int, dy: Int) {
        val item = selection ?: return
        commit(page.replace(selected, item.at(item.origin + IntOffset(dx, dy), page.board)))
    }

    fun putText(item: Element) {
        val placed = item.at(item.origin, page.board)
        if (selection?.kind == Tool.TEXT) {
            commit(page.replace(selected, placed))
        } else {
            commit(page.copy(elements = page.elements + placed))
            selected = page.elements.lastIndex
        }
        tool = Tool.MOVE
        color = item.color
    }

    fun begin(p: IntOffset, base: Bitmap) {
        val active = CanvasGesture(page, p)
        gesture = active
        when (tool) {
            Tool.MOVE -> {
                selected = page.elements.indexOfLast { it.contains(p, 3) }
                selection?.let { color = it.color }
            }
            Tool.PEN -> {
                page = active.startStroke(color, weight)
                strokeRevision++
            }
            Tool.FILL -> page = page.fillAt(base, p, color)
            Tool.RECT, Tool.CIRCLE -> {
                page = active.shape(p, tool, color, weight)
                selected = page.elements.lastIndex
            }
            Tool.TEXT -> Unit // The UI opens a text dialog for this tool.
        }
    }

    fun drag(p: IntOffset) {
        val active = gesture ?: return
        if (active.last == p) return
        when (tool) {
            Tool.MOVE -> active.original.elements.getOrNull(selected)?.let {
                page = active.original.replace(selected, it.at(it.origin + (p - active.start), board))
            }
            Tool.PEN -> {
                active.extendStroke(p)
                strokeRevision++
            }
            Tool.RECT, Tool.CIRCLE -> page = active.shape(p, tool, color, weight)
            else -> Unit
        }
        active.last = p
    }

    fun finish() {
        val active = gesture ?: return
        gesture = null
        if (tool == Tool.CIRCLE || tool == Tool.RECT) tool = Tool.MOVE
        if (page != active.original) history.commit(page)
    }

    fun cancelGesture() {
        gesture?.let { page = it.original }
        gesture = null
        if (selected !in page.elements.indices) selected = -1
    }
}
