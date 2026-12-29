package com.freeink.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.freeink.app.BoardType
import com.freeink.app.BuildConfig
import com.freeink.app.FirmwareUpdatePhase
import com.freeink.app.FreeInkViewModel
import com.freeink.app.NfcAction
import com.freeink.app.UiState
import com.freeink.app.ble.BlePhase
import com.freeink.app.cards.StatusCardKind
import com.freeink.app.cards.StatusImageCatalog
import com.freeink.app.update.UpdateSource

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoreScreen(
    state: UiState,
    viewModel: FreeInkViewModel,
    activity: Activity,
) {
    val selectedStatusBoard = state.statusBoard ?: state.board
    val moreActive = state.uploadActive && state.uploadSource == "more"
    val firmware = state.firmwareUpdate
    val selection = firmware.selection
    val appUpdate = state.appUpdate
    var editingSource by rememberSaveable { mutableStateOf<UpdateSource?>(null) }
    val firmwarePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        viewModel.onFirmwareDocumentSelected(uri)
    }
    val installPermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        viewModel.installDownloadedApp(activity)
    }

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
                "当前：${state.ble.name ?: state.board.label}",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("屏幕操作", style = MaterialTheme.typography.titleMedium)
                Text("将当前连接的墨水屏刷成全白。", style = MaterialTheme.typography.bodySmall)
                CompactActionButton(
                    label = if (state.clearing) "清屏中…" else "清空屏幕",
                    enabled = state.displayAvailable,
                    onClick = viewModel::clear,
                )
            }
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
                        enabled = state.displayAvailable && state.statusBitmap != null,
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
                when (firmware.phase) {
                    FirmwareUpdatePhase.CHECKING,
                    FirmwareUpdatePhase.UPDATING -> {
                        val writtenPercent = selection?.takeIf { firmware.written > 0 }?.let {
                            firmware.written * 100 / it.image.size
                        }
                        UpdateProgress(firmware.downloadPercent ?: writtenPercent)
                    }
                    else -> {
                        if (state.ble.phase != BlePhase.CONNECTED) {
                            Text("连接墨水屏后可更新固件。", style = MaterialTheme.typography.bodySmall)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CompactActionButton(
                                "固件更新",
                                enabled = state.canBeginFirmwareUpdate,
                                onClick = viewModel::checkFirmwareUpdate,
                            )
                            CompactActionButton("选本地固件", enabled = state.canBeginFirmwareUpdate) {
                                if (viewModel.beginFirmwareSelection()) {
                                    try {
                                        firmwarePicker.launch(arrayOf("*/*"))
                                    } catch (_: ActivityNotFoundException) {
                                        viewModel.onFirmwareDocumentSelected(null)
                                        viewModel.showStatus("无法打开系统文件选择器")
                                    }
                                }
                            }
                            CompactActionButton("更新地址", enabled = !firmware.active) {
                                editingSource = UpdateSource.FIRMWARE
                            }
                        }
                    }
                }
                firmware.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("应用更新", style = MaterialTheme.typography.titleMedium)
                Text("当前版本 ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall)
                if (appUpdate.checking) {
                    UpdateProgress(appUpdate.downloadPercent)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (appUpdate.downloaded != null) {
                            CompactActionButton("安装更新", enabled = state.canInstallAppUpdate) {
                                viewModel.installDownloadedApp(activity) { installPermission.launch(it) }
                            }
                        }
                        CompactActionButton(
                            "检查更新",
                            enabled = !firmware.active,
                            onClick = viewModel::checkAppUpdate,
                        )
                        CompactActionButton("更新地址", enabled = !firmware.active) {
                            editingSource = UpdateSource.APP
                        }
                    }
                }
                appUpdate.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("NFC", style = MaterialTheme.typography.titleMedium)
                if (state.ble.phase != BlePhase.CONNECTED) {
                    Text("预览与写入标签使用的板型", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BoardType.entries.forEach { board ->
                            FilterChip(
                                selected = state.board == board,
                                onClick = { viewModel.selectBoard(board) },
                                label = { Text(board.label) },
                            )
                        }
                    }
                    Text(
                        "连接目标墨水屏后再写入标签，才能用 NFC 直连这台设备。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                val waitingForTag = state.nfcAction == NfcAction.WRITE
                CompactActionButton(
                    label = if (waitingForTag) "取消写入" else "写入一碰启动 NFC 标签",
                    enabled = !firmware.active &&
                        (waitingForTag || (state.nfcAction == NfcAction.NONE && !state.connectionBusy)),
                ) {
                    if (waitingForTag) viewModel.cancelNfcReader(activity) else viewModel.startNfcWrite(activity)
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
    }

    editingSource?.let { source ->
        val currentUrl = when (source) {
            UpdateSource.FIRMWARE -> state.firmwareSource
            UpdateSource.APP -> state.appSource
        }
        UpdateSourceDialog(
            source = source,
            currentUrl = currentUrl,
            save = { viewModel.saveUpdateSource(source, it) },
            restoreDefault = { viewModel.restoreUpdateSource(source) },
            onDismiss = { editingSource = null },
        )
    }

    if (firmware.phase == FirmwareUpdatePhase.CONFIRMING && selection != null) {
        AlertDialog(
            onDismissRequest = viewModel::cancelFirmwareConfirmation,
            title = { Text("确认固件更新") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${firmware.deviceName.orEmpty()} · ${firmware.address.orEmpty()}")
                    Text(selection.name)
                    val currentVersion = selection.currentVersion.takeIf { it != 0L }?.toString() ?: "未安装"
                    Text("${selection.image.boardName} · 版本号 $currentVersion → ${selection.image.versionCode}")
                    Text("更新会重启墨水屏，更新期间请保持 App 在前台。")
                }
            },
            confirmButton = {
                Button(onClick = viewModel::startFirmwareUpdate) { Text("开始更新") }
            },
            dismissButton = {
                FilledTonalButton(onClick = viewModel::cancelFirmwareConfirmation) { Text("取消") }
            },
        )
    }
}

@Composable
private fun UpdateProgress(percent: Int?) {
    if (percent == null) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    } else {
        val progress = percent / 100f
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        Text("$percent%", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun UpdateSourceDialog(
    source: UpdateSource,
    currentUrl: String,
    save: (String) -> String?,
    restoreDefault: () -> Unit,
    onDismiss: () -> Unit,
) {
    var address by rememberSaveable(source, currentUrl) { mutableStateOf(currentUrl) }
    var error by rememberSaveable(source, currentUrl) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(source.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = address,
                    onValueChange = {
                        address = it
                        error = null
                    },
                    label = { Text("HTTPS 地址") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine = true,
                    isError = error != null,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    error ?: when (source) {
                        UpdateSource.FIRMWARE -> "请输入固件清单 latest.json 的地址。"
                        UpdateSource.APP -> "支持 GitHub Release API 或自建的应用更新清单。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(
                    onClick = {
                        restoreDefault()
                        onDismiss()
                    },
                    enabled = currentUrl != source.defaultUrl || address != source.defaultUrl,
                ) {
                    Text("恢复默认地址")
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val message = save(address)
                if (message == null) onDismiss() else error = message
            }) {
                Text("保存")
            }
        },
        dismissButton = { FilledTonalButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun CompactActionButton(
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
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
