package com.freeink.app.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Paint
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.freeink.app.AppScreen
import com.freeink.app.FreeInkViewModel
import com.freeink.app.UiState
import com.freeink.app.UploadStatus
import com.freeink.app.ble.BlePhase
import com.freeink.app.cards.TextCardTemplate
import com.freeink.app.editor.BoardActions
import com.freeink.app.editor.CanvasEditor
import com.freeink.app.editor.LetteringDialog
import com.freeink.app.editor.Presets
import com.freeink.app.editor.Tool
import com.freeink.app.editor.ToolRack
import com.freeink.app.editor.drawDocument
import com.freeink.app.editor.preview
import com.freeink.app.editor.render

private val LandscapeToolWidth = 310.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CreationScreen(
    state: UiState,
    viewModel: FreeInkViewModel,
    activity: Activity,
    fullScreen: Boolean,
    onFullScreen: (Boolean) -> Unit,
) {
    val editor = viewModel.editor
    val boardType = editor.board
    val paper = editor.paper
    val photoMode = paper.template == TextCardTemplate.PHOTO
    val measurer = rememberTextMeasurer()
    val preview = remember(boardType, paper, state.previewBitmap, measurer) {
        paper.preview(boardType, state.previewBitmap, measurer)
    }
    val base = preview.bitmap
    var noteDialog by rememberSaveable { mutableStateOf(false) }
    var textAt by rememberSaveable { mutableStateOf<android.graphics.Point?>(null) }
    var previewOnly by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        viewModel.setExternalFlowActive(false)
        uri?.let { viewModel.loadImage(it, useAsBackground = true) }
    }
    val pickPhoto = {
        viewModel.setExternalFlowActive(true)
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    val ready = !photoMode || (!state.preparingPhoto && state.previewBitmap != null)
    val palette = state.canvasPalette
    val mismatch = palette.isEmpty()
    val toggleFull = { onFullScreen(!fullScreen) }
    val showPreview = { previewOnly = true }
    val addText = { p: IntOffset -> textAt = android.graphics.Point(p.x, p.y) }

    if (fullScreen) {
        BackHandler {
            if (previewOnly) previewOnly = false else onFullScreen(false)
        }
        // Entering landscape can recreate the activity. Keep the original orientation
        // request until the user leaves full screen, including a stop in preview mode.
        val originalOrientation = rememberSaveable { activity.requestedOrientation }
        DisposableEffect(activity) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            val window = activity.window
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            val behavior = controller.systemBarsBehavior
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            onDispose {
                if (!activity.isChangingConfigurations) {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                    controller.systemBarsBehavior = behavior
                    activity.requestedOrientation = originalOrientation
                }
            }
        }
    }

    val board: @Composable () -> Unit = {
        Artboard(base, editor, fullScreen && previewOnly, ready && !mismatch, addText) {
            previewOnly = false
        }
    }
    val actions: @Composable () -> Unit = {
        val manual = state.ble.phase != BlePhase.CONNECTED && !state.connectionBusy
        BoardActions(manual, editor, viewModel::selectBoard, fullScreen, toggleFull, showPreview)
    }
    val tools: @Composable () -> Unit = {
        ToolRack(editor, palette) { editor.selection?.let { addText(it.origin) } }
    }
    when {
        fullScreen && previewOnly -> Box(
            Modifier.fillMaxSize().background(Color(0xff17171a)).clickable { previewOnly = false },
            contentAlignment = Alignment.Center,
        ) { board() }
        fullScreen -> BoxWithConstraints(Modifier.fillMaxSize().displayCutoutPadding().padding(10.dp)) {
            if (maxWidth > maxHeight) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { board() }
                    Column(Modifier.width(LandscapeToolWidth).verticalScroll(rememberScrollState())) {
                        actions()
                        tools()
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    actions()
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { board() }
                    tools()
                }
            }
        }
        else -> Column(Modifier.fillMaxSize()) {
            val warning = when {
                mismatch -> "暂不支持此设备的分辨率或颜色格式"
                state.ble.inBootloader -> "设备处于恢复模式，无法发送"
                preview.hasOverflow -> "标题或正文超出画布，请调整字号或位置。"
                else -> null
            }
            TopAppBar(
                title = { Text("FreeInk") },
                windowInsets = WindowInsets(0, 0, 0, 0),
                actions = {
                    Button(
                        onClick = { viewModel.sendCanvas(base) },
                        enabled = state.canSendCanvas && ready && warning == null,
                        modifier = Modifier.padding(end = 12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("发送")
                    }
                },
            )
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
                if (state.uploadSource == AppScreen.CREATE.name) UploadStatus(state, viewModel)
                if (warning != null) Text(warning, color = MaterialTheme.colorScheme.error)
                Presets(editor, palette, state.previewBitmap, { noteDialog = true }, pickPhoto)
                actions()
                board()
                Spacer(Modifier.height(10.dp))
                tools()
                if (photoMode) PhotoOptions(state, viewModel)
            }
        }
    }

    if (noteDialog) {
        NoteDialog(editor.page, onDismiss = { noteDialog = false }) {
            editor.changePaper(it)
            noteDialog = false
        }
    }
    textAt?.let { position ->
        LetteringDialog(editor, IntOffset(position.x, position.y), onDismiss = { textAt = null })
    }
}

@Composable
private fun Artboard(
    base: Bitmap,
    editor: CanvasEditor,
    preview: Boolean,
    editable: Boolean,
    onText: (IntOffset) -> Unit,
    leavePreview: () -> Unit,
) {
    val width = base.width
    val height = base.height
    val paint = remember { Paint() }
    // Only the non-interactive preview needs a complete, pixel-exact frame.
    val image = if (preview) {
        val page = editor.page
        remember(page, base) { page.render(base).asImageBitmap() }
    } else null
    val gestures = when {
        preview -> Modifier.clickable(onClickLabel = "返回编辑", onClick = leavePreview)
        !editable -> Modifier
        else -> Modifier.pointerInput(editor, base) {
            fun pixel(point: Offset) = IntOffset(
                (point.x * width / size.width).toInt().coerceIn(0, width - 1),
                (point.y * height / size.height).toInt().coerceIn(0, height - 1),
            )
            try {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val start = pixel(down.position)
                    val writing = editor.tool == Tool.TEXT
                    if (!writing) editor.begin(start, base)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || change.isConsumed) {
                            editor.cancelGesture()
                            break
                        }
                        change.consume()
                        if (!writing) editor.drag(pixel(change.position))
                        if (!change.pressed) {
                            if (writing) onText(start) else editor.finish()
                            break
                        }
                    }
                }
            } finally {
                editor.cancelGesture()
            }
        }
    }
    Canvas(
        Modifier.aspectRatio(width.toFloat() / height)
            .semantics { contentDescription = "创作画布 ${width}×$height" }
            .then(gestures),
    ) {
        if (image != null) {
            drawImage(image, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.None)
            return@Canvas
        }
        // Observe in-place pen writes in the draw phase, without recomposing the controls.
        editor.strokeRevision
        drawDocument(editor.page, base, paint)
        val sx = size.width / width
        val sy = size.height / height
        val grid = editor.grid
        if (grid > 0) {
            val guide = if (grid == 1) Color(0x384b91bd) else Color(0x664b91bd)
            for (x in grid until width step grid) drawLine(guide, Offset(x * sx, 0f), Offset(x * sx, size.height))
            for (y in grid until height step grid) drawLine(guide, Offset(0f, y * sy), Offset(size.width, y * sy))
        }
        drawRect(Color(0x55333237), style = Stroke(1.dp.toPx()))
        editor.selection?.let { item ->
            val gap = 2.dp.toPx()
            val origin = Offset(item.origin.x * sx - gap, item.origin.y * sy - gap)
            val box = Size(item.size.width * sx + 2 * gap, item.size.height * sy + 2 * gap)
            val dash = PathEffect.dashPathEffect(floatArrayOf(2 * gap, gap))
            drawRect(Color.White, origin, box, style = Stroke(1.5.dp.toPx()))
            drawRect(Color(0xff0875dc), origin, box, style = Stroke(1.5.dp.toPx(), pathEffect = dash))
        }
    }
}
