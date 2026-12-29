package com.freeink.app.editor

import android.Manifest
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.freeink.app.AppScreen
import com.freeink.app.FreeInkViewModel
import com.freeink.app.MainActivity
import com.freeink.app.cards.TextCardTemplate
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CreationScreenTest {
    @get:Rule(order = 0)
    val permissions: GrantPermissionRule = if (Build.VERSION.SDK_INT >= 31) {
        GrantPermissionRule.grant(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        GrantPermissionRule.grant(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private val model get() = ViewModelProvider(compose.activity)[FreeInkViewModel::class.java]

    @Test
    fun redBucketOutsideRedRectangleKeepsTheInteriorWhiteOnScreen() {
        compose.onNodeWithText("创作").performClick()
        compose.onNodeWithText("矩形").performClick()
        // The second palette controls the tool, independently of the background.
        compose.onAllNodesWithContentDescription("红色").onLast().performClick()
        val board = model.state.value.board
        val canvas = compose.onNodeWithContentDescription("创作画布 ${board.visibleWidth}×${board.visibleHeight}")
        canvas.performTouchInput {
            swipe(Offset(width * .25f, height * .25f), Offset(width * .75f, height * .75f), 250L)
        }
        val outline = canvas.captureToImage().toPixelMap()
        assertTrue((outline.width / 5..outline.width / 3).any { x ->
            outline[x, outline.height / 2].toArgb() == Ink.RED.argb
        })
        compose.onNodeWithText("油漆").performClick()
        canvas.performTouchInput { click(Offset(width * .1f, height * .5f)) }
        val fill = canvas.captureToImage().toPixelMap()
        assertEquals(Ink.RED.argb, fill[fill.width / 10, fill.height / 2].toArgb())
        assertEquals(Color.WHITE, fill[fill.width / 2, fill.height / 2].toArgb())
    }

    @Test
    fun landscapeEditingAndPreviewRestoreTheOrientationRequestAndPreserveInk() {
        val original = compose.activity.requestedOrientation
        compose.onNodeWithText("创作").performClick()
        compose.onNodeWithText("画笔").performClick()
        val board = model.state.value.board
        val canvas = compose.onNodeWithContentDescription("创作画布 ${board.visibleWidth}×${board.visibleHeight}")
        canvas.performTouchInput {
            swipe(Offset(width * .2f, height * .5f), Offset(width * .8f, height * .5f), 320L)
        }
        val image = canvas.captureToImage().toPixelMap()
        assertEquals(Color.BLACK, image[image.width / 2, image.height / 2].toArgb())
        val stroke = model.editor.page
        compose.onNodeWithContentDescription("全屏").performClick()
        compose.waitUntil(10_000) {
            compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        }
        compose.onNodeWithContentDescription("仅展示画布").performClick()
        canvas.performClick()
        compose.onNodeWithContentDescription("退出全屏").performClick()
        compose.waitUntil(10_000) { compose.activity.requestedOrientation == original }
        compose.onNodeWithText("创作").assertIsDisplayed()
        assertSame(stroke, model.editor.page)
        compose.onNodeWithText("清空").performClick()
        compose.onNodeWithText("清空").assertIsNotEnabled()
        compose.onNodeWithContentDescription("撤销").performClick()
        assertSame(stroke, model.editor.page)
    }

    @Test
    fun noteCancelAndApplyAreSeparateAndOverflowBlocksApply() {
        compose.onNodeWithText("创作").performClick()
        compose.onNodeWithText("红顶").performClick()
        val original = model.editor.page
        val edit = compose.onNodeWithText("编辑标题与正文", substring = true)
        edit.performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Ink")
        compose.onNodeWithText("取消").performClick()
        assertSame(original, model.editor.page)
        edit.performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Ink")
        compose.onNodeWithText("应用").performClick()
        compose.waitForIdle()
        assertEquals("Ink", model.editor.paper.title.text)
        compose.onNodeWithContentDescription("撤销").performClick()
        assertSame(original, model.editor.page)
        edit.performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Too long ".repeat(90))
        compose.onNodeWithText("应用").assertIsNotEnabled()
    }

    @Test
    fun albumSamplesLargePhotoAndPassesItsPreviewToCanvas() {
        val file = File.createTempFile("canvas", ".png", compose.activity.cacheDir)
        try {
            val photo = Bitmap.createBitmap(4096, 512, Bitmap.Config.ARGB_8888)
            photo.eraseColor(Color.RED)
            file.outputStream().use { photo.compress(Bitmap.CompressFormat.PNG, 100, it) }
            photo.recycle()
            val vm = model
            compose.onNodeWithText("相册").performClick()
            compose.runOnIdle { vm.loadImage(Uri.fromFile(file)) }
            compose.waitUntil(10_000) { vm.state.value.previewBitmap != null }
            val loaded = vm.state.value
            assertEquals(2048, loaded.sourceBitmap!!.width)
            assertEquals(256, loaded.sourceBitmap!!.height)
            compose.onNodeWithText("在创作中编辑").performClick()
            compose.waitForIdle()
            assertEquals(AppScreen.CREATE, vm.state.value.screen)
            assertEquals(TextCardTemplate.PHOTO, vm.editor.paper.template)
            assertSame(loaded.previewBitmap, vm.state.value.previewBitmap)
            assertEquals(loaded.board, vm.editor.board)
        } finally {
            file.delete()
        }
    }
}
