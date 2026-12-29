package com.freeink.app.editor

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.freeink.app.BoardType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PixelFillTest {
    @Test
    fun fillDoesNotWrapRowsOrCrossDiagonalCorners() {
        val source = intArrayOf(0, 0, 1, 1, 0, 1, 0, 1, 0)
        val result = IntArray(9)
        floodFill(source, result, 3, 2, 2)
        assertArrayEquals(intArrayOf(0, 0, 2, 0, 0, 2, 0, 0, 0), result)
    }

    @Test
    fun fullPanelFillIsIterativeAndSameColorLeavesInkUntouched() {
        val pixels = IntArray(400 * 300)
        val ink = IntArray(pixels.size)
        floodFill(pixels, ink, 400, pixels.lastIndex, 1)
        assertTrue(ink.all { it == 1 })
        ink.fill(0)
        floodFill(pixels, ink, 400, 0, 1)
        assertTrue(ink.all { it == 0 })
    }

    @Test
    fun aCircleHitTestExcludesItsBoundingBoxCornersAndFitsOnTheSmallPanel() {
        val circle = Element(Tool.CIRCLE, IntOffset(120, 50), IntSize(100, 100), Ink.RED, 3)
        assertTrue(circle.contains(IntOffset(170, 100)))
        assertFalse(circle.contains(circle.origin))
        val resized = CanvasDocument(BoardType.ZKC42V, elements = listOf(circle)).fit(BoardType.ZKC21V)
        val small = resized.elements.single()
        assertEquals(IntSize(41, 41), small.size)
        assertEquals(IntOffset(209, 81), small.at(IntOffset(300, 200), resized.board).origin)
    }

    @Test
    fun undoIsBoundedAndCommittingAfterUndoDropsRedo() {
        val initial = CanvasDocument(BoardType.ZKC42V)
        val history = CanvasHistory(initial)
        val rect = Element(Tool.RECT, IntOffset.Zero, IntSize(8, 8), Ink.BLACK, 1)
        for (i in 1..40) {
            history.commit(initial.copy(elements = listOf(rect.copy(origin = IntOffset(i, 0)))))
        }
        repeat(HISTORY_LIMIT) { history.undo() }
        assertEquals(40 - HISTORY_LIMIT, history.current.elements.single().origin.x)
        assertFalse(history.canUndo)
        assertTrue(history.canRedo)
        history.commit(initial)
        assertFalse(history.canRedo)
    }
}
