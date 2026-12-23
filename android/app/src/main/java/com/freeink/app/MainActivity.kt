package com.freeink.app

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.viewModels
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.freeink.app.ble.BleDeviceCandidate
import com.freeink.app.ble.BlePhase
import com.freeink.app.ble.BleState
import com.freeink.app.ble.FreeInkBleManager
import com.freeink.app.cards.CalendarCardRenderer
import com.freeink.app.cards.CalendarOnlineClient
import com.freeink.app.cards.StatusCardKind
import com.freeink.app.cards.StatusCardRenderer
import com.freeink.app.cards.StatusImageCard
import com.freeink.app.cards.TextCardRenderer
import com.freeink.app.cards.TextCardTemplate
import com.freeink.app.cards.WeatherClient
import com.freeink.app.data.SavedTag
import com.freeink.app.data.TagStore
import com.freeink.app.image.BwrQuantizer
import com.freeink.app.image.TestCardGenerator
import com.freeink.app.nfc.NfcManager
import com.freeink.app.nfc.NfcTagContract
import com.freeink.app.ui.MoreScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

enum class AppScreen {
    HOME,
    IMAGE,
    CALENDAR,
    TEXT,
    MORE,
}

enum class NfcAction {
    NONE,
    WAKE,
    WRITE,
}

enum class BoardType(
    val label: String,
    val advertisedName: String,
    val width: Int,
    val height: Int,
    val visibleWidth: Int,
    val visibleHeight: Int,
) {
    ZKC21V("ZKC21V 2.13\"", "ZKC21V", 128, 250, 250, 122),
    ZKC42V("ZKC42V 4.2\"", "ZKC42V", 400, 300, 400, 300),
}

data class UiState(
    val screen: AppScreen = AppScreen.HOME,
    val board: BoardType = BoardType.ZKC42V,
    val ble: BleState = BleState(),
    val status: String = "准备就绪",
    val nfcAction: NfcAction = NfcAction.NONE,
    val sourceBitmap: Bitmap? = null,
    val previewBitmap: Bitmap? = null,
    val threshold: Float = 128f,
    val redThreshold: Float = 110f,
    val dither: Boolean = false,
    val rotate: Int = 0,
    val manualRotation: Boolean = false,
    val mirrorX: Boolean = false,
    val mirrorY: Boolean = false,
    val stretch: Boolean = false,
    val calendarDate: String = LocalDate.now().toString(),
    val calendarCity: String = "苏州",
    val textTitle: String = "",
    val textBody: String = "",
    val textTemplate: TextCardTemplate = TextCardTemplate.RED_HEADER,
    val textCentered: Boolean = false,
    val cardBitmap: Bitmap? = null,
    val uploadSent: Int = 0,
    val uploadTotal: Int = 0,
    val uploadRefreshing: Boolean = false,
    val scanResults: List<BleDeviceCandidate> = emptyList(),
    val statusBitmap: Bitmap? = null,
    val statusBoard: BoardType? = null,
    val statusBitmapBoard: BoardType? = null,
    val statusLabel: String? = null,
    val uploadSource: String? = null,
    val uploadActive: Boolean = false,
)

class FreeInkViewModel(application: Application) : AndroidViewModel(application) {
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    val ble = FreeInkBleManager(application)
    val nfc = NfcManager(application)
    private val tagStore = TagStore(application)
    private var nfcAction = NfcAction.NONE
    private var uploadJob: Job? = null
    private var imagePreviewJob: Job? = null
    private var imagePreviewGeneration = 0L
    private var connectJob: Job? = null
    private var activeConnectKey: String? = null
    private var backgroundDisconnectJob: Job? = null
    private var idleDisconnectJob: Job? = null
    private var lastActivityAt = 0L
    private var externalFlowActive = false
    private var hostResumed = true

    companion object {
        private const val IDLE_DISCONNECT_MS = 120_000L
    }

    init {
        var previousBlePhase = BlePhase.DISCONNECTED
        viewModelScope.launch {
            ble.state.collectLatest { bleState ->
                _state.update { current ->
                    current.copy(
                        ble = bleState,
                        board = boardFromInfo(bleState) ?: current.board,
                    )
                }
                if (bleState.phase == BlePhase.CONNECTED &&
                    previousBlePhase != BlePhase.CONNECTED
                ) {
                    lastActivityAt = SystemClock.elapsedRealtime()
                    armIdleDisconnect()
                } else if (bleState.phase != BlePhase.CONNECTED) {
                    idleDisconnectJob?.cancel()
                    idleDisconnectJob = null
                    lastActivityAt = 0L
                }
                previousBlePhase = bleState.phase
            }
        }
        viewModelScope.launch {
            ble.uploadProgress.collectLatest { progress ->
                if (progress.refreshing || (progress.total > 0 && progress.sent < progress.total)) {
                    lastActivityAt = SystemClock.elapsedRealtime()
                }
                _state.update {
                    it.copy(
                        uploadSent = progress.sent,
                        uploadTotal = progress.total,
                        uploadRefreshing = progress.refreshing,
                        status = progress.message.ifBlank { it.status },
                    )
                }
            }
        }
        viewModelScope.launch {
            ble.scanResults.collectLatest { results ->
                _state.update { it.copy(scanResults = results) }
            }
        }
        tagStore.load()?.let { saved ->
            _state.update {
                it.copy(
                    status = "上次连接：${saved.alias.ifBlank { saved.name }}",
                )
            }
        }
    }

    fun selectScreen(screen: AppScreen) {
        _state.update { it.copy(screen = screen) }
    }

    fun onHostStart() {
        hostResumed = true
        backgroundDisconnectJob?.cancel()
        backgroundDisconnectJob = null
        if (ble.state.value.phase == BlePhase.CONNECTED) {
            lastActivityAt = SystemClock.elapsedRealtime()
            armIdleDisconnect()
        }
    }

    fun onHostStop() {
        hostResumed = false
        idleDisconnectJob?.cancel()
        idleDisconnectJob = null
        if (externalFlowActive)
            return
        backgroundDisconnectJob?.cancel()
        backgroundDisconnectJob = viewModelScope.launch {
            delay(3000)
            while (hostResumed == false && externalFlowActive == false &&
                ble.state.value.phase == BlePhase.CONNECTED &&
                (_state.value.uploadRefreshing ||
                    (_state.value.uploadTotal > 0 &&
                        _state.value.uploadSent < _state.value.uploadTotal))
            ) {
                delay(1000)
            }
            if (!hostResumed && !externalFlowActive &&
                ble.state.value.phase == BlePhase.CONNECTED
            ) {
                ble.disconnect()
                _state.update {
                    it.copy(status = "App 已进入后台，连接已断开；墨水屏将自动休眠省电")
                }
            }
        }
    }

    fun noteUserActivity() {
        if (ble.state.value.phase != BlePhase.CONNECTED) return
        lastActivityAt = SystemClock.elapsedRealtime()
        if (hostResumed) armIdleDisconnect()
    }

    private fun armIdleDisconnect() {
        idleDisconnectJob?.cancel()
        if (!hostResumed || ble.state.value.phase != BlePhase.CONNECTED) return
        if (lastActivityAt == 0L) lastActivityAt = SystemClock.elapsedRealtime()
        idleDisconnectJob = viewModelScope.launch {
            while (true) {
                val elapsed = SystemClock.elapsedRealtime() - lastActivityAt
                val remaining = IDLE_DISCONNECT_MS - elapsed
                if (remaining > 0) {
                    delay(remaining)
                }
                if (!hostResumed || ble.state.value.phase != BlePhase.CONNECTED) {
                    return@launch
                }
                val current = _state.value
                val busy = externalFlowActive ||
                    current.uploadRefreshing ||
                    (current.uploadTotal > 0 && current.uploadSent < current.uploadTotal)
                if (busy) {
                    delay(1000)
                    continue
                }
                if (SystemClock.elapsedRealtime() - lastActivityAt < IDLE_DISCONNECT_MS) {
                    continue
                }
                ble.disconnect()
                _state.update {
                    it.copy(status = "2 分钟无操作，已自动断开蓝牙以省电")
                }
                return@launch
            }
        }
    }

    fun setExternalFlowActive(active: Boolean) {
        externalFlowActive = active
        if (active) {
            backgroundDisconnectJob?.cancel()
            backgroundDisconnectJob = null
            lastActivityAt = SystemClock.elapsedRealtime()
        } else {
            lastActivityAt = SystemClock.elapsedRealtime()
            if (hostResumed) {
                armIdleDisconnect()
            } else {
                onHostStop()
            }
        }
    }

    fun showStatus(message: String) {
        _state.update { it.copy(status = message) }
    }

    fun selectBoard(board: BoardType) {
        _state.update { it.copy(board = board) }
        scheduleImagePreview()
    }

    fun handleIntent(intent: Intent?) {
        val info = NfcTagContract.parseIntent(intent)
            ?: NfcTagContract.parseRawNdefIntent(intent)
            ?: NfcTagContract.parseTechIntent(intent)
            ?: return
        val board = boardFromTag(info.width, info.height, info.name)
        _state.update {
            it.copy(
                board = board,
                status = "NFC 已读取 ${info.name ?: "FreeInk 墨水屏"}，正在连接",
            )
        }
        connect(info.address, info.name)
    }

    fun startNfcWake(activity: Activity) {
        nfcAction = NfcAction.WAKE
        _state.update { it.copy(nfcAction = nfcAction, status = "请将手机贴近墨水屏") }
        runCatching {
            nfc.enableReaderMode(activity) {
                val tagInfo = NfcTagContract.readLaunchInfo(it)
                activity.runOnUiThread {
                    nfc.disableReaderMode(activity)
                    nfcAction = NfcAction.NONE
                    if (tagInfo != null) {
                        val board = boardFromTag(tagInfo.width, tagInfo.height, tagInfo.name)
                        _state.update { current ->
                            current.copy(
                                nfcAction = NfcAction.NONE,
                                board = board,
                                status = "NFC 已读取 ${tagInfo.name ?: board.advertisedName}，正在扫描蓝牙",
                            )
                        }
                        connect(tagInfo.address, tagInfo.name)
                    } else {
                        _state.update { current ->
                            current.copy(nfcAction = NfcAction.NONE, status = "已唤醒，正在扫描蓝牙")
                        }
                        connect(null, _state.value.board.advertisedName)
                    }
                }
            }
        }.onFailure { error ->
            nfcAction = NfcAction.NONE
            _state.update {
                it.copy(nfcAction = NfcAction.NONE, status = error.message ?: "无法开启 NFC")
            }
        }
    }

    fun startNfcWrite(activity: Activity) {
        nfcAction = NfcAction.WRITE
        _state.update { it.copy(nfcAction = nfcAction, status = "请将要写入的 NFC 标签贴近手机并保持不动") }
        runCatching {
            nfc.enableReaderMode(activity) { tag ->
                activity.runOnUiThread {
                    if (nfcAction != NfcAction.WRITE) return@runOnUiThread
                    nfcAction = NfcAction.NONE
                    _state.update {
                        it.copy(
                            nfcAction = NfcAction.NONE,
                            status = "已检测到 NFC 标签，正在写入，请保持不动…",
                        )
                    }
                    writeNfc(activity, tag)
                }
            }
        }.onFailure { error ->
            nfcAction = NfcAction.NONE
            _state.update {
                it.copy(nfcAction = NfcAction.NONE, status = error.message ?: "无法开启 NFC")
            }
        }
    }

    private fun writeNfc(activity: Activity, tag: android.nfc.Tag) {
        val current = _state.value
        val info = current.ble
        val saved = tagStore.load()
        val savedMatches = saved != null &&
            saved.width == current.board.width &&
            saved.height == current.board.height
        val address = info.address?.takeIf { info.phase == BlePhase.CONNECTED }
            ?: saved?.address?.takeIf { savedMatches && it.isNotBlank() }
            ?: presetNfcAddress(current.board)
        val name = info.name?.takeIf { info.phase == BlePhase.CONNECTED }
            ?: saved?.name?.takeIf { savedMatches && it.isNotBlank() }
            ?: current.board.advertisedName
        val message = NfcTagContract.buildNdefMessage(
            address = address,
            name = name,
            width = current.board.width,
            height = current.board.height,
        )
        viewModelScope.launch(Dispatchers.IO) {
            val result = NfcTagContract.writeToTag(tag, message)
            withContext(Dispatchers.Main) {
                nfc.disableReaderMode(activity)
                nfcAction = NfcAction.NONE
                _state.update {
                    it.copy(
                        nfcAction = NfcAction.NONE,
                        status = result.fold(
                            onSuccess = { "NFC 写入成功（${message.toByteArray().size} 字节），现在回桌面碰一碰即可自动打开 App 并连接" },
                            onFailure = { error ->
                                val detail = error.message?.takeIf { msg -> msg.isNotBlank() }
                                    ?: error.javaClass.simpleName
                                "NFC 写入失败：$detail"
                            },
                        ),
                    )
                }
            }
        }
    }

    fun scanBluetooth() {
        connect(null, _state.value.board.advertisedName)
    }

    fun scanBluetoothList() {
        viewModelScope.launch {
            runCatching { ble.discover(8000) }
                .onSuccess {
                    val found = ble.scanResults.value
                    val freeInkCount = found.count { it.isFreeInk }
                    _state.update {
                        it.copy(
                            status = if (freeInkCount == 0) {
                                "扫描完成，发现 ${found.size} 个蓝牙设备；未发现 FreeInk 墨水屏，休眠时请先用 NFC 贴近唤醒"
                            } else {
                                "扫描完成，发现 ${found.size} 个蓝牙设备"
                            },
                        )
                    }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(status = error.message ?: "蓝牙扫描失败")
                    }
                }
        }
    }

    fun connectToDevice(address: String) {
        viewModelScope.launch {
            runCatching {
                _state.update {
                    it.copy(status = "正在连接 ${address}…")
                }
                ble.connectToDiscovered(address)
                val info = ble.info()
                tagStore.save(
                    SavedTag(
                        address = _state.value.ble.address.orEmpty(),
                        name = _state.value.ble.name.orEmpty(),
                        width = info.width,
                        height = info.height,
                    ),
                )
                _state.update {
                    it.copy(status = "已连接 ${_state.value.ble.name ?: address}")
                }
            }.onFailure { error ->
                _state.update {
                    it.copy(status = error.message ?: "连接失败")
                }
            }
        }
    }

    private fun connect(address: String?, name: String?) {
        val key = "${address.orEmpty()}|${name.orEmpty()}"
        if (connectJob?.isActive == true && activeConnectKey == key) return
        connectJob?.cancel()
        activeConnectKey = key
        connectJob = viewModelScope.launch {
            runCatching {
                ble.scanAndAutoConnect(address, name, 10_000)
                val info = ble.info()
                tagStore.save(
                    SavedTag(
                        address = _state.value.ble.address.orEmpty(),
                        name = _state.value.ble.name.orEmpty(),
                        width = info.width,
                        height = info.height,
                    ),
                )
                _state.update {
                    it.copy(status = "已连接 ${_state.value.ble.name ?: "FreeInk"}")
                }
            }.onFailure { error ->
                _state.update {
                    it.copy(status = error.message ?: "连接失败")
                }
            }
        }
    }

    fun disconnect() {
        connectJob?.cancel()
        connectJob = null
        activeConnectKey = null
        idleDisconnectJob?.cancel()
        idleDisconnectJob = null
        ble.disconnect()
        _state.update { it.copy(status = "已断开；墨水屏将自动休眠省电，再次使用请用 NFC 贴近唤醒") }
    }

    fun clear() {
        viewModelScope.launch {
            _state.update { it.copy(status = "正在清屏") }
            runCatching { ble.clear() }
                .onSuccess { _state.update { it.copy(status = "清屏完成") } }
                .onFailure { error -> _state.update { it.copy(status = error.message ?: "清屏失败") } }
        }
    }

    fun abort() {
        val wasActive = _state.value.uploadActive
        uploadJob?.cancel()
        uploadJob = null
        _state.update {
            it.copy(
                uploadActive = false,
                uploadRefreshing = false,
                uploadSent = 0,
                uploadTotal = 0,
                uploadSource = null,
                status = "已取消传输",
            )
        }
        if (!wasActive) return
        viewModelScope.launch {
            runCatching { ble.abort() }
                .onFailure { error ->
                    _state.update { it.copy(status = error.message ?: "取消失败") }
                }
        }
    }

    fun loadImage(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val bitmap = getApplication<Application>().contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it)
            }
            withContext(Dispatchers.Main) {
                if (bitmap == null) {
                    _state.update { it.copy(status = "无法读取图片") }
                } else {
                    _state.update {
                        it.copy(
                            sourceBitmap = bitmap,
                            previewBitmap = null,
                            status = "图片已载入",
                        )
                    }
                    scheduleImagePreview()
                }
            }
        }
    }

    fun updateImageOptions(
        threshold: Float = _state.value.threshold,
        redThreshold: Float = _state.value.redThreshold,
        dither: Boolean = _state.value.dither,
        rotate: Int = _state.value.rotate,
        manualRotation: Boolean = _state.value.manualRotation,
        mirrorX: Boolean = _state.value.mirrorX,
        mirrorY: Boolean = _state.value.mirrorY,
        stretch: Boolean = _state.value.stretch,
    ) {
        _state.update {
            it.copy(
                threshold = threshold,
                redThreshold = redThreshold,
                dither = dither,
                rotate = rotate,
                manualRotation = manualRotation,
                mirrorX = mirrorX,
                mirrorY = mirrorY,
                stretch = stretch,
            )
        }
        scheduleImagePreview()
    }

    private fun scheduleImagePreview() {
        val snapshot = _state.value
        val source = snapshot.sourceBitmap
        imagePreviewGeneration += 1
        val generation = imagePreviewGeneration
        imagePreviewJob?.cancel()
        imagePreviewJob = null
        if (source == null) return
        imagePreviewJob = viewModelScope.launch {
            val preview = withContext(Dispatchers.Default) {
                val board = snapshot.board
                val prepared = BwrQuantizer.prepareForPreview(
                    source = source,
                    width = board.visibleWidth,
                    height = board.visibleHeight,
                    rotate = snapshot.rotate,
                    mirrorX = snapshot.mirrorX,
                    mirrorY = snapshot.mirrorY,
                    stretch = snapshot.stretch,
                )
                BwrQuantizer.quantizePreview(
                    source = prepared,
                    threshold = snapshot.threshold.toInt(),
                    redThreshold = snapshot.redThreshold.toInt(),
                    dither = snapshot.dither,
                )
            }
            if (generation == imagePreviewGeneration) {
                _state.update { it.copy(previewBitmap = preview) }
            }
        }
    }

    fun selectStatusBoard(board: BoardType) {
        _state.update {
            it.copy(
                statusBoard = board,
                statusBitmap = null,
                statusBitmapBoard = null,
                statusLabel = null,
                status = "状态牌尺寸已切换为 ${board.label}",
            )
        }
    }

    fun generateStatusCard(kind: StatusCardKind) {
        val current = _state.value
        val board = current.statusBoard ?: current.board
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.Default) {
                StatusCardRenderer.render(board.visibleWidth, board.visibleHeight, kind)
            }
            _state.update {
                it.copy(
                    statusBitmap = bitmap,
                    statusBitmapBoard = board,
                    statusLabel = kind.title,
                    status = "已生成「${kind.title}」状态图（${board.label}）",
                )
            }
        }
    }

    fun generateStatusImage(card: StatusImageCard) {
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.Default) {
                BitmapFactory.decodeResource(
                    getApplication<Application>().resources,
                    card.resourceId,
                    BitmapFactory.Options().apply { inScaled = false },
                )
            }
            if (bitmap == null) {
                _state.update { it.copy(status = "无法读取「${card.title}」图片") }
                return@launch
            }
            _state.update {
                it.copy(
                    statusBoard = card.board,
                    statusBitmap = bitmap,
                    statusBitmapBoard = card.board,
                    statusLabel = card.title,
                    status = "已选择「${card.title}」图片状态牌（${card.board.label}）",
                )
            }
        }
    }

    fun previewTestCard() {
        val current = _state.value
        val board = current.statusBoard ?: current.board
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.Default) {
                TestCardGenerator.create(
                    board.visibleWidth,
                    board.visibleHeight,
                    board.advertisedName,
                )
            }
            _state.update {
                it.copy(
                    statusBoard = board,
                    statusBitmap = bitmap,
                    statusBitmapBoard = board,
                    statusLabel = "测试卡",
                    status = "已生成测试卡预览（${board.label}）",
                )
            }
        }
    }

    fun sendStatusPreview() {
        val current = _state.value
        val bitmap = current.statusBitmap ?: return
        val board = current.statusBitmapBoard ?: current.statusBoard ?: current.board
        sendBitmap(bitmap, board, sourceTag = "more")
    }

    fun sendImage() {
        val source = _state.value.sourceBitmap
        if (source == null) {
            _state.update { it.copy(status = "请先选择图片") }
            return
        }
        sendBitmap(source, _state.value.board, sourceTag = "image")
    }

    fun sendCard(bitmap: Bitmap) {
        sendBitmap(bitmap, _state.value.board, sourceTag = "card")
    }

    private fun sendBitmap(
        source: Bitmap,
        board: BoardType = _state.value.board,
        sourceTag: String? = null,
    ) {
        val current = _state.value
        uploadJob?.cancel()
        _state.update {
            it.copy(
                uploadSource = sourceTag,
                uploadActive = true,
                uploadSent = 0,
                uploadTotal = 0,
                uploadRefreshing = false,
                status = "正在准备上传",
            )
        }
        uploadJob = viewModelScope.launch(Dispatchers.Default) {
            try {
                val autoRotate = board == BoardType.ZKC21V &&
                    current.rotate == 0 &&
                    !current.manualRotation &&
                    source.width > source.height
                val rotated = BwrQuantizer.prepareForDevice(
                    source = source,
                    width = board.width,
                    height = board.height,
                    isZkc21 = board == BoardType.ZKC21V,
                    rotate = if (autoRotate) 90 else current.rotate,
                    mirrorX = current.mirrorX,
                    mirrorY = current.mirrorY || board == BoardType.ZKC21V,
                    stretch = current.stretch,
                )
                val result = BwrQuantizer.quantize(
                    rotated,
                    threshold = current.threshold.toInt(),
                    redThreshold = current.redThreshold.toInt(),
                    dither = current.dither,
                )
                withContext(Dispatchers.Main) {
                    _state.update { it.copy(status = "开始传输") }
                }
                ble.upload(result.wirePayload) { progress ->
                    _state.update {
                        it.copy(
                            uploadSent = progress.sent,
                            uploadTotal = progress.total,
                            uploadRefreshing = progress.refreshing,
                            status = progress.message.ifBlank { "正在传输" },
                        )
                    }
                }
                withContext(Dispatchers.Main) {
                    _state.update {
                        it.copy(
                            uploadActive = false,
                            uploadRefreshing = false,
                            status = "已发送到墨水屏",
                        )
                    }
                }
            } catch (exc: CancellationException) {
                withContext(NonCancellable + Dispatchers.Main) {
                    _state.update {
                        it.copy(
                            uploadActive = false,
                            uploadRefreshing = false,
                            status = "已取消传输",
                        )
                    }
                }
                throw exc
            } catch (exc: Exception) {
                withContext(NonCancellable + Dispatchers.Main) {
                    _state.update {
                        it.copy(
                            uploadActive = false,
                            uploadRefreshing = false,
                            status = exc.message ?: "发送失败",
                        )
                    }
                }
            }
        }
    }

    fun updateCalendarDate(value: String) {
        _state.update { it.copy(calendarDate = value) }
    }

    fun updateCalendarCity(value: String) {
        _state.update { it.copy(calendarCity = value) }
    }

    fun renderCalendar() {
        val current = _state.value
        val date = runCatching { LocalDate.parse(current.calendarDate) }.getOrNull()
        if (date == null) {
            _state.update { it.copy(status = "日期格式应为 YYYY-MM-DD") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(status = "正在获取在线日历与中文天气") }
            val weatherDeferred = async { WeatherClient.fetch(current.calendarCity) }
            val onlineDeferred = async { CalendarOnlineClient.fetch(date) }
            val weather = weatherDeferred.await()
            val online = onlineDeferred.await()
            val bitmap = withContext(Dispatchers.Default) {
                if (current.board == BoardType.ZKC21V) {
                    CalendarCardRenderer.renderDaily(date, current.calendarCity, weather, online)
                } else {
                    CalendarCardRenderer.render(date, current.calendarCity, weather, online)
                }
            }
            _state.update {
                it.copy(
                    cardBitmap = bitmap,
                    status = if (online != null) {
                        "月历已生成（在线日历/天气）"
                    } else {
                        "月历已生成（离线农历，在线接口不可用）"
                    },
                )
            }
        }
    }

    fun updateTextTitle(value: String) {
        _state.update { it.copy(textTitle = value) }
    }

    fun updateTextBody(value: String) {
        _state.update { it.copy(textBody = value) }
    }

    fun updateTextTemplate(value: TextCardTemplate) {
        _state.update { it.copy(textTemplate = value) }
    }

    fun updateTextCentered(value: Boolean) {
        _state.update { it.copy(textCentered = value) }
    }

    fun renderText() {
        val current = _state.value
        val board = current.board
        val bitmap = TextCardRenderer.render(
            width = board.visibleWidth,
            height = board.visibleHeight,
            title = current.textTitle,
            body = current.textBody,
            template = current.textTemplate,
            centered = current.textCentered,
        )
        _state.update { it.copy(cardBitmap = bitmap, status = "便签已生成") }
    }

    private fun boardFromInfo(state: BleState): BoardType? =
        state.info?.let { info ->
            when {
                info.width == BoardType.ZKC42V.width -> BoardType.ZKC42V
                info.width == BoardType.ZKC21V.width -> BoardType.ZKC21V
                else -> null
            }
        }

    private fun presetNfcAddress(board: BoardType): String = when (board) {
        BoardType.ZKC21V -> "A5:5A:00:00:21:C0"
        BoardType.ZKC42V -> "A5:5A:00:00:42:C0"
    }

    private fun boardFromTag(width: Int?, height: Int?, name: String?): BoardType =
        when {
            width == BoardType.ZKC21V.width || name?.startsWith("ZKC21V") == true ->
                BoardType.ZKC21V
            height == BoardType.ZKC42V.height || name?.startsWith("ZKC42V") == true ->
                BoardType.ZKC42V
            else -> _state.value.board
        }

    override fun onCleared() {
        ble.disconnect()
        super.onCleared()
    }
}

class MainActivity : ComponentActivity() {
    private val viewModel by viewModels<FreeInkViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel.handleIntent(intent)
        setContent {
            FreeInkApp(viewModel, this)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        viewModel.onHostStart()
    }

    override fun onStop() {
        viewModel.onHostStop()
        super.onStop()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        viewModel.noteUserActivity()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FreeInkApp(viewModel: FreeInkViewModel, activity: Activity) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { permissions ->
        if (permissions.values.any { !it }) {
            viewModel.showStatus("蓝牙权限被拒绝，无法扫描墨水屏")
        }
    }
    LaunchedEffect(Unit) {
        val permissions = requiredPermissions()
            .filter { activity.checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (permissions.isNotEmpty()) {
            permissionLauncher.launch(permissions.toTypedArray())
        }
    }
    LaunchedEffect(state.status) {
        if (state.status.isNotBlank()) {
            snackbar.showSnackbar(state.status)
        }
    }
    MaterialTheme {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("FreeInk") },
                    actions = {
                        if (state.ble.phase == BlePhase.CONNECTED) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "已连接",
                                modifier = Modifier.padding(end = 16.dp),
                            )
                        }
                    },
                )
            },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = state.screen == AppScreen.HOME,
                        onClick = { viewModel.selectScreen(AppScreen.HOME) },
                        icon = { Icon(Icons.Default.Home, null) },
                        label = { Text("设备") },
                    )
                    NavigationBarItem(
                        selected = state.screen == AppScreen.IMAGE,
                        onClick = { viewModel.selectScreen(AppScreen.IMAGE) },
                        icon = { Icon(Icons.Default.Image, null) },
                        label = { Text("相册") },
                    )
                    NavigationBarItem(
                        selected = state.screen == AppScreen.CALENDAR,
                        onClick = { viewModel.selectScreen(AppScreen.CALENDAR) },
                        icon = { Icon(Icons.Default.CalendarMonth, null) },
                        label = { Text("日历") },
                    )
                    NavigationBarItem(
                        selected = state.screen == AppScreen.TEXT,
                        onClick = { viewModel.selectScreen(AppScreen.TEXT) },
                        icon = { Icon(Icons.Default.TextFields, null) },
                        label = { Text("便签") },
                    )
                    NavigationBarItem(
                        selected = state.screen == AppScreen.MORE,
                        onClick = { viewModel.selectScreen(AppScreen.MORE) },
                        icon = { Icon(Icons.Default.MoreHoriz, null) },
                        label = { Text("更多") },
                    )
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                when (state.screen) {
                    AppScreen.HOME -> HomeScreen(state, viewModel, activity)
                    AppScreen.IMAGE -> ImageScreen(state, viewModel)
                    AppScreen.CALENDAR -> CalendarScreen(state, viewModel)
                    AppScreen.TEXT -> TextScreen(state, viewModel)
                    AppScreen.MORE -> MoreScreen(state, viewModel, activity)
                }
            }
        }
    }
}

private fun requiredPermissions(): List<String> =
    if (Build.VERSION.SDK_INT >= 31) {
        listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        listOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
    }

@Composable
private fun HomeScreen(state: UiState, viewModel: FreeInkViewModel, activity: Activity) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    state.ble.name ?: "未连接墨水屏",
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    when (state.ble.phase) {
                        BlePhase.CONNECTED -> {
                            val info = state.ble.info
                            "已连接 · ${state.ble.address.orEmpty()} · " +
                                "${info?.width ?: state.board.width}×${info?.height ?: state.board.height}"
                        }
                        BlePhase.SCANNING -> {
                            "正在扫描蓝牙广播 · ${state.ble.name ?: state.board.advertisedName}"
                        }
                        BlePhase.CONNECTING -> "正在建立 GATT 连接…"
                        BlePhase.ERROR -> state.ble.error ?: "连接错误"
                        BlePhase.DISCONNECTED -> "未连接"
                    },
                )
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("目标板型", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${state.board.label} · ${state.board.width}×${state.board.height}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BoardType.entries.forEach { board ->
                        FilterChip(
                            selected = state.board == board,
                            onClick = { viewModel.selectBoard(board) },
                            label = { Text(board.label) },
                        )
                    }
                }
            }
        }

        Button(
            onClick = { viewModel.startNfcWake(activity) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Default.Nfc, null)
            Spacer(Modifier.width(8.dp))
            Text("NFC 贴近唤醒并连接")
        }
        Text(
            "墨水屏平时处于休眠省电状态。请用手机 NFC 贴近唤醒；连接后 2 分钟无操作、离开 App 或断开连接后会自动休眠。",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedButton(
            onClick = { viewModel.scanBluetooth() },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("自动扫描并连接")
        }
        OutlinedButton(
            onClick = { viewModel.scanBluetoothList() },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("扫描蓝牙列表")
        }
        if (state.scanResults.isNotEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("附近蓝牙", style = MaterialTheme.typography.titleMedium)
                    state.scanResults.take(30).forEach { candidate ->
                        TextButton(
                            onClick = { viewModel.connectToDevice(candidate.address) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.Start,
                            ) {
                                Text(
                                    candidate.name + if (candidate.isFreeInk) "  · FreeInk" else "",
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(
                                    "${candidate.address}   RSSI ${candidate.rssi} dBm",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (state.ble.phase == BlePhase.CONNECTED) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { viewModel.clear() },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Delete, null)
                    Spacer(Modifier.width(4.dp))
                    Text("清屏")
                }
                OutlinedButton(
                    onClick = { viewModel.selectScreen(AppScreen.MORE) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("更多功能")
                }
            }
            TextButton(
                onClick = { viewModel.disconnect() },
                modifier = Modifier.align(Alignment.End),
            ) {
                Text("断开连接")
            }
        }
        Text(state.status, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ImageScreen(state: UiState, viewModel: FreeInkViewModel) {
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        viewModel.setExternalFlowActive(false)
        uri?.let(viewModel::loadImage)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                viewModel.setExternalFlowActive(true)
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }) {
                Icon(Icons.Default.Image, null)
                Spacer(Modifier.width(6.dp))
                Text("选择图片")
            }
            OutlinedButton(onClick = { viewModel.sendImage() }) {
                Icon(Icons.AutoMirrored.Filled.Send, null)
                Spacer(Modifier.width(6.dp))
                Text("发送")
            }
        }
        BitmapPreview(state.previewBitmap)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                viewModel.updateImageOptions(
                    rotate = (state.rotate + 90) % 360,
                    manualRotation = true,
                )
            }) {
                Text("旋转 90°")
            }
            OutlinedButton(onClick = {
                viewModel.updateImageOptions(mirrorX = !state.mirrorX)
            }) {
                Text("水平镜像")
            }
        }
        Text("黑白阈值 ${state.threshold.toInt()}")
        Slider(
            value = state.threshold,
            onValueChange = { viewModel.updateImageOptions(threshold = it) },
            valueRange = 0f..255f,
        )
        Text("红色阈值（仅高饱和正红）${state.redThreshold.toInt()}")
        Slider(
            value = state.redThreshold,
            onValueChange = { viewModel.updateImageOptions(redThreshold = it) },
            valueRange = 0f..255f,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Bayer 抖动")
            Switch(
                checked = state.dither,
                onCheckedChange = { viewModel.updateImageOptions(dither = it) },
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("拉伸填充")
            Switch(
                checked = state.stretch,
                onCheckedChange = { viewModel.updateImageOptions(stretch = it) },
            )
        }
        UploadStatus(state, viewModel)
        if (state.ble.phase != BlePhase.CONNECTED) {
            Text("连接墨水屏后才能发送，当前图片可以先预览。")
        }
    }
}

@Composable
private fun CalendarScreen(state: UiState, viewModel: FreeInkViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedTextField(
            value = state.calendarDate,
            onValueChange = viewModel::updateCalendarDate,
            label = { Text("日期 YYYY-MM-DD") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.calendarCity,
            onValueChange = viewModel::updateCalendarCity,
            label = { Text("城市") },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = { viewModel.renderCalendar() }) {
            Text("生成月历卡")
        }
        BitmapPreview(state.cardBitmap)
        Button(
            onClick = { state.cardBitmap?.let(viewModel::sendCard) },
            enabled = state.cardBitmap != null,
        ) {
            Text("发送到墨水屏")
        }
        UploadStatus(state, viewModel)
        Text("农历/黄历优先在线获取，失败自动回退离线算法；天气在线获取并显示中文。")
    }
}

@Composable
private fun TextScreen(state: UiState, viewModel: FreeInkViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedTextField(
            value = state.textTitle,
            onValueChange = viewModel::updateTextTitle,
            label = { Text("标题") },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.textBody,
            onValueChange = viewModel::updateTextBody,
            label = { Text("正文") },
            minLines = 5,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextCardTemplate.entries.forEach { template ->
                FilterChip(
                    selected = state.textTemplate == template,
                    onClick = { viewModel.updateTextTemplate(template) },
                    label = {
                        Text(
                            when (template) {
                                TextCardTemplate.RED_HEADER -> "红顶"
                                TextCardTemplate.STATUS -> "状态牌"
                                TextCardTemplate.SIMPLE -> "极简"
                            },
                        )
                    },
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("居中对齐")
            Switch(
                checked = state.textCentered,
                onCheckedChange = viewModel::updateTextCentered,
            )
        }
        Button(onClick = { viewModel.renderText() }) {
            Text("生成便签卡")
        }
        BitmapPreview(state.cardBitmap)
        Button(
            onClick = { state.cardBitmap?.let(viewModel::sendCard) },
            enabled = state.cardBitmap != null,
        ) {
            Text("发送到墨水屏")
        }
        UploadStatus(state, viewModel)
    }
}

@Composable
private fun UploadStatus(
    state: UiState,
    viewModel: FreeInkViewModel,
) {
    if (!state.uploadActive)
        return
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
    )
    OutlinedButton(onClick = { viewModel.abort() }) {
        Text("取消传输")
    }
}

@Composable
private fun BitmapPreview(bitmap: Bitmap?) {
    if (bitmap == null) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("暂无预览")
        }
    } else {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "三色预览",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp),
        )
    }
}
