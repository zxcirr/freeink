package com.freeink.app.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GridOff
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LineWeight
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.freeink.app.BoardType
import com.freeink.app.cards.TextCardTemplate

@Composable
internal fun Presets(
    editor: CanvasEditor,
    palette: List<Ink>,
    photo: Bitmap?,
    editNote: () -> Unit,
    pickPhoto: () -> Unit,
) {
    val paper = editor.paper
    val template = paper.template
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("预设", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        when (template) {
            TextCardTemplate.PHOTO -> FilledTonalButton(onClick = pickPhoto) { Text("更换图片") }
            TextCardTemplate.SOLID -> {
                Text("背景色", style = MaterialTheme.typography.labelMedium)
                Swatches(palette, paper.background) { editor.changePaper(paper.copy(background = it)) }
            }
            else -> FilledTonalButton(onClick = editNote) {
                Icon(Icons.Default.Edit, null, Modifier.size(16.dp))
                Text(" 编辑标题与正文")
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextCardTemplate.entries.forEach { option ->
            val active = option == template
            val shape = RoundedCornerShape(10.dp)
            Column(
                Modifier.weight(1f).clip(shape)
                    .background(if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                    .selectable(active) {
                        if (option == TextCardTemplate.PHOTO && photo == null) pickPhoto()
                        else editor.changePaper(paper.withTemplate(option))
                    }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val thumb = Modifier.size(40.dp, 26.dp).background(Color.White).border(1.dp, Color(0xffd4d3d1))
                if (option == TextCardTemplate.PHOTO) {
                    if (photo == null) Icon(Icons.Default.AddPhotoAlternate, null, Modifier.height(26.dp))
                    else Image(photo.asImageBitmap(), null, thumb, contentScale = ContentScale.Crop)
                } else {
                    Canvas(thumb) {
                        val w = size.width
                        val h = size.height
                        val red = Color(Ink.RED.argb)
                        when (option) {
                            TextCardTemplate.RED_HEADER -> drawRect(red, size = Size(w, h * 0.28f))
                            TextCardTemplate.STATUS -> drawRect(red, style = Stroke(4.dp.toPx()))
                            TextCardTemplate.SIMPLE -> drawRect(Color.Black, style = Stroke(2.dp.toPx()))
                            else -> drawRect(Color(paper.background.argb))
                        }
                        if (option != TextCardTemplate.SOLID) {
                            drawRect(Color.DarkGray, Offset(w * .18f, h * .44f), Size(w * .63f, h * .07f))
                            drawRect(Color.DarkGray, Offset(w * .18f, h * .64f), Size(w * .39f, h * .07f))
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(option.label, fontSize = 12.sp, lineHeight = 16.sp,
                    color = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun BoardActions(
    manual: Boolean,
    editor: CanvasEditor,
    selectBoard: (BoardType) -> Unit,
    fullScreen: Boolean,
    toggleFull: () -> Unit,
    showPreview: () -> Unit,
) {
    var sizes by remember { mutableStateOf(false) }
    var grids by remember { mutableStateOf(false) }
    val board = editor.board
    val action = if (fullScreen) Modifier.width(42.dp) else Modifier
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            val resolution = "${board.visibleWidth}×${board.visibleHeight}"
            if (manual) {
                FilledTonalButton(
                    onClick = { sizes = true },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text(resolution, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    Icon(Icons.Default.ArrowDropDown, "选择预览尺寸", Modifier.size(16.dp))
                }
            } else {
                Text(resolution, style = MaterialTheme.typography.labelLarge)
            }
            DropdownMenu(expanded = sizes, onDismissRequest = { sizes = false }) {
                BoardType.entries.forEach {
                    DropdownMenuItem(
                        text = { Text("${it.label} · ${it.visibleWidth} × ${it.visibleHeight}") },
                        onClick = { selectBoard(it); sizes = false },
                    )
                }
            }
        }
        IconButton(modifier = action, onClick = editor::undo, enabled = editor.canUndo) {
            Icon(Icons.AutoMirrored.Filled.Undo, "撤销")
        }
        IconButton(modifier = action, onClick = editor::redo, enabled = editor.canRedo) {
            Icon(Icons.AutoMirrored.Filled.Redo, "重做")
        }
        Box {
            IconButton(modifier = action, onClick = { grids = true }) {
                Icon(
                    if (editor.grid == 0) Icons.Default.GridOff else Icons.Default.GridOn, "网格",
                    tint = if (editor.grid == 0) LocalContentColor.current else MaterialTheme.colorScheme.primary,
                )
            }
            DropdownMenu(expanded = grids, onDismissRequest = { grids = false }) {
                listOf(0, 1, 5, 10, 20).forEach { step ->
                    DropdownMenuItem(
                        text = { Text(if (step == 0) "无网格" else "$step px 网格") },
                        trailingIcon = { if (editor.grid == step) Icon(Icons.Default.Check, null) },
                        onClick = { editor.grid = step; grids = false },
                    )
                }
            }
        }
        if (fullScreen) IconButton(modifier = action, onClick = showPreview) { Icon(Icons.Default.Visibility, "仅展示画布") }
        IconButton(modifier = action, onClick = toggleFull) {
            if (fullScreen) Icon(Icons.Default.FullscreenExit, "退出全屏")
            else Icon(Icons.Default.Fullscreen, "全屏")
        }
    }
}

@Composable
private fun Swatches(palette: List<Ink>, current: Ink, choose: (Ink) -> Unit) {
    palette.forEach { ink ->
        Box(
            Modifier.size(42.dp).clip(CircleShape).selectable(ink == current) { choose(ink) }
                .semantics { contentDescription = "${ink.label}色" },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(28.dp).background(Color(ink.argb), CircleShape)
                .border(1.dp, Color(0x40313238), CircleShape), contentAlignment = Alignment.Center) {
                if (current == ink) Icon(Icons.Default.Check, null, Modifier.size(18.dp),
                    tint = if (ink == Ink.WHITE) Color.Black else Color.White)
            }
        }
    }
}

@Composable
internal fun ToolRack(editor: CanvasEditor, palette: List<Ink>, editText: () -> Unit) {
    val item = editor.selection
    val tool = editor.tool
    val colors = MaterialTheme.colorScheme
    var widths by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.surfaceVariant).padding(4.dp)) {
        Tool.entries.forEach { choice ->
            val active = choice == tool
            val icon = when (choice) {
                Tool.MOVE -> Icons.Default.OpenWith
                Tool.PEN -> Icons.Default.Brush
                Tool.FILL -> Icons.Default.FormatColorFill
                Tool.TEXT -> Icons.Default.Title
                Tool.RECT -> Icons.Default.CropSquare
                Tool.CIRCLE -> Icons.Default.RadioButtonUnchecked
            }
            val tint = if (active) colors.primary else colors.onSurfaceVariant
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                    .background(if (active) colors.surface else Color.Transparent)
                    .selectable(active) { editor.use(choice) }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(icon, null, Modifier.size(22.dp), tint = tint)
                Text(choice.label, fontSize = 12.sp, lineHeight = 18.sp, color = tint)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Swatches(palette, editor.color, editor::choose)
        Spacer(Modifier.weight(1f))
        if (item != null) {
            if (item.kind == Tool.TEXT) {
                IconButton(onClick = editText, modifier = Modifier.width(40.dp)) {
                    Icon(Icons.Default.Edit, "编辑文字")
                }
            }
            IconButton(onClick = editor::delete, modifier = Modifier.width(40.dp)) {
                Icon(Icons.Default.DeleteOutline, "删除选中对象")
            }
        } else if (tool == Tool.PEN || tool == Tool.RECT || tool == Tool.CIRCLE) {
            Box {
                FilledTonalButton(
                    onClick = { widths = true },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Icon(Icons.Default.LineWeight, "线宽", Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("${editor.weight} px", maxLines = 1)
                }
                DropdownMenu(expanded = widths, onDismissRequest = { widths = false }) {
                    listOf(1, 2, 3, 5, 8, 12, 16).forEach { px ->
                        DropdownMenuItem(text = { Text("$px px") }, onClick = { editor.weight = px; widths = false })
                    }
                }
            }
        }
        Spacer(Modifier.width(6.dp))
        Button(
            onClick = editor::clear,
            enabled = editor.canClear,
            contentPadding = PaddingValues(horizontal = 12.dp),
        ) {
            Icon(Icons.Default.DeleteSweep, null, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("清空", maxLines = 1)
        }
    }
    if (item != null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("X ${item.origin.x}   Y ${item.origin.y}\n微调 1 px",
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            IconButton(onClick = { editor.nudge(-1, 0) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "左移 1 像素") }
            IconButton(onClick = { editor.nudge(0, -1) }) { Icon(Icons.Default.KeyboardArrowUp, "上移 1 像素") }
            IconButton(onClick = { editor.nudge(0, 1) }) { Icon(Icons.Default.KeyboardArrowDown, "下移 1 像素") }
            IconButton(onClick = { editor.nudge(1, 0) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "右移 1 像素") }
        }
    } else {
        val hint = when (tool) {
            Tool.MOVE -> "用「文字」添加的内容和图形可拖动或逐像素微调"
            Tool.TEXT -> "轻点画布放置文字"
            Tool.PEN -> "在画布上轻点或拖动画笔"
            Tool.FILL -> "轻点图形或连续的同色区域填色"
            Tool.RECT, Tool.CIRCLE -> "拖动绘制${tool.label}，轻点使用默认大小"
        }
        // Match the nudge row to keep the board still when a drag changes selection.
        Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
            Text(hint, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}
