package com.freeink.app.editor

import android.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.freeink.app.BoardType
import com.freeink.app.UiState
import com.freeink.app.ble.BlePhase
import com.freeink.app.ble.BleState
import com.freeink.app.ble.FreeInkProtocol
import com.freeink.app.cards.TextCardTemplate
import com.freeink.app.cards.toCardText
import com.freeink.app.cards.toEditor
import com.freeink.app.image.BwrQuantizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CanvasEditorTest {
    private val large = BoardType.ZKC42V
    private val small = BoardType.ZKC21V
    private val measurer = TextMeasurer(
        createFontFamilyResolver(InstrumentationRegistry.getInstrumentation().targetContext),
        Density(1f), LayoutDirection.Ltr,
    )
    private val paper = Paper(template = TextCardTemplate.SOLID)
    private val base = paper.preview(large, null, measurer).bitmap

    @Test
    fun newCanvasIsBlankAndClearingKeepsTheBackgroundAndCanBeUndone() {
        val editor = CanvasEditor(large)
        assertFalse(editor.canClear)
        assertFalse(editor.canUndo)
        val document = editor.page
        assertEquals(TextCardTemplate.SOLID, document.paper.template)
        assertTrue(document.render(document.paper.preview(large, null, measurer).bitmap).sameAs(base))

        editor.changePaper(paper.copy(background = Ink.RED))
        editor.use(Tool.RECT)
        editor.begin(IntOffset(50, 60), base)
        editor.finish()
        val drawn = editor.page
        assertTrue(editor.canClear)
        editor.clear()
        assertFalse(editor.canClear)
        assertNull(editor.selection)
        assertEquals(Ink.RED, editor.page.paper.background)
        editor.undo()
        assertSame(drawn, editor.page)
    }

    @Test
    fun sendingRequiresMatchingSizeColorFormatAndAppMode() {
        assertEquals(small, BoardType.fromSize(128, 250))
        assertEquals(large, BoardType.fromSize(400, 300))
        assertNull(BoardType.fromSize(400, 250))
        val info = FreeInkProtocol.DeviceInfo(1, 128, 250, 2, 240)
        fun state(device: FreeInkProtocol.DeviceInfo) =
            UiState(board = small, ble = BleState(phase = BlePhase.CONNECTED, info = device))
        assertTrue(state(info).canSendCanvas)
        assertEquals(listOf(Ink.BLACK, Ink.WHITE, Ink.RED), state(info).canvasPalette)
        assertFalse(state(info.copy(maxChunk = 0)).canSendCanvas)
        assertFalse(state(info.copy(format = 1)).canSendCanvas)
        assertFalse(state(info.copy(height = 122)).canSendCanvas)
        assertFalse(UiState().canSendCanvas)
    }

    @Test
    fun longStrokesReuseTheSameInkAndDoNotMutateEarlierSnapshots() {
        val editor = CanvasEditor(large)
        editor.use(Tool.PEN)
        editor.begin(IntOffset.Zero, base)
        val stroke = editor.page
        for (x in 1 until large.visibleWidth) {
            editor.drag(IntOffset(x, 4))
            assertSame(stroke, editor.page)
            assertSame(stroke.ink, editor.page.ink)
        }
        editor.finish()
        editor.begin(IntOffset(200, 150), base)
        assertNotSame(stroke.ink, editor.page.ink)
        editor.finish()
        assertEquals(Color.TRANSPARENT, stroke.ink!!.getPixel(200, 150))
        editor.undo()
        assertSame(stroke, editor.page)
    }

    @Test
    fun paperUsesOnlyPanelSizedPhotosAndClearingPreservesLayout() {
        val solid = Paper(background = Ink.RED)
        val bitmap = solid.preview(large, null, measurer).bitmap
        assertEquals(Ink.RED.argb, bitmap.getPixel(399, 299))
        val photo = solid.withTemplate(TextCardTemplate.PHOTO)
        assertSame(bitmap, photo.preview(large, bitmap, measurer).bitmap)
        assertEquals(Color.WHITE, photo.preview(small, bitmap, measurer).bitmap.getPixel(0, 0))
        val note = solid.withTemplate(TextCardTemplate.RED_HEADER).copy(title = AnnotatedString("Ink"))
        val custom = note.copy(titlePlacement = note.titlePlacement.copy(left = 0.03f))
        assertEquals(custom.copy(title = AnnotatedString("")), custom.cleared())
    }

    @Test
    fun penAndFillAreSeparateUndoStepsAndCancellationRestoresThePreviousBitmap() {
        val editor = CanvasEditor(large)
        editor.use(Tool.PEN)
        editor.weight = 1
        editor.begin(IntOffset(100, 0), base)
        editor.drag(IntOffset(100, 299))
        editor.finish()
        val line = editor.page
        editor.begin(IntOffset(10, 10), base)
        editor.cancelGesture()
        assertSame(line, editor.page)
        editor.use(Tool.FILL)
        editor.choose(Ink.RED)
        editor.begin(IntOffset(0, 0), base)
        editor.finish()
        val output = editor.page.render(base)
        assertEquals(Ink.RED.argb, output.getPixel(99, 299))
        assertEquals(Color.BLACK, output.getPixel(100, 150))
        assertEquals(Color.WHITE, output.getPixel(101, 150))
        editor.undo()
        assertSame(line, editor.page)
        editor.redo()
        assertTrue(output.sameAs(editor.page.render(base)))
    }

    @Test
    fun exteriorFillStopsAtRedRectangleAndCircleEvenWithMatchingPaint() {
        for (shape in listOf(Tool.RECT, Tool.CIRCLE)) {
            val editor = CanvasEditor(large)
            editor.choose(Ink.RED)
            editor.use(shape)
            editor.begin(IntOffset(50, 50), base)
            editor.drag(IntOffset(150, 150))
            editor.finish()
            val outline = editor.page
            editor.use(Tool.FILL)
            editor.begin(IntOffset.Zero, base)
            editor.finish()

            val filled = editor.page
            val frame = filled.render(base)
            assertEquals(shape.name, Ink.RED.argb, frame.getPixel(20, 100))
            assertEquals(shape.name, Color.WHITE, frame.getPixel(100, 100))
            assertEquals(Color.TRANSPARENT, filled.ink!!.getPixel(100, 100))
            assertEquals(outline.elements, filled.elements)
            editor.undo()
            assertSame(outline, editor.page)
            editor.redo()
            assertSame(filled, editor.page)
        }
    }

    @Test
    fun exteriorFillRespectsTheActualGlyphRatherThanItsBoundingBox() {
        val letter = Element.label("O", IntOffset(60, 30), Ink.BLACK, 80)
        val page = CanvasDocument(large, elements = listOf(letter))
        val hole = letter.origin + IntOffset(letter.size.width / 2, letter.size.height / 2)
        val filled = page.fillAt(base, IntOffset.Zero, Ink.RED)
        val frame = filled.render(base)
        assertEquals(Color.WHITE, frame.getPixel(hole.x, hole.y))
        assertEquals(Ink.RED.argb, frame.getPixel(letter.origin.x, letter.origin.y))
        assertEquals(Color.TRANSPARENT, filled.ink!!.getPixel(hole.x, hole.y))

        val inside = page.fillAt(base, hole, Ink.RED)
        assertEquals(page.elements, inside.elements)
        assertEquals(Ink.RED.argb, inside.render(base).getPixel(hole.x, hole.y))
        assertEquals(Color.TRANSPARENT, inside.ink!!.getPixel(0, 0))

        val glyphX = (letter.origin.x until hole.x).first { frame.getPixel(it, hole.y) == Color.BLACK }
        val recolored = page.fillAt(base, IntOffset(glyphX, hole.y), Ink.RED)
        assertEquals(Ink.RED, recolored.elements.single().color)
        assertNull(recolored.ink)
    }

    @Test
    fun filledObjectMovesWithItsContentsAndCanBeNudgedAndDeleted() {
        val editor = CanvasEditor(large)
        editor.use(Tool.RECT)
        editor.begin(IntOffset(10, 10), base)
        editor.drag(IntOffset(40, 30))
        editor.finish()
        editor.use(Tool.FILL)
        editor.choose(Ink.RED)
        editor.begin(IntOffset(20, 20), base)
        editor.finish()
        editor.use(Tool.MOVE)
        editor.begin(IntOffset(20, 20), base)
        editor.drag(IntOffset(70, 80))
        editor.finish()
        editor.nudge(1, 0)
        assertEquals(IntOffset(61, 70), editor.selection!!.origin)
        editor.grid = 10
        val frame = editor.page.render(base)
        assertEquals(Ink.RED.argb, frame.getPixel(70, 80))
        assertEquals(Color.WHITE, frame.getPixel(20, 20))
        assertEquals(Color.BLACK, frame.getPixel(61, 70))
        editor.delete()
        assertTrue(editor.page.render(base).sameAs(base))
        editor.undo()
        assertTrue(editor.page.render(base).sameAs(frame))
    }

    @Test
    fun largeCircleAndTextStayInBoundsWhenChangingBoard() {
        val editor = CanvasEditor(large)
        editor.use(Tool.CIRCLE)
        editor.begin(IntOffset.Zero, base)
        editor.drag(IntOffset(399, 299))
        editor.finish()
        assertEquals(IntSize(300, 300), editor.selection!!.size)
        editor.use(Tool.TEXT)
        editor.putText(Element.label("测试\nInk", IntOffset(399, 299), Ink.BLACK, 24))
        editor.nudge(1, 1)
        val original = editor.page
        editor.setBoard(small)
        for (element in editor.page.elements) {
            assertTrue(element.origin.x + element.size.width <= 250)
            assertTrue(element.origin.y + element.size.height <= 122)
        }
        editor.setBoard(large)
        assertSame(original, editor.page)
    }

    @Test
    fun templatesRetainNoteAndObjectsAndDrawVisibleBoardSize() {
        val editor = CanvasEditor(large)
        editor.putText(Element.label("Ink", IntOffset(30, 20), Ink.BLACK, 16))
        for (board in BoardType.entries) {
            editor.setBoard(board)
            for (template in TextCardTemplate.entries) {
                editor.changePaper(paper.withTemplate(template).copy(title = AnnotatedString("标题"), body = AnnotatedString("第一行\n第二行")))
                val output = editor.page.paper.preview(board, null, measurer).bitmap
                assertEquals(board.visibleWidth, output.width)
                assertEquals(board.visibleHeight, output.height)
                assertEquals("Ink", editor.page.elements.single().text)
                if (template == TextCardTemplate.RED_HEADER) assertEquals(Ink.RED.argb, output.getPixel(1, 1))
                if (template == TextCardTemplate.STATUS) assertEquals(Ink.RED.argb, output.getPixel(board.visibleWidth / 40, 40))
            }
        }
    }

    @Test
    fun richTextSurvivesEditingAndUndoAlongsideDrawings() {
        val editor = CanvasEditor(large)
        val red = androidx.compose.ui.graphics.Color(Ink.RED.argb)
        val text = AnnotatedString("Free\nInk", listOf(AnnotatedString.Range(SpanStyle(color = red), 5, 8)))
        val reopened = text.toEditor().toCardText()
        assertEquals(text.text, reopened.text)
        assertTrue(reopened.spanStyles.any { it.item.color == red && it.start == 5 && it.end == 8 })
        editor.changePaper(Paper(template = TextCardTemplate.SIMPLE, body = reopened))
        editor.use(Tool.CIRCLE)
        editor.begin(IntOffset(150, 160), base)
        editor.finish()
        editor.clear()
        editor.undo()
        assertEquals(reopened, editor.page.paper.body)
        assertEquals(Tool.CIRCLE, editor.page.elements.single().kind)
        val preview = editor.page.paper.preview(large, null, measurer)
        assertFalse(preview.hasOverflow)
        val merged = editor.page.render(preview.bitmap)
        assertFalse(merged.sameAs(preview.bitmap))
        val pixels = IntArray(merged.width * merged.height)
        merged.getPixels(pixels, 0, merged.width, 0, 0, merged.width, merged.height)
        assertTrue(pixels.contains(Ink.RED.argb))
    }

    @Test
    fun wireFormatUsesPanelOrientationAndPadsSixWhiteColumnsOnlyOnSmallBoard() {
        for (board in BoardType.entries) {
            val source = paper.preview(board, null, measurer).bitmap
            source.setPixel(5, 8, Color.BLACK)
            source.setPixel(board.visibleWidth - 1, board.visibleHeight - 1, Ink.RED.argb)
            val encoded = BwrQuantizer.forPanel(source, board)
            val out = encoded.previewBitmap
            if (board == small) {
                assertEquals(8000, encoded.wirePayload.size)
                assertEquals(Color.BLACK, out.getPixel(8, 5))
                assertEquals(Ink.RED.argb, out.getPixel(121, 249))
                for (x in 122..127) for (y in 0..249) assertEquals(Color.WHITE, out.getPixel(x, y))
            } else {
                assertEquals(30000, encoded.wirePayload.size)
                assertTrue(source.sameAs(out))
            }
        }
    }
}
