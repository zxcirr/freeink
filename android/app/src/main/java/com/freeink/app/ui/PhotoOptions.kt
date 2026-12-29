package com.freeink.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.freeink.app.FreeInkViewModel
import com.freeink.app.UiState

@Composable
private fun Setting(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

@Composable
internal fun PhotoOptions(state: UiState, viewModel: FreeInkViewModel) {
    Spacer(Modifier.height(12.dp))
    HorizontalDivider()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val padding = PaddingValues(horizontal = 4.dp)
        FilledTonalButton(
            onClick = { viewModel.updateImageOptions(rotate = (state.rotate + 90) % 360) },
            modifier = Modifier.weight(1f),
            contentPadding = padding,
        ) { Text("旋转 90°") }
        FilledTonalButton(
            onClick = { viewModel.updateImageOptions(mirrorX = !state.mirrorX) },
            modifier = Modifier.weight(1f),
            contentPadding = padding,
        ) { Text("水平镜像") }
        FilledTonalButton(
            onClick = { viewModel.updateImageOptions(mirrorY = !state.mirrorY) },
            modifier = Modifier.weight(1f),
            contentPadding = padding,
        ) { Text("垂直镜像") }
    }
    Text("黑白阈值 ${state.threshold.toInt()}")
    Slider(state.threshold, { viewModel.updateImageOptions(threshold = it) }, valueRange = 0f..255f)
    Text("红色阈值 ${state.redThreshold.toInt()}")
    Slider(state.redThreshold, { viewModel.updateImageOptions(redThreshold = it) }, valueRange = 0f..255f)
    Setting("Bayer 抖动", state.dither) { viewModel.updateImageOptions(dither = it) }
    Setting("拉伸填充", state.stretch) { viewModel.updateImageOptions(stretch = it) }
}
