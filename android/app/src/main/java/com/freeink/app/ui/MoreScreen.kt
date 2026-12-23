package com.freeink.app.ui

import android.app.Activity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.freeink.app.BoardType
import com.freeink.app.FreeInkViewModel
import com.freeink.app.UiState
import com.freeink.app.ble.BlePhase
import com.freeink.app.cards.StatusCardKind
import com.freeink.app.cards.StatusImageCatalog

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoreScreen(
    state: UiState,
    viewModel: FreeInkViewModel,
    activity: Activity,
) {
    val selectedStatusBoard = state.statusBoard ?: state.board
    val moreActive = state.uploadActive && state.uploadSource == "more"
    var showFirmwarePlaceholder by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("更多功能", style = MaterialTheme.typography.headlineSmall)
            Text(
                "当前：${state.board.label}",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Text("选择内容 → 预览 → 上传", style = MaterialTheme.typography.bodySmall)

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("状态牌尺寸", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BoardType.entries.forEach { board ->
                        FilterChip(
                            selected = selectedStatusBoard == board,
                            onClick = { viewModel.selectStatusBoard(board) },
                            label = { Text(board.label) },
                        )
                    }
                }
                Text(
                    "尺寸：${selectedStatusBoard.label} · ${selectedStatusBoard.visibleWidth}×${selectedStatusBoard.visibleHeight}（4.2\" / 2.1\" 可分别选择）",
                    style = MaterialTheme.typography.bodySmall,
                )
                HorizontalDivider()
                Text("点击生成预览", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatusCardKind.entries.forEach { kind ->
                        CompactActionButton(kind.title) {
                            viewModel.generateStatusCard(kind)
                        }
                    }
                    StatusImageCatalog.cards.forEach { card ->
                        CompactActionButton("${card.title} ${card.panelLabel}") {
                            viewModel.generateStatusImage(card)
                        }
                    }
                    CompactActionButton("测试卡") {
                        viewModel.previewTestCard()
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("预览", style = MaterialTheme.typography.titleMedium)
                    state.statusBitmapBoard?.let { board ->
                        Text(
                            "${board.label} · ${board.visibleWidth}×${board.visibleHeight}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                val bitmap = state.statusBitmap
                if (bitmap == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(170.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "点击上方按钮生成预览",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = state.statusLabel ?: "状态牌预览",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                state.statusLabel?.let { label ->
                    Text("当前内容：$label", style = MaterialTheme.typography.bodySmall)
                }

                if (moreActive) {
                    if (state.uploadTotal > 0) {
                        LinearProgressIndicator(
                            progress = {
                                state.uploadSent.toFloat() / state.uploadTotal.coerceAtLeast(1)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Text(
                        when {
                            state.uploadRefreshing -> "墨水屏刷新中，约 15–30 秒…"
                            state.uploadTotal > 0 -> "${state.uploadSent}/${state.uploadTotal}"
                            else -> "准备上传…"
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = { viewModel.sendStatusPreview() },
                        enabled = state.ble.phase == BlePhase.CONNECTED &&
                            state.statusBitmap != null &&
                            !moreActive,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (moreActive) "上传中…" else "上传")
                    }
                    OutlinedButton(
                        onClick = { viewModel.abort() },
                        enabled = moreActive,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("取消")
                    }
                }
                if (state.ble.phase != BlePhase.CONNECTED) {
                    Text(
                        "连接墨水屏后可上传，当前只生成预览。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("固件", style = MaterialTheme.typography.titleMedium)
                CompactActionButton("固件更新") {
                    showFirmwarePlaceholder = true
                }
                Text(
                    "固件更新功能正在开发中，当前版本仅预留入口。",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("NFC", style = MaterialTheme.typography.titleMedium)
                CompactActionButton("写入一碰启动 NFC 标签") {
                    viewModel.startNfcWrite(activity)
                }
                if (state.ble.phase != BlePhase.CONNECTED) {
                    Text(
                        "未连接时写 NFC 会使用预设地址；连接后自动使用当前设备真实地址和名称。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
    }

    if (showFirmwarePlaceholder) {
        AlertDialog(
            onDismissRequest = { showFirmwarePlaceholder = false },
            title = { Text("固件更新") },
            text = {
                Text("固件更新功能正在开发中，暂未开放。当前仅预留入口，不会对墨水屏执行任何操作。")
            },
            confirmButton = {
                TextButton(onClick = { showFirmwarePlaceholder = false }) {
                    Text("知道了")
                }
            },
        )
    }
}

@Composable
private fun CompactActionButton(
    label: String,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
        modifier = Modifier.height(40.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
    }
}
