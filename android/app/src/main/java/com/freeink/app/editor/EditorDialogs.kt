package com.freeink.app.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private const val MAX_LETTERING_SIZE_PX = 96f

@Composable
internal fun LetteringDialog(editor: CanvasEditor, position: IntOffset, onDismiss: () -> Unit) {
    val selection = editor.selection
    val board = editor.board
    var content by rememberSaveable { mutableStateOf(selection?.text.orEmpty()) }
    var size by rememberSaveable { mutableIntStateOf(selection?.weight ?: board.visibleWidth / 14) }
    val item = remember(content, size, position) { Element.label(content, position, editor.color, size) }
    val fits = item.size.width <= board.visibleWidth && item.size.height <= board.visibleHeight
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (selection == null) "添加文字" else "编辑文字") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(content, { content = it }, label = { Text("文字内容") }, maxLines = 5)
                Text("字号  $size px")
                Slider(size.toFloat(), { size = it.roundToInt() }, valueRange = 6f..MAX_LETTERING_SIZE_PX)
                if (!fits) Text("文字超出画布，请换行或缩小字号", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(onClick = { editor.putText(item); onDismiss() }, enabled = content.isNotBlank() && fits) {
                Text("确定")
            }
        },
        dismissButton = { FilledTonalButton(onClick = onDismiss) { Text("取消") } },
    )
}
